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
}
