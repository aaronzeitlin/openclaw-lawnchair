package com.zeitlinfamily.openclawlauncher.work

import com.zeitlinfamily.openclawlauncher.data.openclaw.readShare
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class SharedFileTest {
    @Test fun rejectEmptyOversizeDisguisedOrBinaryText() {
        assertNull(readShare("image/jpeg", "no".byteInputStream()))
        assertNull(readShare("image/png", "not png".byteInputStream()))
        assertNull(readShare("application/pdf", "text".byteInputStream()))
        assertNull(readShare("text/plain", "\u0000".byteInputStream()))
        assertNull(readShare("text/plain", ByteArray(1400001).inputStream()))
        assertNull(readShare("text/plain", "".byteInputStream()))
        assertNull(readShare("application/zip", "sample".byteInputStream()))
    }

    @Test fun supportsSelectedFileOnly() {
        val file = requireNotNull(readShare("text/plain", "abc".byteInputStream()))
        assertEquals("YWJj", file.wire()["content"]!!.jsonPrimitive.content)
        assertEquals("shared.txt", file.wire()["fileName"]!!.jsonPrimitive.content)
        assertFalse(file.toString().contains("abc"))
        assertNotNull(readShare("application/pdf", "%PDF-1.4".byteInputStream()))
    }

    @Test fun staleAndForeignJobResponsesAreRejected() {
        val start = WorkReceipt("job", "demo/project", "running", null, 0)
        val reply = buildJsonObject {
            put("id", "job"); put("repository", "demo/project"); put("status", "succeeded")
            put("count", 1); put("tested", "a".repeat(40))
        }
        val final = requireNotNull(start.updatedBy(reply))
        assertEquals("a".repeat(40), final.tested)
        assertNull(final.updatedBy(reply))
        assertNull(start.copy(id = "other").updatedBy(reply))
        assertNull(start.copy(repository = "another/repo").updatedBy(reply))
        assertNull(start.updatedBy(JsonObject(reply - "count"))?.tested)
    }
}
