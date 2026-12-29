package com.zeitlinfamily.openclawlauncher.work

import com.zeitlinfamily.openclawlauncher.data.openclaw.string
import com.zeitlinfamily.openclawlauncher.data.openclaw.toolLabel
import kotlinx.serialization.json.*

internal data class WorkReceipt(
    val id: String,
    val repository: String,
    val status: String,
    val tested: String?,
    val count: Int
) {
    val summary get() = when {
        tested != null -> if (count == 1) "1 command passed on $tested" else "$count commands passed on $tested"
        status == "succeeded" -> "Worker finished · Checks unverified"
        status == "running" -> "Running at last check"
        status == "failed" -> "Worker failed"
        status == "conflict" -> "Conflicting results · Check the source"
        else -> "Cancelled"
    }
}

private val tools = setOf("coding_owner__start_coding_job", "coding_owner__get_coding_job")
private val jobId = Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")
private val revision = Regex("[a-f0-9]{40}")

// Inspect only the typed result of an owner coding tool in an authorized history.
// Never treat an assistant message, a progress card or a pasted trace as evidence.
internal fun JsonObject.workReceipt(): WorkReceipt? {
    if (string("role")?.lowercase() !in setOf("toolresult", "tool") ||
        toolLabel() !in tools || ("isError" in this && this["isError"] != JsonPrimitive(false)) || string("toolCallId").isNullOrBlank()
    ) return null
    return runCatching {
        val content = this["content"]
        val text = if (content is JsonArray) content.single().jsonObject.string("text") else string("content")
        val record = Json.parseToJsonElement(requireNotNull(text?.takeIf { it.length <= 131072 })).jsonObject
        val id = requireNotNull(record.string("job_id")?.takeIf(jobId::matches))
        val repo = requireNotNull(record.string("repository")?.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,100}/[A-Za-z0-9._-]{1,100}")) })
        val state = requireNotNull(record.string("status")?.takeIf { it in setOf("running", "succeeded", "failed", "cancelled") })
        val commands = record["commands"] as? JsonArray
        val tested = record.string("tested_commit_sha")?.takeIf { sha ->
            state == "succeeded" && record.string("stage") == "completed" && sha.matches(revision) &&
                sha == record.string("commit_sha") && (record["error"] ?: JsonNull) == JsonNull &&
                (record["failed_stage"] ?: JsonNull) == JsonNull &&
                !commands.isNullOrEmpty() && commands.all { command ->
                    command.jsonObject["exit_code"] == JsonPrimitive(0) && command.jsonObject["timed_out"] == JsonPrimitive(false) &&
                        !command.jsonObject.string("command").isNullOrBlank()
                }
        }
        WorkReceipt(id, repo, state, tested, commands?.size ?: 0)
    }.getOrNull()
}

internal fun receiptsFor(
    records: Map<String, WorkReceipt>, rowIds: List<String>
): List<WorkReceipt> {
    val linked = rowIds.mapNotNull(records::get).distinctBy { it.id }
    return linked.mapNotNull { first ->
        val versions = records.values.filter { it.id == first.id }
        if (versions.any { it.repository != first.repository }) return@mapNotNull first.copy(status = "conflict", tested = null, count = 0)
        val finished = versions.filter { it.status != "running" }.distinct()
        when (finished.size) {
            0 -> first
            1 -> finished.single()
            else -> first.copy(status = "conflict", tested = null, count = 0)
        }
    }
}

internal fun WorkReceipt.updatedBy(reply: JsonObject): WorkReceipt? {
    if (reply.string("id") != id || reply.string("repository") != repository || status != "running") return null
    val next = reply.string("status")?.takeIf { it in setOf("running", "succeeded", "failed", "cancelled") } ?: return null
    val count = (reply["count"] as? JsonPrimitive)?.intOrNull ?: 0
    val tested = reply.string("tested")?.takeIf { next == "succeeded" && count > 0 && revision.matches(it) }
    return copy(status = next, tested = tested, count = if (tested != null) count else 0)
}
