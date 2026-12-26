package com.zeitlinfamily.openclawlauncher.data.openclaw

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import com.zeitlinfamily.openclawlauncher.data.TokenEndpointFailure
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

data class PocketIdTokens(
    val idToken: String,
    val refreshToken: String?,
    val expiresAtMs: Long
)

data class PkceAuthRequest(
    val authorizeUrl: String,
    val codeVerifier: String,
    val state: String
)

/**
 * Native OIDC Authorization Code + PKCE (S256) flow for Pocket ID via Chrome Custom Tabs.
 *
 * Opening Pocket ID in Chrome Custom Tabs gives full native Android Bitwarden/Passkey
 * support against `https://auth.zeitlinfamily.com`, then redirects back to
 * `openclawlauncher://claw-auth?code=...&state=...`.
 */
class OpenClawAuthManager(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val random = SecureRandom()

    @Volatile
    private var pendingVerifier: String? = null

    @Volatile
    private var pendingState: String? = null

    fun createPkceRequest(issuerUrl: String, clientId: String): PkceAuthRequest {
        val cleanIssuer = issuerUrl.trim().trimEnd('/')
        val verifier = randomUrlSafeString(48)
        val state = randomUrlSafeString(24)
        val challenge = sha256Base64Url(verifier)

        pendingVerifier = verifier
        pendingState = state

        val params = listOf(
            "client_id" to clientId.trim(),
            "response_type" to "code",
            "scope" to "openid email profile groups offline_access",
            "redirect_uri" to REDIRECT_URI,
            "code_challenge" to challenge,
            "code_challenge_method" to "S256",
            "state" to state
        ).joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

        return PkceAuthRequest(
            authorizeUrl = "$cleanIssuer/authorize?$params",
            codeVerifier = verifier,
            state = state
        )
    }

    fun extractCallbackCode(uri: Uri?): Pair<String, String>? {
        if (uri == null) return null
        if (uri.scheme != "openclawlauncher" || uri.host != "claw-auth") return null
        val code = uri.getQueryParameter("code")?.takeIf { it.isNotBlank() } ?: return null
        val state = uri.getQueryParameter("state").orEmpty()
        return code to state
    }

    fun clearPending() {
        pendingVerifier = null
        pendingState = null
    }

    suspend fun exchangeCodeForTokens(
        issuerUrl: String,
        clientId: String,
        code: String,
        returnedState: String,
        explicitVerifier: String? = null,
        expectedState: String? = null
    ): Result<PocketIdTokens> = withContext(Dispatchers.IO) {
        val verifier = explicitVerifier?.takeIf { it.isNotBlank() } ?: pendingVerifier
            ?: return@withContext Result.failure(IllegalStateException("Missing PKCE verifier — start sign-in again"))
        val stateToMatch = expectedState?.takeIf { it.isNotBlank() } ?: pendingState
        if (stateToMatch.isNullOrBlank() || returnedState.isBlank() || returnedState != stateToMatch) {
            return@withContext Result.failure(SecurityException("OIDC state mismatch"))
        }
        pendingVerifier = null
        pendingState = null

        val cleanIssuer = issuerUrl.trim().trimEnd('/')
        val body = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("client_id", clientId.trim())
            .add("redirect_uri", REDIRECT_URI)
            .add("code_verifier", verifier)
            .build()
        executeTokenRequest("$cleanIssuer/api/oidc/token", body)
    }

    suspend fun refreshTokens(
        issuerUrl: String,
        clientId: String,
        refreshToken: String
    ): Result<PocketIdTokens> = withContext(Dispatchers.IO) {
        val cleanIssuer = issuerUrl.trim().trimEnd('/')
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", clientId.trim())
            .build()
        executeTokenRequest("$cleanIssuer/api/oidc/token", body)
    }

    private fun executeTokenRequest(url: String, body: FormBody): Result<PocketIdTokens> {
        return runCatching {
            val req = Request.Builder().url(url).post(body).build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw TokenEndpointFailure(resp.code)
                }
                val obj = json.parseToJsonElement(raw).jsonObject
                val token = obj["id_token"]?.jsonPrimitive?.contentOrNull
                    ?: obj["access_token"]?.jsonPrimitive?.contentOrNull
                    ?: throw IllegalStateException("Missing id_token in Pocket ID response")
                val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull
                val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
                val expiresAt = System.currentTimeMillis() + (expiresIn - 90L).coerceAtLeast(60L) * 1000L
                PocketIdTokens(
                    idToken = token,
                    refreshToken = refresh,
                    expiresAtMs = expiresAt
                )
            }
        }
    }

    private fun randomUrlSafeString(byteLen: Int): String {
        val bytes = ByteArray(byteLen)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val DEFAULT_ISSUER_URL = "https://auth.zeitlinfamily.com"
        const val REDIRECT_URI = "openclawlauncher://claw-auth"

        fun sha256Base64Url(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }
    }
}
