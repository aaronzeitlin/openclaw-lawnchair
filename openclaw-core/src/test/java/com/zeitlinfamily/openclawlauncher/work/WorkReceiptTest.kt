package com.zeitlinfamily.openclawlauncher.work

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class WorkReceiptTest {
    private val sha = "a".repeat(40)
    private val job = "01020304-1234-4444-8888-0123456789ab"
    private val result = buildJsonObject {
        put("job_id", job)
        put("repository", "sample/repo")
        put("status", "succeeded")
        put("stage", "completed")
        put("commit_sha", sha)
        put("tested_commit_sha", sha)
        putJsonArray("commands") {
            addJsonObject { put("command", "test"); put("exit_code", 0); put("timed_out", false) }
        }
    }
    private fun msg(body: JsonObject = result, role: String = "toolResult", bad: JsonElement? = null) = buildJsonObject {
        put("role", role)
        put("toolCallId", "test-call")
        put("toolName", "coding_owner__get_coding_job")
        put("content", body.toString())
        if (bad != null) put("isError", bad)
    }

    @Test fun requiresExactStructuredResult() {
        assertEquals(sha, msg().workReceipt()?.tested)
        assertNull(msg(role = "assistant").workReceipt())
        assertNull(msg(bad = JsonObject(emptyMap())).workReceipt())
        assertNull(msg(bad = JsonPrimitive(true)).workReceipt())
        for ((k, v) in listOf("error" to JsonObject(emptyMap()), "failed_stage" to JsonArray(emptyList()),
            "tested_commit_sha" to JsonPrimitive("b".repeat(40)), "commands" to JsonArray(emptyList()))) {
            assertNull(msg(JsonObject(result + (k to v))).workReceipt()?.tested)
        }
    }

    @Test fun reconcileOnlyMatchingJobWithoutReplayingWork() {
        val pass = requireNotNull(msg().workReceipt())
        val running = pass.copy(status = "running", tested = null)
        val data = mapOf("a" to running, "b" to pass, "c" to pass.copy(id = "other"))
        assertEquals(listOf(pass), receiptsFor(data, listOf("a")))
        assertEquals(listOf(pass), receiptsFor(data, listOf("a", "b")))
        val conflict = receiptsFor(data + ("x" to pass.copy(status = "failed")), listOf("a"))
        assertNull(conflict.single().tested)
        assertEquals("conflict", conflict.single().status)
    }

    @Test fun notificationsAreUniqueAndOnlyForFreshResults() {
        val follow = Follow("source", null, 1, alerts = true)
        assertNotEquals(follow.id, Follow("source", null, 1).id)
        val row = com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession("key", "session", "owner")
        val item = WorkItem(follow, row, Phase.REVIEW, "title", resultId = "reply")
        assertEquals("reply", item.alertKey())
        assertNull(item.copy(follow = follow.copy(notified = "reply")).alertKey())
        assertNull(item.copy(phase = Phase.WAITING).alertKey())
        assertNull(item.copy(session = null).alertKey())
    }
}
