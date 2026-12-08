package com.hrex.rexnative.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

data class TerminalApcMessage(
    val type: String,
    val payload: JsonObject,
)

/**
 * Splits a Rex terminal stream into the initial Ghostty snapshot and the
 * incremental VT bytes after it. Rex places an `ESC _ rex1;<nonce>;...` APC
 * message right after the snapshot, which is a reliable boundary.
 */
class TerminalStreamParser(
    private val nonce: ULong,
    private val onSnapshot: (ByteArray) -> Unit,
    private val onData: (ByteArray) -> Unit,
    private val onMessage: (TerminalApcMessage) -> Unit,
    private val maxPreSnapshotBytes: Int = 32 * 1024 * 1024,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val buffer = ArrayList<Byte>()
    private var snapshotDone = false
    private val prefix = "\u001b_rex1;$nonce;".toByteArray(Charsets.UTF_8)

    val hasSnapshot: Boolean get() = snapshotDone

    fun add(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        buffer.addAll(bytes.toList())
        if (!snapshotDone) {
            val index = indexOf(buffer, prefix, 0)
            if (index < 0) {
                if (buffer.size > maxPreSnapshotBytes) abandonSnapshot()
                return
            }
            val snapshot = buffer.subList(0, index).toByteArray()
            buffer.subList(0, index).clear()
            snapshotDone = true
            onSnapshot(snapshot)
        }
        drain()
    }

    fun abandonSnapshot() {
        if (snapshotDone) return
        snapshotDone = true
        buffer.clear()
    }

    private fun drain() {
        var index = 0
        while (index < buffer.size) {
            val start = indexOf(buffer, ESC_UNDERSCORE, index)
            if (start < 0) {
                val end = if (buffer.isNotEmpty() && buffer.last() == 0x1b.toByte()) {
                    buffer.size - 1
                } else {
                    buffer.size
                }
                if (end > index) onData(buffer.subList(index, end).toByteArray())
                index = end
                break
            }
            if (start > index) onData(buffer.subList(index, start).toByteArray())
            val end = indexOf(buffer, ESC_BACKSLASH, start + 2)
            if (end < 0) {
                index = start
                break
            }
            val body = buffer.subList(start + 2, end).toByteArray()
            val handled = handleApc(body)
            if (!handled) {
                onData(buffer.subList(start, end + 2).toByteArray())
            }
            index = end + 2
        }
        if (index > 0) buffer.subList(0, index).clear()
    }

    private fun handleApc(body: ByteArray): Boolean {
        val text = String(body, Charsets.UTF_8)
        if (!text.startsWith("rex1;")) return false
        val rest = text.substring(5)
        val separator = rest.indexOf(';')
        if (separator < 0) return false
        if (rest.substring(0, separator) != nonce.toString()) return false
        val jsonText = rest.substring(separator + 1)
        runCatching {
            val value = json.parseToJsonElement(jsonText).jsonObject
            val type = (value["type"] as? JsonPrimitive)?.contentOrNull
            if (type != null) onMessage(TerminalApcMessage(type, value))
        }
        return true
    }

    companion object {
        private val ESC_UNDERSCORE = byteArrayOf(0x1b, 0x5f)
        private val ESC_BACKSLASH = byteArrayOf(0x1b, 0x5c)

        private fun indexOf(haystack: List<Byte>, needle: ByteArray, start: Int): Int {
            if (needle.isEmpty()) return start
            val limit = haystack.size - needle.size
            outer@ for (i in start..limit) {
                for (j in needle.indices) {
                    if (haystack[i + j] != needle[j]) continue@outer
                }
                return i
            }
            return -1
        }

        fun nonceFromWelcome(welcome: ByteArray): ULong {
            require(welcome.size >= 32) { "WELCOME must be 32 bytes" }
            var value = 0uL
            for (i in 0 until 8) {
                value = value or (welcome[24 + i].toUByte().toULong() shl (8 * i))
            }
            return value
        }
    }
}
