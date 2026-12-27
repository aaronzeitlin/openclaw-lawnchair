package com.zeitlinfamily.openclawlauncher.data.openclaw

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
internal class HouseholdReview(
    val id: String,
    val title: String,
    val summary: String,
    val verb: String,
    val expires: Long,
    val quick: Boolean,
    val ticket: String,
) {
    fun current(now: Long) = expires > now && expires <= now + 300_000 &&
        id.matches(Regex("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")) &&
        ticket.matches(Regex("[a-zA-Z0-9_-]{24}")) && title.length in 1..100 &&
        summary.length in 1..640 && verb in setOf("Move to trash", "Send email")
}

@Serializable
private class ReviewList(val cards: List<HouseholdReview>)

// A private HTTP capability, separate from chat content and generic exec approvals.
// The only link opened outside this client contains an opaque identifier, never a decision ticket.
internal class HouseholdReviews private constructor(
    private val origin: String,
    private val header: String,
    private val credential: String,
) {
    private val endpoint = origin + "/api/household-reviews"

    fun browserUrl(card: HouseholdReview): String {
        require(card.current(System.currentTimeMillis()))
        return endpoint + "?id=" + card.id
    }

    private fun request() = Request.Builder().url(endpoint)
        .header(header, credential)
        .header("Origin", origin)
        .header("X-Household-Review", "android")
        .header("Cache-Control", "no-store")

    internal fun decision(card: HouseholdReview, approve: Boolean): Request {
        require(card.current(System.currentTimeMillis()) && (!approve || card.quick))
        return request().post(
            FormBody.Builder().add("ticket", card.ticket)
                .add("choice", if (approve) "approve" else "deny").build()
        ).build()
    }

    suspend fun submit(card: HouseholdReview, approve: Boolean) = withContext(Dispatchers.IO) {
        client.newCall(decision(card, approve)).execute().use { it.code == 204 }
    }

    suspend fun pending() = withContext(Dispatchers.IO) {
        client.newCall(request().build()).execute().use {
            check(it.code == 200 && it.body.contentType()?.subtype == "json")
            val source = it.body.source()
            check(!source.request(64 * 1024L))
            parse(source.readUtf8(), System.currentTimeMillis())
        }
    }

    companion object {
        private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(8, TimeUnit.SECONDS).build()

        fun connect(url: String, mode: OpenClawAuthMode, credential: String): HouseholdReviews? {
            if (credential.isBlank() || credential.any { it.code !in 32..126 }) return null
            val parsed = url.replaceFirst(Regex("^wss://"), "https://").toHttpUrlOrNull() ?: return null
            if (!parsed.isHttps || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
                parsed.query != null || parsed.fragment != null || parsed.encodedPath != "/") return null
            val origin = parsed.toString().removeSuffix("/")
            return when (mode) {
                OpenClawAuthMode.COOKIE -> HouseholdReviews(origin, "Cookie", credential)
                OpenClawAuthMode.OIDC_BEARER -> HouseholdReviews(origin, "Authorization", "Bearer " + credential)
                else -> null
            }
        }

        fun parse(text: String, now: Long): List<HouseholdReview> {
            val cards = Json.decodeFromString<ReviewList>(text).cards
            require(cards.size <= 12 && cards.distinctBy { it.id }.size == cards.size &&
                cards.distinctBy { it.ticket }.size == cards.size)
            return cards.filter { it.current(now) }
        }
    }
}
