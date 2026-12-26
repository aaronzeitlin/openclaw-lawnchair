package com.zeitlinfamily.openclawlauncher.data.openclaw

internal enum class BackgroundActivity { AUTOMATION, SUBAGENT, WORKER }

internal val OpenClawAgent.isWorker: Boolean
    get() = id in workerIds

private val workerIds = setOf("public-research", "owner-email", "parent-email")

// Classify the route only. Labels are editable and may just mention a cron or subagent.
internal val OpenClawSession.backgroundActivity: BackgroundActivity?
    get() = when (key.removePrefix("agent:$agentId:").substringBefore(':')) {
        "cron", "hook", "heartbeat" -> BackgroundActivity.AUTOMATION
        "subagent" -> BackgroundActivity.SUBAGENT
        else -> if (agentId in workerIds) BackgroundActivity.WORKER else null
    }

internal val OpenClawSession.isBackgroundSession: Boolean
    get() = backgroundActivity != null
