package com.zeitlinfamily.openclawlauncher.data.homeassistant

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class HaOAuthTokens(
    val accessToken: String,
    val refreshToken: String?,
    val expiresAtMs: Long
)

/**
 * Implements Home Assistant's IndieAuth OAuth2 flow using same-origin client_id and
 * redirect_uri (`<haUrl>/` and `<haUrl>/?auth_callback=1`) so Home Assistant's
 * `verify_redirect_uri` always accepts the redirect without external DNS fetches.
 */
class HomeAssistantAuthManager(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun clientIdFor(baseUrl: String): String = "${normalizeHttpBaseUrl(baseUrl)}/"

    fun redirectUriFor(baseUrl: String): String = "${normalizeHttpBaseUrl(baseUrl)}/?auth_callback=1"

    fun buildAuthorizeUrl(baseUrl: String): String {
        val clean = normalizeHttpBaseUrl(baseUrl)
        val clientId = URLEncoder.encode(clientIdFor(clean), "UTF-8")
        val redirectUri = URLEncoder.encode(redirectUriFor(clean), "UTF-8")
        return "$clean/auth/authorize?client_id=$clientId&redirect_uri=$redirectUri"
    }

    fun extractAuthCode(uri: Uri?): String? {
        if (uri == null) return null
        if (uri.scheme == "openclawlauncher" && uri.host == "ha-auth") {
            return uri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
        }
        if (uri.getQueryParameter("auth_callback") == "1") {
            return uri.getQueryParameter("code")?.takeIf { it.isNotBlank() }
        }
        return null
    }

    suspend fun exchangeCodeForTokens(baseUrl: String, code: String): Result<HaOAuthTokens> =
        withContext(Dispatchers.IO) {
            val clean = normalizeHttpBaseUrl(baseUrl)
            val body = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("client_id", clientIdFor(clean))
                .build()
            executeTokenRequest("$clean/auth/token", body)
        }

    suspend fun refreshAccessToken(baseUrl: String, refreshToken: String): Result<HaOAuthTokens> =
        withContext(Dispatchers.IO) {
            val clean = normalizeHttpBaseUrl(baseUrl)
            val body = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .add("client_id", clientIdFor(clean))
                .build()
            executeTokenRequest("$clean/auth/token", body)
        }

    private fun executeTokenRequest(url: String, body: FormBody): Result<HaOAuthTokens> {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .post(body)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HA auth failed (HTTP ${resp.code}): ${raw.take(160)}")
                }
                val obj = json.parseToJsonElement(raw).jsonObject
                val access = obj["access_token"]?.jsonPrimitive?.contentOrNull
                    ?: throw IllegalStateException("Missing access_token in HA response")
                val refresh = obj["refresh_token"]?.jsonPrimitive?.contentOrNull
                val expiresInSec = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 1800L
                val expiresAt = System.currentTimeMillis() + (expiresInSec - 60L).coerceAtLeast(60L) * 1000L
                HaOAuthTokens(
                    accessToken = access,
                    refreshToken = refresh,
                    expiresAtMs = expiresAt
                )
            }
        }
    }

    companion object {
        fun normalizeHttpBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return when {
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
                trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.removePrefix("wss://")
                trimmed.startsWith("ws://", ignoreCase = true) -> "http://" + trimmed.removePrefix("ws://")
                else -> "https://$trimmed"
            }
        }
    }
}
