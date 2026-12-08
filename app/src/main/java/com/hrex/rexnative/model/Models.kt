package com.hrex.rexnative.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.util.UUID

@Serializable
data class Host(
    val id: String = newId(),
    val name: String = "",
    val host: String = "",
    val port: Int = 22,
    val username: String = "",
    @SerialName("rex_command") val rexCommand: String = "",
    @SerialName("rex_server") val rexServer: String = "",
    @SerialName("known_host_key") val knownHostKey: String? = null,
    @SerialName("use_tailscale") val useTailscale: Boolean = false,
) {
    val displayName: String get() = name.trim().ifEmpty { host }
    val endpoint: String get() = "$host:$port"

    companion object {
        fun newId(): String = UUID.randomUUID().toString().replace("-", "")
    }
}

fun newId(): String = Host.newId()

enum class AppConnectionStatus {
    Idle,
    Connecting,
    Connected,
    Reconnecting,
    Disconnected,
    Error,
}

enum class AppSessionStatus {
    Idle,
    Working,
    Waiting,
    Finished,
    Failed,
}

enum class SshStage {
    TCP,
    HANDSHAKE,
    AUTH,
    REX,
    DIAL_STDIO,
    WELCOME,
    READY,
}

data class SessionSummary(
    val sessionId: String,
    var label: String,
)

data class RexView(
    val revision: Int,
    val sessionId: String,
    val label: String,
    val activeWindowId: String?,
    val windows: List<RexWindow>,
) {
    val activeWindow: RexWindow?
        get() {
            if (windows.isEmpty()) return null
            val id = activeWindowId
            if (id != null) {
                windows.firstOrNull { it.windowId == id }?.let { return it }
            }
            return windows.first()
        }

    val allBlocks: List<RexBlock>
        get() = windows.flatMap { it.blocks }

    val focusedBlock: RexBlock?
        get() {
            val window = activeWindow ?: return null
            val id = window.focusedBlockId
            if (id != null) {
                window.blocks.firstOrNull { it.blockId == id }?.let { return it }
            }
            return window.blocks.firstOrNull()
        }

    companion object {
        fun fromJson(json: JsonObject): RexView = RexView(
            revision = json.int("revision") ?: 0,
            sessionId = json.str("session_id") ?: "",
            label = json.str("label") ?: "",
            activeWindowId = json.str("active_window_id"),
            windows = json.array("windows")
                ?.mapNotNull { (it as? JsonObject)?.let(RexWindow::fromJson) }
                ?: emptyList(),
        )
    }
}

data class RexWindow(
    val windowId: String,
    val label: String,
    val focusedBlockId: String?,
    val layers: List<RexLayer>,
) {
    val blocks: List<RexBlock>
        get() {
            val tiled = layers.filter { it.kind == "tiled" }
            val source = tiled.firstOrNull() ?: layers.firstOrNull()
            return source?.blocks ?: emptyList()
        }

    companion object {
        fun fromJson(json: JsonObject): RexWindow = RexWindow(
            windowId = json.str("window_id") ?: "",
            label = json.str("label") ?: "",
            focusedBlockId = json.str("focused_block_id"),
            layers = json.array("layers")
                ?.mapNotNull { (it as? JsonObject)?.let(RexLayer::fromJson) }
                ?: emptyList(),
        )
    }
}

data class RexLayer(
    val layerId: String,
    val kind: String,
    val blocks: List<RexBlock>,
) {
    companion object {
        fun fromJson(json: JsonObject): RexLayer = RexLayer(
            layerId = json.str("layer_id") ?: "",
            kind = json.str("kind") ?: "tiled",
            blocks = json.array("blocks")
                ?.mapNotNull { (it as? JsonObject)?.let(RexBlock::fromJson) }
                ?: emptyList(),
        )
    }
}

data class RexBlock(
    val blockId: String,
    val label: String,
    val creatorName: String,
    val flavor: String,
    val owner: String?,
) {
    val isTerminal: Boolean
        get() = creatorName == "com.superlogical.terminal"

    companion object {
        fun fromJson(json: JsonObject): RexBlock = RexBlock(
            blockId = json.str("block_id") ?: "",
            label = json.str("label") ?: "",
            creatorName = json.str("creator_name") ?: "",
            flavor = json.str("flavor") ?: "",
            owner = json.str("owner"),
        )
    }
}

data class RexPort(
    val port: Int,
    val address: String,
    val protocol: String,
    val pid: Int?,
    val firstSeenAt: String,
) {
    val key: String get() = "$protocol/$address/$port"

    companion object {
        fun fromJson(json: JsonObject): RexPort = RexPort(
            port = json.int("port") ?: 0,
            address = json.str("address") ?: "",
            protocol = json.str("protocol") ?: "tcp",
            pid = json.int("pid"),
            firstSeenAt = json.str("first_seen_at") ?: "",
        )
    }
}

data class ProgramRecord(
    val id: String,
    val state: String,
    val kind: String?,
    val progress: Int?,
    val app: String?,
    val effectiveApp: String?,
    val title: String?,
    val msg: String?,
) {
    val isBlocked: Boolean get() = state == "blocked"
    val isError: Boolean get() = state == "error"
    val isWorking: Boolean get() = state == "working"
    val isDone: Boolean get() = state == "done"

    val priority: Int
        get() = when {
            isError -> 40
            isBlocked -> 30
            isWorking -> 20
            isDone -> 10
            else -> 0
        }

    val displayName: String get() = effectiveApp ?: app ?: "shell"

    companion object {
        fun fromJson(id: String, json: JsonObject): ProgramRecord = ProgramRecord(
            id = id,
            state = json.str("state") ?: "idle",
            kind = json.str("kind"),
            progress = json.int("progress"),
            app = json.str("app"),
            effectiveApp = json.str("effective_app"),
            title = json.str("title"),
            msg = json.str("msg"),
        )
    }
}

data class BlockRuntime(
    val sessionId: String,
    val blockId: String,
    var owner: String? = null,
    var title: String? = null,
    var pwd: String? = null,
    var ports: List<RexPort> = emptyList(),
    val records: MutableMap<String, ProgramRecord> = LinkedHashMap(),
    var exitCode: Int? = null,
    var exitError: String? = null,
    var columns: Int? = null,
    var rows: Int? = null,
) {
    val primaryRecord: ProgramRecord?
        get() {
            var best: ProgramRecord? = null
            for (record in records.values) {
                if (best == null || record.priority > best.priority) best = record
            }
            if (best != null && best.priority > 0) return best
            val code = exitCode
            if (code != null) {
                return ProgramRecord(
                    id = "",
                    state = if (code == 0) "done" else "error",
                    kind = null,
                    progress = null,
                    app = title,
                    effectiveApp = null,
                    title = null,
                    msg = exitError,
                )
            }
            return best
        }

    fun applyProgramStatus(payload: JsonObject) {
        val id = payload.str("id") ?: ""
        val record = payload.obj("record") ?: return
        records[id] = ProgramRecord.fromJson(id, record)
    }

    fun removeProgramStatus(payload: JsonObject) {
        val ids = payload.array("ids") ?: return
        for (element in ids) {
            val id = (element as? JsonPrimitive)?.contentOrNull ?: continue
            records.remove(id)
        }
    }
}

data class RexEvent(
    val type: String,
    val sessionId: String? = null,
    val blockId: String? = null,
    val creatorName: String? = null,
    val name: String? = null,
    val payload: JsonObject = JsonObject(emptyMap()),
) {
    val isBlockEvent: Boolean get() = type == "block_event"

    companion object {
        fun fromEnvelope(element: JsonElement?): RexEvent? {
            val root = element as? JsonObject ?: return null
            val type = root.str("type") ?: return null
            val inner = root.obj("payload") ?: JsonObject(emptyMap())
            if (type == "session_event") {
                val sessionId = inner.str("session_id")
                val event = inner.obj("event") ?: return null
                val eventType = event.str("type") ?: return null
                val eventPayload = event.obj("payload") ?: JsonObject(emptyMap())
                if (eventType == "block_event") {
                    return RexEvent(
                        type = "block_event",
                        sessionId = sessionId,
                        blockId = eventPayload.str("block_id"),
                        creatorName = eventPayload.str("creator_name"),
                        name = eventPayload.str("name"),
                        payload = eventPayload.obj("payload") ?: JsonObject(emptyMap()),
                    )
                }
                return RexEvent(
                    type = eventType,
                    sessionId = sessionId,
                    payload = eventPayload,
                )
            }
            return RexEvent(type = type, payload = inner)
        }
    }
}

data class ConnectionTestResult(
    val success: Boolean,
    val message: String,
    val revision: Int? = null,
    val stage: SshStage? = null,
    val timings: Map<SshStage, Long> = emptyMap(),
    val rttMs: Int? = null,
)

data class LogEntry(
    val message: String,
    val isError: Boolean = false,
    val time: Long = System.currentTimeMillis(),
)

fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.intOrNull

fun JsonObject.bool(key: String): Boolean? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

fun JsonObject.array(key: String): JsonArray? = this[key] as? JsonArray
