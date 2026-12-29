package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64

private const val LIMIT = 1400000
internal val sharedTypes = mapOf(
    "image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp",
    "application/pdf" to "pdf", "text/plain" to "txt"
)

// Deliberately not a data class. Never stringify, save or restore shared bytes.
internal class SharedFile(val mime: String, private val bytes: ByteArray) {
    val label = "Shared ${sharedTypes.getValue(mime).uppercase()} · ${(bytes.size + 1023) / 1024} KB"
    fun wire() = buildJsonObject {
        put("type", if (mime.startsWith("image/")) "image" else "file")
        put("mimeType", mime)
        put("fileName", "shared.${sharedTypes.getValue(mime)}")
        put("origin", "file")
        put("content", Base64.getEncoder().encodeToString(bytes))
        put("sizeBytes", bytes.size)
    }
}

internal fun readShare(mime: String, stream: InputStream): SharedFile? {
    if (mime !in sharedTypes) return null
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val size = stream.read(buffer)
        if (size < 0) break
        if (size == 0 || size + out.size() > LIMIT) return null
        out.write(buffer, 0, size)
    }
    val bytes = out.toByteArray()
    if (bytes.isEmpty()) return null
    val valid = when (mime) {
        "image/png" -> bytes.take(8) == listOf(-119, 80, 78, 71, 13, 10, 26, 10).map { it.toByte() }
        "image/jpeg" -> bytes.take(3) == listOf((-1).toByte(), (-40).toByte(), (-1).toByte())
        "image/webp" -> bytes.size >= 12 && bytes.decodeToString(0, 4) == "RIFF" && bytes.decodeToString(8, 12) == "WEBP"
        "application/pdf" -> bytes.size >= 5 && bytes.decodeToString(0, 5) == "%PDF-"
        else -> runCatching { '\u0000' !in bytes.decodeToString(throwOnInvalidSequence = true) }.getOrDefault(false)
    }
    return if (valid) SharedFile(mime, bytes) else null
}
