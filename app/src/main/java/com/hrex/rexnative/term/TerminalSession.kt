package com.hrex.rexnative.term

import android.util.Log
import androidx.compose.ui.graphics.Color
import com.hrex.rexnative.model.bool
import com.hrex.rexnative.model.int
import com.hrex.rexnative.model.str
import com.hrex.rexnative.net.RexApiException
import com.hrex.rexnative.net.RexConnection
import com.hrex.rexnative.net.RexDataConnection
import com.hrex.rexnative.net.SshTransport
import com.hrex.rexnative.net.TerminalApcMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.connectbot.terminal.TerminalDimensions
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory

enum class TerminalSessionStatus {
    Connecting,
    Restoring,
    Ready,
    Reconnecting,
    Closed,
    Error,
}

data class TerminalUiState(
    val status: TerminalSessionStatus = TerminalSessionStatus.Connecting,
    val error: String? = null,
    val exitCode: Int? = null,
    val fallbackUsed: Boolean = false,
)

class TerminalSession(
    private val rex: RexConnection,
    private val transport: SshTransport,
    private val sessionId: String,
    private val blockId: String,
    private val ownMode: String,
    private val takeTicket: () -> String?,
    private val ownerScope: CoroutineScope,
    private val onLog: (String) -> Unit,
) : AutoCloseable {
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inputQueue = Channel<ByteArray>(Channel.UNLIMITED)
    private val _state = MutableStateFlow(TerminalUiState())
    private val _modes = MutableStateFlow(TerminalModes())
    private val modeTracker = TerminalModeTracker()

    // The terminal stream, the emulator and the format-vt resync all run on
    // different threads; this lock keeps bytes ordered while a resync is in
    // flight instead of interleaving them with the snapshot.
    private val outputLock = Any()
    private var resyncing = false
    private val resyncBuffer = ArrayList<ByteArray>()
    private var refreshing = false
    private var lastRefreshAt = 0L

    val state: StateFlow<TerminalUiState> = _state
    val modes: StateFlow<TerminalModes> = _modes
    val emulator: TerminalEmulator = TerminalEmulatorFactory.create(
        initialRows = 24,
        initialCols = 80,
        defaultForeground = Color(0xFFD7DEE8),
        defaultBackground = Color(0xFF0B0D10),
        onKeyboardInput = { bytes -> enqueueInput(bytes) },
        onResize = { dimensions -> onResize(dimensions) },
        onBell = { /* No audible bell in the app. */ },
        onClipboardCopy = { /* OSC 52 writes are ignored for now. */ },
    )
    private var data: RexDataConnection? = null
    private var reconnectJob: Job? = null
    private var started = false
    private var closed = false

    @Volatile
    private var seeded = false
    private var attempt = 0
    private var lastResize: String? = null
    private var pendingData = ArrayList<ByteArray>()

    init {
        sessionScope.launch {
            for (bytes in inputQueue) {
                sendInputNow(bytes)
            }
        }
    }

    fun start() {
        if (started || closed) return
        started = true
        sessionScope.launch { startInternal() }
    }

    private suspend fun startInternal() {
        Log.i(TAG, "start session=$sessionId block=$blockId")
        _state.value = _state.value.copy(
            status = TerminalSessionStatus.Connecting,
            error = null,
        )
        ownBlock()
        _state.value = _state.value.copy(status = TerminalSessionStatus.Restoring)
        val seed = runCatching { formatVt() }.getOrElse { error ->
            onLog("format vt seed failed: ${error.message}")
            null
        }
        if (seed != null) {
            _state.value = _state.value.copy(fallbackUsed = false)
        } else {
            _state.value = _state.value.copy(fallbackUsed = true)
        }
        finishInitialSeed(seed)
        openData(first = true)
    }

    private suspend fun ownBlock() {
        val payload = buildJsonObject {
            put("session_id", sessionId)
            put("block_ids", buildJsonArray { add(JsonPrimitive(blockId)) })
            put("mode", ownMode)
        }
        try {
            rex.request("session.own_block", payload)
            Log.i(TAG, "own_block ok block=$blockId")
        } catch (error: RexApiException) {
            if (error.code == "conflict") {
                runCatching {
                    rex.request(
                        "session.attach",
                        buildJsonObject { put("session_id", sessionId) },
                    )
                }
                runCatching { rex.request("session.own_block", payload) }
                Log.i(TAG, "own_block retried after attach block=$blockId")
            } else {
                Log.w(TAG, "own_block failed block=$blockId: ${error.message}")
                onLog("own_block failed: ${error.message}")
            }
        } catch (error: Throwable) {
            Log.w(TAG, "own_block failed block=$blockId: ${error.message}")
            onLog("own_block failed: ${error.message}")
        }
    }

    private suspend fun openData(first: Boolean) {
        if (closed) return
        if (!first) _state.value = _state.value.copy(status = TerminalSessionStatus.Reconnecting)
        val connection = runCatching {
            RexDataConnection.open(
                control = rex,
                opener = transport::openWebSocket,
                sessionId = sessionId,
                blockId = blockId,
                onSnapshot = { snapshot ->
                    onLog("terminal snapshot: ${snapshot.size} bytes")
                },
                onData = { bytes ->
                    synchronized(outputLock) {
                        when {
                            !seeded -> pendingData.add(bytes)
                            resyncing -> resyncBuffer.add(bytes)
                            else -> applyOutput(bytes)
                        }
                    }
                },
                onMessage = { message -> handleApc(message) },
                onSnapshotTimeout = { onLog("terminal snapshot timed out") },
                initialTicket = takeTicket(),
                scope = sessionScope,
            )
        }.getOrElse { error ->
            Log.w(TAG, "openData failed block=$blockId: ${error.message}")
            onLog("terminal data failed: ${error.message}")
            _state.value = _state.value.copy(
                status = TerminalSessionStatus.Error,
                error = error.message ?: error.toString(),
            )
            scheduleReconnect()
            return
        }
        data = connection
        attempt = 0
        _state.value = _state.value.copy(
            status = TerminalSessionStatus.Ready,
            error = null,
        )
        sessionScope.launch {
            val info = connection.done.await()
            if (!closed) {
                Log.w(TAG, "data closed block=$blockId code=${info?.code} reason=${info?.reason}")
                onLog("terminal data closed")
                scheduleReconnect()
            }
        }
    }

    private fun finishInitialSeed(seed: String?) {
        synchronized(outputLock) {
            if (seed != null) {
                val bytes = seed.toByteArray(Charsets.UTF_8)
                emulator.clearScreen()
                modeTracker.reset()
                modeTracker.feed(bytes)
                emulator.writeInput(bytes)
            }
            for (bytes in pendingData) applyOutput(bytes)
            pendingData.clear()
            seeded = true
            publishModes()
        }
    }

    private fun applyOutput(bytes: ByteArray) {
        modeTracker.feed(bytes)
        emulator.writeInput(bytes)
        publishModes()
    }

    private fun publishModes() {
        val next = TerminalModes(
            alternateScreen = modeTracker.alternateScreen,
            mouseTracking = modeTracker.mouseTracking,
            sgrMouse = modeTracker.sgrMouse,
        )
        if (_modes.value != next) _modes.value = next
    }

    private fun scheduleReconnect() {
        if (closed) return
        reconnectJob?.cancel()
        attempt++
        val seconds = (1 shl (attempt - 1).coerceIn(0, 4)).coerceIn(1, 15)
        _state.value = _state.value.copy(status = TerminalSessionStatus.Reconnecting)
        onLog("restarting terminal stream in ${seconds}s")
        reconnectJob = sessionScope.launch {
            delay(seconds * 1000L)
            if (closed) return@launch
            Log.i(TAG, "reconnecting terminal block=$blockId")
            runCatching { data?.close() }
            data = null
            // A control reconnect drops attachments; re-attach and re-own
            // before asking for the terminal seed or a data ticket.
            ownBlock()
            val seed = runCatching { formatVt() }.getOrNull()
            if (seed != null) {
                _state.value = _state.value.copy(fallbackUsed = false)
            }
            finishInitialSeed(seed)
            openData(first = false)
        }
    }

    private fun handleApc(message: TerminalApcMessage) {
        when (message.type) {
            "resize" -> {
                // The Compose view drives the emulator size; the server size is
                // reported by the resize callback below.
            }
            "child_exited" -> {
                val code = message.payload.int("exit_code")
                _state.value = _state.value.copy(exitCode = code)
            }
            else -> Unit
        }
    }

    private fun onResize(dimensions: TerminalDimensions) {
        val columns = dimensions.columns
        val rows = dimensions.rows
        if (columns <= 0 || rows <= 0) return
        val signature = "$columns/$rows"
        if (signature == lastResize) return
        lastResize = signature
        sessionScope.launch {
            delay(250)
            if (closed) return@launch
            pushResize(dimensions)
            refreshAfterResize()
        }
    }

    /**
     * The first snapshot is usually taken before the view has measured, so it
     * can still be formatted for another client's geometry. Once our resize
     * has reached Rex, rebuild the screen from the server state.
     */
    private suspend fun refreshAfterResize() {
        repeat(4) {
            if (closed) return
            if (_state.value.status == TerminalSessionStatus.Ready) {
                delay(250)
                refreshScreen(force = true)
                return
            }
            delay(300)
        }
    }

    private suspend fun pushResize(dimensions: TerminalDimensions) {
        val columns = dimensions.columns
        val rows = dimensions.rows
        if (columns <= 0 || rows <= 0) return
        val args = buildJsonObject {
            put("columns", columns)
            put("rows", rows)
            if (dimensions.widthPixels > 0) {
                put("cell_width_px", dimensions.widthPixels / columns)
            }
            if (dimensions.heightPixels > 0) {
                put("cell_height_px", dimensions.heightPixels / rows)
            }
        }
        runCatching {
            rex.request(
                "com.superlogical.terminal.resize",
                buildJsonObject {
                    put("session_id", sessionId)
                    put("block_id", blockId)
                    put("args", args)
                },
            )
        }.onFailure {
            onLog("terminal resize failed: ${it.message}")
        }
    }

    private suspend fun formatVt(): String {
        val buffer = StringBuilder()
        var offset = 0
        var id: Int? = null
        var first = true
        while (true) {
            val payload: JsonObject
            if (first) {
                val result = rex.request(
                    "com.superlogical.terminal.format",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("block_id", blockId)
                        put(
                            "args",
                            buildJsonObject {
                                put("format", "vt")
                                put("extra_palette", true)
                                put("extra_modes", true)
                                put("extra_cursor", true)
                                put("max_bytes", 900000)
                            },
                        )
                    },
                )
                payload = result as? JsonObject
                    ?: throw IllegalStateException("format returned an invalid result")
                first = false
            } else {
                val result = rex.request(
                    "com.superlogical.terminal.blob_read",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("block_id", blockId)
                        put(
                            "args",
                            buildJsonObject {
                                put("id", id ?: 0)
                                put("offset", offset)
                                put("max_bytes", 900000)
                            },
                        )
                    },
                )
                payload = result as? JsonObject
                    ?: throw IllegalStateException("blob_read returned an invalid result")
            }
            val content = payload.str("content") ?: payload.str("data") ?: ""
            buffer.append(content)
            offset += content.toByteArray(Charsets.UTF_8).size
            val nextId = payload.int("id")
            val eof = payload.bool("eof") == true
            if (nextId == null || eof) break
            id = nextId
        }
        Log.i(TAG, "format vt seed bytes=${buffer.length} block=$blockId")
        return buffer.toString()
    }

    fun retry() {
        if (closed) return
        sessionScope.launch {
            runCatching { data?.close() }
            data = null
            attempt = 0
            openData(first = false)
        }
    }

    /**
     * Re-reads the authoritative VT snapshot from Rex. Switching between
     * clients (PC and phone) leaves the local emulator with incremental bytes
     * that were produced for another width, so the screen has to be rebuilt
     * from the server state before continuing.
     */
    fun refreshScreen(force: Boolean = false) {
        if (closed) return
        if (_state.value.status != TerminalSessionStatus.Ready) return
        sessionScope.launch {
            if (closed || refreshing) return@launch
            val now = System.currentTimeMillis()
            if (!force && now - lastRefreshAt < 800) return@launch
            lastRefreshAt = now
            refreshing = true
            _state.value = _state.value.copy(status = TerminalSessionStatus.Restoring)
            synchronized(outputLock) { resyncing = true }
            var seed: String? = null
            try {
                // Re-assert this device's geometry before asking for the
                // snapshot, otherwise Rex still formats for the other
                // client's width.
                pushResize(emulator.dimensions)
                delay(150)
                if (closed) return@launch
                ownBlock()
                seed = runCatching { formatVt() }.getOrElse { error ->
                    onLog("format vt refresh failed: ${error.message}")
                    null
                }
            } finally {
                finishResync(seed)
                refreshing = false
            }
            _state.value = _state.value.copy(
                status = TerminalSessionStatus.Ready,
                fallbackUsed = seed == null,
            )
        }
    }

    private fun finishResync(seed: String?) {
        synchronized(outputLock) {
            if (seed != null) {
                val bytes = seed.toByteArray(Charsets.UTF_8)
                emulator.clearScreen()
                modeTracker.reset()
                modeTracker.feed(bytes)
                emulator.writeInput(bytes)
            }
            for (pending in resyncBuffer) applyOutput(pending)
            resyncBuffer.clear()
            resyncing = false
            publishModes()
        }
    }

    /**
     * Turns a vertical swipe into something a full-screen TUI understands:
     * a mouse wheel event when the app enabled mouse tracking, otherwise a
     * page key. Plain shells keep using termlib's scrollback.
     */
    fun sendScroll(up: Boolean) {
        if (closed) return
        val dimensions = emulator.dimensions
        val columns = dimensions.columns.coerceAtLeast(1)
        val rows = dimensions.rows.coerceAtLeast(1)
        val column = (columns / 2 + 1).coerceAtMost(223)
        val row = (rows / 2 + 1).coerceAtMost(223)
        val current = _modes.value
        val bytes = when {
            current.mouseTracking && current.sgrMouse ->
                "\u001b[<${if (up) 64 else 65};$column;${row}M"
                    .toByteArray(Charsets.US_ASCII)
            current.mouseTracking ->
                byteArrayOf(
                    0x1b,
                    0x5b,
                    0x4d,
                    (32 + if (up) 64 else 65).toByte(),
                    (32 + column).toByte(),
                    (32 + row).toByte(),
                )
            else -> (if (up) "\u001b[5~" else "\u001b[6~").toByteArray(Charsets.US_ASCII)
        }
        sendBytes(bytes)
    }

    fun sendBytes(bytes: ByteArray) {
        if (bytes.isEmpty() || closed) return
        inputQueue.trySend(bytes)
    }

    fun sendText(text: String) {
        if (text.isEmpty() || closed) return
        inputQueue.trySend(text.toByteArray(Charsets.UTF_8))
    }

    fun sendPrompt(text: String) {
        val trimmed = text.trimEnd()
        if (trimmed.isEmpty()) return
        inputQueue.trySend(trimmed.toByteArray(Charsets.UTF_8))
        inputQueue.trySend(byteArrayOf(0x0d))
    }

    private fun enqueueInput(bytes: ByteArray) {
        if (bytes.isEmpty() || closed) return
        inputQueue.trySend(bytes)
    }

    private suspend fun sendInputNow(bytes: ByteArray) {
        if (closed || !rex.isConnected) return
        val text = String(bytes, Charsets.UTF_8)
        if (text.isEmpty()) return
        runCatching {
            rex.request(
                "com.superlogical.terminal.write",
                buildJsonObject {
                    put("session_id", sessionId)
                    put("block_id", blockId)
                    put("args", buildJsonObject { put("data", text) })
                },
            )
        }.onFailure {
            onLog("terminal write failed: ${it.message}")
        }
    }

    override fun close() {
        if (closed) return
        Log.i(TAG, "close terminal block=$blockId")
        closed = true
        reconnectJob?.cancel()
        val connection = data
        data = null
        sessionScope.cancel()
        ownerScope.launch(Dispatchers.IO) {
            runCatching { connection?.close() }
            runCatching {
                rex.request(
                    "session.disown_block",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("block_ids", buildJsonArray { add(JsonPrimitive(blockId)) })
                    },
                )
            }
        }
        runCatching { emulator.close() }
    }

    companion object {
        private const val TAG = "RexTerm"
    }
}
