package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class PaperSnapshotTest {
    private val payload = """{"simulated":true,"source":"FRED","unit":"USD cents","through":"2026-12-23",
        "summary":{"cash":121500,"equity":2000000,"holdings":{"DJIA":{"qty":3,"cost":111}}},
        "events":[{"day":"2026-12-23","type":"order","side":"buy","symbol":"DJIA","qty":3}]}"""
    private fun result(body: String = payload, role: String = "toolResult", tool: String = "paper_account") = buildJsonObject {
        put("role", role)
        put("toolName", tool)
        putJsonArray("content") { addJsonObject { put("type", "text"); put("text", body) } }
    }

    @Test fun datedSnapshotKeepsOnlyTypedFieldsWhenGrouped() {
        val rows = chatRows(result(), "a") + chatRows(result("{}", tool = "other"), "b")
        val row = rows.groupToolRows().single()
        val snapshot = requireNotNull(row.paper)
        assertEquals(2000000L, snapshot.equityCents)
        assertEquals(121500L, snapshot.cashCents)
        assertEquals(mapOf("DJIA" to 3L), snapshot.positions)
        assertEquals("2026-12-23 · buy order · 3 DJIA", snapshot.activity.single())
        assertFalse(row.text.contains("holdings"))
    }

    @Test fun ignoreOrdinaryChatOtherToolsAndInvalidRecords() {
        assertNull(result(role = "user").paperSnapshot())
        assertNull(result(role = "assistant").paperSnapshot())
        assertNull(result(tool = "paper_comparison").paperSnapshot())
        for (invalid in listOf("{}", payload.replace("DJIA", "unknown"), payload.replace("true", "false"),
            payload.replace("USD cents", "USD"), payload.replace("12-23", "12-99"))) {
            assertNull(result(invalid).paperSnapshot())
        }
        assertEquals("a@b.com", buildJsonObject { put("email", "a@b.com") }.contactEmail())
        assertNull(buildJsonObject { put("email", "other\nemail@b.com") }.contactEmail())
    }

    @Test fun profileUsesNewestCloseWithinOneAgentsLoadedDashboardChats() {
        val id = "resident-owner-sterling"
        fun session(agent: String, kind: String) = OpenClawSession("agent:$agent:$kind", agentId = agent)
        val first = session(id, "dashboard:one")
        val second = session(id, "dashboard:two")
        val other = session("resident-owner-chaos", "dashboard:other")
        val outside = session(id, "telegram:main")
        val report = requireNotNull(result().paperSnapshot())
        fun row(day: String) = OpenClawMessage(day, MessageRole.TOOL, "", paper = report.copy(through = day))
        val messages = mapOf(
            first.key to listOf(row("2026-12-23")),
            second.key to listOf(row("2026-12-20")),
            other.key to listOf(row("2026-12-24")),
            outside.key to listOf(row("2026-12-25"))
        )
        assertEquals(report, latestPaperReport(id, listOf(first, second, other, outside), messages))
        assertNull(latestPaperReport(id, listOf(outside, other), messages))
        assertNull(latestPaperReport("owner", listOf(first), messages))
    }

    @Test fun wrappedToolResultChecksItsSourceAndSuccess() {
        val envelope = buildJsonObject {
            putJsonObject("tool") { put("source", "openclaw"); put("name", "paper_account") }
            putJsonObject("result") { put("isError", false); put("content", result().getValue("content")) }
        }.toString()
        assertEquals(result().paperSnapshot(), result(envelope, tool = "tools_call").paperSnapshot())
        assertNull(result(envelope.replace("false", "true")).paperSnapshot())
        assertNull(result(envelope.replace("openclaw", "another")).paperSnapshot())
    }
}
