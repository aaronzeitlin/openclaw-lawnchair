package com.zeitlinfamily.openclawlauncher.work

import com.zeitlinfamily.openclawlauncher.data.openclaw.ExecApprovalRequest
import com.zeitlinfamily.openclawlauncher.data.openclaw.MessageRole
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawMessage
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawSession
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class WorkTest {
    private val session = OpenClawSession("private:key", "opaque", "owner", label = "Private label")
    private val first = OpenClawMessage("one", MessageRole.USER, "first request", messageId = "m1")
    private val second = OpenClawMessage("two", MessageRole.USER, "second request", messageId = "m2")
    private val response = OpenClawMessage("out", MessageRole.ASSISTANT, "I deployed this", messageId = "m3")
    private val one = Follow(session.sourceId(), first.anchor(), 12)
    private val two = Follow(session.sourceId(), second.anchor(), 13)
    private val messages = listOf(first, response, second)

    @Test fun approvalWithoutMatchingSourceStaysInActivity() {
        val pending = ExecApprovalRequest("id", command = "sample", sessionKey = session.key, sessionId = session.sessionId)
        assertTrue(pending.belongsTo(session))
        assertFalse(pending.copy(sessionId = "").belongsTo(session))
        assertFalse(pending.copy(agentId = "other").belongsTo(session))
        assertFalse(pending.belongsTo(session.copy(sessionId = "new")))
        assertFalse(pending.belongsTo(null))
    }

    @Test fun twoRequestsInOneThreadKeepDifferentResults() {
        val read = WorkRead(messages, "second in progress")
        val a = projectWork(one, session, read, true, true, 12)
        val b = projectWork(two, session, read, true, true, 12)
        assertNotEquals(one.id, two.id)
        assertEquals(Phase.REVIEW, a.phase)
        assertNull(a.evidence)
        assertNull(a.progress)
        assertEquals(Phase.DECISION, b.phase)
        assertEquals("second in progress", b.progress)
        assertNull(b.reply)
    }

    @Test fun sameSessionKeyCannotMoveWorkToAnotherThreadOrAgent() {
        for (source in listOf(null, session.copy(sessionId = "new"), session.copy(agentId = "different"))) {
            val result = projectWork(one, source, WorkRead(messages), false, false, 0)
            assertNull(result.session)
            assertNull(result.reply)
            assertEquals(Phase.CHECK, result.phase)
        }
    }

    @Test fun diskContainsNoMessageOrAddressAndSupportsRestart() {
        val text = Json.encodeToString(listOf(one, two))
        for (secret in listOf(session.key, session.label, first.text, second.text, session.sessionId)) {
            assertFalse(text.contains(secret))
        }
        assertEquals(listOf(one, two), Json.decodeFromString<List<Follow>>(text))
        assertNotEquals(fingerprint("site", "one"), fingerprint("site", "two"))
        assertNotEquals(fingerprint("si", "teone"), fingerprint("site", "one"))
    }

    @Test fun missingOrAmbiguousTurnsDoNotAttachALaterReply() {
        for (history in listOf(listOf(second, response), listOf(first, first, response), listOf(first, second, response))) {
            val item = projectWork(one, session, WorkRead(history), false, false, 0)
            assertEquals(Phase.CHECK, item.phase)
            assertNull(item.reply)
        }
    }

    @Test fun aChangedReplyRequiresFreshReview() {
        val before = projectWork(one, session, WorkRead(messages), false, false, 0)
        val confirmed = one.copy(acknowledged = before.resultId, confirmed = true)
        assertEquals(Phase.CONFIRMED, projectWork(confirmed, session, WorkRead(messages), false, false, 0).phase)
        val changed = WorkRead(listOf(first, response.copy(text = "Blocked")))
        assertEquals(Phase.REVIEW, projectWork(confirmed, session, changed, false, false, 0).phase)
    }

    @Test fun installationIsExactAndIndependentOfTheChat() {
        val linked = one.copy(build = 168)
        fun at(version: Int) = projectWork(linked, session, WorkRead(messages), false, false, version)
        assertEquals(Phase.WAITING, at(167).phase)
        assertEquals(Phase.REVIEW, at(168).phase)
        assertEquals(Phase.CHECK, at(169).phase)
        assertNotEquals(at(167).resultId, at(168).resultId)
    }

    @Test fun followingConversationRetainsNewRepliesAfterConfirmation() {
        val thread = one.copy(request = null)
        val current = projectWork(thread, session, WorkRead(messages), false, false, 0)
        val ack = thread.copy(acknowledged = current.resultId, confirmed = true)
        assertEquals(Phase.ACTIVE, projectWork(ack, session, WorkRead(messages), true, false, 0).phase)
        val next = messages + response.copy(messageId = "new")
        assertEquals(Phase.REVIEW, projectWork(ack, session, WorkRead(next), false, false, 0).phase)
    }
}
