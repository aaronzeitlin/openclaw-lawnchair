package com.zeitlinfamily.openclawlauncher.data.briefing

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

internal val pacific = ZoneId.of("America/Los_Angeles")

// Subtract a calendar day before 7, not seven elapsed hours across a DST change.
internal fun editionAt(instant: Instant): LocalDate {
    val local = instant.atZone(pacific)
    return local.toLocalDate().minusDays(if (local.hour < 7) 1 else 0)
}

@Serializable
internal data class Discussion(val id: Long, val title: String, val points: Int, val comments: Int) {
    val url: String get() = "https://news.ycombinator.com/item?id=$id"

    // Keep untrusted headlines and arbitrary source URLs out of the prompt.
    val draft: String get() = "Summarize this Hacker News discussion. What is useful for my projects, and where do people disagree?\n$url"
}

@Serializable
internal data class BriefingIssue(val savedAt: Long, val stories: List<Discussion>) {
    val edition: LocalDate get() = editionAt(Instant.ofEpochMilli(savedAt))

    init {
        require(stories.size == 5 && stories.distinctBy { it.id }.size == 5)
        require(stories.all { it.id > 0 && it.title.isNotBlank() && it.title.length <= 300 && it.points >= 0 && it.comments >= 0 })
    }
}

@Serializable
private data class Item(
    val id: Long,
    val type: String,
    val title: String = "",
    val score: Int = 0,
    val descendants: Int = 0,
    val dead: Boolean = false,
    val deleted: Boolean = false
)

internal data class ReplyExcerpt(val author: String, val text: String)

@Serializable
private data class ThreadItem(
    val id: Long,
    val type: String,
    val deleted: Boolean = false,
    val dead: Boolean = false,
    val kids: List<Long> = emptyList(),
    val parent: Long? = null,
    val by: String = "",
    val text: String = ""
)

private val newsJson = Json { ignoreUnknownKeys = true }
private val whitespace = Regex("""\s+""")
private val formatting = Regex("""[\p{Cc}\p{Cf}]""")

internal class HackerNews(
    private val base: String = "https://hacker-news.firebaseio.com/v0/",
    private val plainText: (String) -> String
) {
    private val http by lazy {
        OkHttpClient.Builder().callTimeout(6, TimeUnit.SECONDS)
            .followRedirects(false).retryOnConnectionFailure(false).build()
    }

    private fun get(path: String): String {
        val request = Request.Builder().url(base + path).build()
        return http.newCall(request).execute().use {
            if (!it.isSuccessful) throw IOException("Discussion feed unavailable")
            val body = it.peekBody(131073).bytes()
            if (body.size > 131072) throw IOException("Feed response too large")
            body.toString(Charsets.UTF_8)
        }
    }

    private fun story(id: Long): Discussion? {
        val item = newsJson.decodeFromString<Item?>(get("item/$id.json")) ?: return null
        if (item.id != id || item.dead || item.deleted || item.type != "story" ||
            item.title.length > 1000 || item.score < 0 || item.descendants < 0
        ) return null
        val title = plainText(item.title).replace(formatting, " ").replace(whitespace, " ").trim()
        if (title.isBlank() || title.length > 300) return null
        return Discussion(id, title, item.score, item.descendants)
    }

    // Only an explicit tap loads public replies. Never follow child links recursively,
    // cache comment text on disk, or put it in a draft.
    suspend fun replies(story: Discussion): List<ReplyExcerpt> = coroutineScope {
        require(story.id > 0)
        fun lookup(id: Long): ThreadItem? =
            newsJson.decodeFromString<ThreadItem?>(get("item/$id.json"))
                ?.takeIf { it.id == id && !it.dead && !it.deleted }

        val root = async(Dispatchers.IO) { lookup(story.id) }.await()
        if (root?.type != "story") throw IOException("Discussion unavailable")
        val ids = root.kids.asSequence().filter { it > 0 && it != root.id }.distinct().take(3)
        val results = ids.map { id ->
            async(Dispatchers.IO) {
                try {
                    val reply = lookup(id)?.takeIf { it.type == "comment" && it.parent == root.id }
                    val excerpt = reply?.let {
                        val author = it.by.replace(formatting, "").trim().take(40)
                        val text = plainText(it.text).replace(formatting, " ").replace(whitespace, " ").trim()
                        if (author.isBlank() || text.isBlank()) null
                        else ReplyExcerpt(author, text.take(480).trimEnd { c -> c.isHighSurrogate() })
                    }
                    Result.success(excerpt)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure<ReplyExcerpt?>(e)
                }
            }
        }.toList().awaitAll()
        val replies = results.mapNotNull { it.getOrNull() }
        if (replies.isEmpty() && results.any { it.isFailure }) throw IOException("Couldn’t load comments")
        replies
    }

    // Preserve rank even if replies arrive out of order. Skip jobs and deleted stories.
    // A partial or failed fetch must never replace the previous complete edition.
    suspend fun fetch(): List<Discussion> = coroutineScope {
        val ranked = async(Dispatchers.IO) { newsJson.decodeFromString<List<Long>>(get("topstories.json")) }.await()
        val picked = mutableListOf<Discussion>()
        val candidates = ranked.distinct().filter { it > 0 }.take(12)
        var index = 0
        while (picked.size < 5 && index < candidates.size) {
            val ids = candidates.drop(index).take(5 - picked.size)
            index += ids.size
            picked += ids.map { id -> async(Dispatchers.IO) { story(id) } }.awaitAll().filterNotNull()
        }
        if (picked.size != 5) throw IOException("Incomplete issue")
        picked
    }
}
