package com.zeitlinfamily.openclawlauncher.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@Serializable
data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String = "",
    val notes: String = ""
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val currentVersion: String) : UpdateState
    data class Available(val manifest: UpdateManifest) : UpdateState
    data class Downloading(val manifest: UpdateManifest, val progressPct: Int) : UpdateState
    data class ReadyToInstall(val manifest: UpdateManifest, val apkFile: File) : UpdateState
    data class Error(val message: String, val retryCheck: Boolean = false) : UpdateState
}

internal class FeedUnavailable(message: String, val retryNow: Boolean = true) : java.io.IOException(message)

private fun Throwable.transientFeedFailure() = this is FeedUnavailable || this is java.net.UnknownHostException ||
    this is java.net.SocketException || this is java.net.SocketTimeoutException

class AppUpdateManager(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
    private val signatureVerifier: ((File) -> Boolean)? = null
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun checkForUpdate(
        manifestUrl: String,
        currentVersionCode: Int
    ): Result<UpdateManifest?> = withContext(Dispatchers.IO) {
        val clean = manifestUrl.trim()
        if (clean.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Update feed URL not configured"))
        }
        runCatching {
            val req = Request.Builder().url(clean).header("Accept", "application/json").build()
            // Retry only a manifest GET. Never replay a download, chat or home action.
            fun read(): UpdateManifest {
                return httpClient.newCall(req).execute().use { resp ->
                    if (resp.code in setOf(502, 503, 504, 530)) {
                        throw FeedUnavailable("Update server unavailable (HTTP ${resp.code}). Try again later.",
                            resp.header("Retry-After") == null)
                    }
                    check(resp.isSuccessful) { "Update check failed (HTTP ${resp.code})" }
                    json.decodeFromString<UpdateManifest>(resp.body?.string().orEmpty())
                }
            }
            val manifest = try {
                read()
            } catch (e: Exception) {
                if (!e.transientFeedFailure() || (e is FeedUnavailable && !e.retryNow)) throw e
                delay(900)
                read()
            }
            manifest.takeIf { it.versionCode > currentVersionCode }
        }.recoverCatching { error ->
            if (error is FeedUnavailable || !error.transientFeedFailure()) throw error
            throw FeedUnavailable("Can’t reach the update server. Check your connection and try again.")
        }
    }

    /**
     * Downloads the update APK into [context.cacheDir], verifies its SHA-256 checksum (when
     * present in [manifest]), and verifies that its signing certificate matches the currently
     * installed app before returning success. Deletes the downloaded APK immediately if
     * signature verification fails.
     */
    suspend fun downloadUpdate(
        context: Context,
        manifest: UpdateManifest,
        onProgress: (Int) -> Unit = {}
    ): Result<File> = downloadUpdateInternal(
        manifest = manifest,
        cacheDir = context.cacheDir,
        onProgress = onProgress,
        apkSignatureVerifier = signatureVerifier ?: { apk ->
            OtaSignatureVerifier.verifyApkSignature(context, apk)
        }
    )

    suspend fun downloadUpdate(
        manifest: UpdateManifest,
        cacheDir: File,
        onProgress: (Int) -> Unit = {}
    ): Result<File> = downloadUpdateInternal(
        manifest = manifest,
        cacheDir = cacheDir,
        onProgress = onProgress,
        apkSignatureVerifier = signatureVerifier
    )

    private suspend fun downloadUpdateInternal(
        manifest: UpdateManifest,
        cacheDir: File,
        onProgress: (Int) -> Unit,
        apkSignatureVerifier: ((File) -> Boolean)?
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
            val target = File(updatesDir, "openclaw-launcher-${manifest.versionCode}.apk")
            val temp = File(updatesDir, "openclaw-launcher-${manifest.versionCode}.apk.part")

            val req = Request.Builder().url(manifest.apkUrl).build()
            try {
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException(if (resp.code == 530) "Update server unavailable. Try downloading again later." else "APK download failed (HTTP ${resp.code})")
                    }
                    val body = resp.body ?: throw IllegalStateException("Empty APK response")
                    val total = body.contentLength()
                    val digest = MessageDigest.getInstance("SHA-256")

                    body.byteStream().use { input ->
                        temp.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var copied = 0L
                            var lastPct = -1
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                copied += read
                                if (total > 0L) {
                                    val pct = ((copied * 100L) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct)
                                    }
                                }
                            }
                        }
                    }

                    val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (manifest.sha256.isNotBlank() && !manifest.sha256.equals(actualSha, ignoreCase = true)) {
                        temp.delete()
                        throw SecurityException("SHA-256 mismatch (expected ${manifest.sha256.take(12)}, got ${actualSha.take(12)})")
                    }
                }
            } catch (t: Throwable) {
                temp.delete()
                throw t
            }

            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }

            if (apkSignatureVerifier != null && !apkSignatureVerifier(target)) {
                target.delete()
                throw SecurityException(OtaSignatureVerifier.SIGNATURE_MISMATCH_MESSAGE)
            }

            onProgress(100)
            target
        }
    }

    enum class InstallLaunchResult {
        LAUNCHED,
        PERMISSION_REQUIRED,
        SIGNATURE_MISMATCH,
        FAILED
    }

    suspend fun verifyAndLaunchInstaller(context: Context, apkFile: File): InstallLaunchResult {
        val signatureValid = withContext(Dispatchers.IO) {
            val valid = signatureVerifier?.invoke(apkFile)
                ?: OtaSignatureVerifier.verifyApkSignature(context, apkFile)
            if (!valid) apkFile.delete()
            valid
        }
        if (!signatureValid) return InstallLaunchResult.SIGNATURE_MISMATCH
        return launchVerifiedInstaller(context, apkFile)
    }

    fun launchInstaller(context: Context, apkFile: File): Boolean {
        val signatureValid = signatureVerifier?.invoke(apkFile)
            ?: OtaSignatureVerifier.verifyApkSignature(context, apkFile)
        if (!signatureValid) {
            apkFile.delete()
            return false
        }
        return launchVerifiedInstaller(context, apkFile) == InstallLaunchResult.LAUNCHED
    }

    private fun launchVerifiedInstaller(context: Context, apkFile: File): InstallLaunchResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(settingsIntent) }
            return InstallLaunchResult.PERMISSION_REQUIRED
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(installIntent)
            InstallLaunchResult.LAUNCHED
        }.getOrDefault(InstallLaunchResult.FAILED)
    }

    companion object {
        const val DEFAULT_UPDATE_URL =
            "https://zeitlinfamily.com/launcher/update.json"
    }
}
