package com.zeitlinfamily.openclawlauncher.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Verifies that a downloaded OTA APK is signed by at least one certificate matching the
 * currently installed app's signing certificates (SHA-256 digest comparison).
 *
 * Pure-Kotlin digest and matching helpers are separated from Android [PackageManager]
 * lookups so they can be unit-tested directly on the JVM.
 */
object OtaSignatureVerifier {

    const val SIGNATURE_MISMATCH_MESSAGE = "Update signature mismatch — aborted"

    fun sha256Hex(certBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certBytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun computeDigests(certBytesList: Collection<ByteArray>): Set<String> {
        if (certBytesList.isEmpty()) return emptySet()
        return certBytesList
            .asSequence()
            .filter { it.isNotEmpty() }
            .map(::sha256Hex)
            .toSet()
    }

    /**
     * Returns `true` iff both digest sets are non-empty and share at least one
     * matching SHA-256 certificate digest (case-insensitive).
     */
    fun hasMatchingSigner(
        installedDigests: Set<String>,
        candidateDigests: Set<String>
    ): Boolean {
        val normalizedInstalled = installedDigests
            .asSequence()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()
        val normalizedCandidate = candidateDigests
            .asSequence()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        if (normalizedInstalled.isEmpty() || normalizedCandidate.isEmpty()) {
            return false
        }
        return normalizedInstalled.any { it in normalizedCandidate }
    }

    fun verifyCertBytes(
        installedCerts: Collection<ByteArray>,
        candidateCerts: Collection<ByteArray>
    ): Boolean {
        val installedDigests = computeDigests(installedCerts)
        val candidateDigests = computeDigests(candidateCerts)
        return hasMatchingSigner(installedDigests, candidateDigests)
    }

    fun extractSigningCertDigests(packageInfo: PackageInfo?): Set<String> {
        if (packageInfo == null) return emptySet()
        val signatures: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo
            val contentsSigners = signingInfo?.apkContentsSigners
            if (!contentsSigners.isNullOrEmpty()) {
                contentsSigners
            } else {
                signingInfo?.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            packageInfo.signatures
        }
        if (signatures.isNullOrEmpty()) return emptySet()
        return computeDigests(signatures.map { it.toByteArray() })
    }

    fun getInstalledSigningDigests(context: Context): Set<String> {
        val pkgInfo = runCatching {
            val pm = context.packageManager
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    pm.getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(
                            PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                        )
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(
                        context.packageName,
                        PackageManager.GET_SIGNING_CERTIFICATES
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(
                        context.packageName,
                        PackageManager.GET_SIGNATURES
                    )
                }
            }
        }.getOrNull()
        return extractSigningCertDigests(pkgInfo)
    }

    fun getApkSigningDigests(context: Context, apkFile: File): Set<String> {
        if (!apkFile.exists() || !apkFile.isFile) return emptySet()
        val pkgInfo = runCatching {
            val pm = context.packageManager
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    pm.getPackageArchiveInfo(
                        apkFile.absolutePath,
                        PackageManager.PackageInfoFlags.of(
                            PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                        )
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(
                        apkFile.absolutePath,
                        PackageManager.GET_SIGNING_CERTIFICATES
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(
                        apkFile.absolutePath,
                        PackageManager.GET_SIGNATURES
                    )
                }
            }
        }.getOrNull()
        return extractSigningCertDigests(pkgInfo)
    }

    fun verifyApkSignature(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || !apkFile.isFile) return false
        val pkgInfo = runCatching {
            val pm = context.packageManager
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    pm.getPackageArchiveInfo(
                        apkFile.absolutePath,
                        PackageManager.PackageInfoFlags.of(
                            PackageManager.GET_SIGNING_CERTIFICATES.toLong()
                        )
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(
                        apkFile.absolutePath,
                        PackageManager.GET_SIGNING_CERTIFICATES
                    )
                }
                else -> {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(
                        apkFile.absolutePath,
                        PackageManager.GET_SIGNATURES
                    )
                }
            }
        }.getOrNull() ?: return false
        if (pkgInfo.packageName != context.packageName) return false
        val installedDigests = getInstalledSigningDigests(context)
        val candidateDigests = extractSigningCertDigests(pkgInfo)
        return hasMatchingSigner(installedDigests, candidateDigests)
    }
}
