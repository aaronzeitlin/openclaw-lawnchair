package com.zeitlinfamily.openclawlauncher.data.briefing

import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test

class DiscussionTest {
    private val story = Discussion(42, "Test", 9, 100)

    private fun preview(vararg items: Pair<Int, String>, checks: (Result<List<ReplyExcerpt>>, Int) -> Unit) {
        val responses = items.toMap()
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val id = request.path!!.substringAfter("/item/").substringBefore(".json").toInt()
                    val body = responses[id] ?: return MockResponse().setResponseCode(503)
                    return MockResponse().setBody(body)
                }
            }
            val news = HackerNews(server.url("/v0/").toString()) { it.replace("<p>", " ") }
            checks(runCatching { runBlocking { news.replies(story) } }, server.requestCount)
        }
    }

    @Test fun onlyThreeDirectRepliesInFeedOrderAndNoRecursion() {
        preview(
            42 to """{"id":42,"type":"story","kids":[0,42,9,9,4,6,8]}""",
            9 to """{"id":9,"type":"comment","parent":42,"by":"a","text":"Test<p>one","kids":[8]}""",
            4 to """{"id":4,"type":"comment","parent":42,"by":"b","text":"Two"}""",
            6 to """{"id":6,"type":"comment","parent":42,"by":"c","text":"${"z".repeat(500)}"}"""
        ) { result, calls ->
            assertEquals(4, calls)
            assertEquals(listOf("Test one", "Two", "z".repeat(480)), result.getOrThrow().map { it.text })
        }
    }

    @Test fun rejectsMismatchedDeletedAndUnrelatedReplies() {
        preview(
            42 to """{"id":42,"type":"story","kids":[2,3,4]}""",
            2 to """{"id":9,"type":"comment","parent":42,"by":"a","text":"Wrong id"}""",
            3 to """{"id":3,"type":"comment","parent":41,"by":"b","text":"Other story"}""",
            4 to """{"id":4,"type":"comment","parent":42,"deleted":true,"text":"Deleted","by":"c"}"""
        ) { result, _ -> assertTrue(result.getOrThrow().isEmpty()) }
    }

    @Test fun wrongThreadStopsBeforeFetchingChildren() {
        preview(42 to """{"id":3,"type":"story","kids":[9]}""") { result, calls ->
            assertEquals(1, calls)
            assertTrue(result.exceptionOrNull() is IOException)
        }
    }

    @Test fun partialResultsAreUsableAndTotalOutageIsRetryable() {
        val thread = 42 to """{"id":42,"type":"story","kids":[2,3]}"""
        preview(thread, 3 to """{"id":3,"type":"comment","parent":42,"by":"user","text":"Test"}""") { result, _ ->
            assertEquals(ReplyExcerpt("user", "Test"), result.getOrThrow().single())
        }
        preview(thread) { result, _ -> assertTrue(result.exceptionOrNull() is IOException) }
    }
}
