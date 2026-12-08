package com.hrex.rexnative.net

import android.util.Log
import com.hrex.rexnative.model.RexEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class RexConnectionState {
    Disconnected,
    Connecting,
    Connected,
    Reconnecting,
}

class RexApiException(
    val code: String,
    override val message: String,
    val status: Int,
) : Exception("$code ($status): $message") {
    val isSessionNotFound: Boolean get() = code == "session_not_found"
}

typealias RexWebSocketOpener = suspend (path: String, subprotocol: String) -> RawWebSocket

class RexConnection(
    private val opener: RexWebSocketOpener,
    private val scope: CoroutineScope,
    private val onLog: (String) -> Unit,
    private val onReady: suspend () -> Unit,
    private val clientName: String = "Rex Native",
    private val clientVersion: String = "1.0",
    private val apiRevision: Int = 31,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonElement?>>()
    private val nextRequestId = AtomicInteger(1)
    private val closed = AtomicBoolean(false)
    private val opening = AtomicBoolean(false)

    private var socket: RawWebSocket? = null
    private var messageJob: Job? = null
    private var rttJob: Job? = null
    private var reconnectJob: Job? = null
    private var attempt = 0
    private var reconnectToken: String? = null

    private val _states = MutableStateFlow(RexConnectionState.Disconnected)
    private val _events = MutableSharedFlow<RexEvent>(extraBufferCapacity = 512)
    private val _rtt = MutableSharedFlow<Int>(extraBufferCapacity = 32)

    val states: StateFlow<RexConnectionState> = _states
    val events: SharedFlow<RexEvent> = _events
    val rttMs: SharedFlow<Int> = _rtt

    @Volatile
    var clientId: String? = null
        private set

    @Volatile
    var negotiatedRevision: Int? = null
        private set

    @Volatile
    var lastRttMs: Int? = null
        private set

    @Volatile
    var lastError: String? = null
        private set

    val isConnected: Boolean
        get() = _states.value == RexConnectionState.Connected

    suspend fun connect() {
        closed.set(false)
        if (_states.value == RexConnectionState.Connected) return
        _states.value = RexConnectionState.Connecting
        open()
    }

    private suspend fun open() {
        if (closed.get() || !opening.compareAndSet(false, true)) return
        try {
            Log.i(TAG, "opening control WebSocket")
            onLog("Opening control WebSocket")
            val ws = withTimeoutOrNull(15000) {
                opener(CONTROL_PATH, CONTROL_PROTOCOL)
            } ?: throw RexApiException(
                "timeout",
                "timed out opening the control WebSocket",
                504,
            )
            socket = ws
            val welcome = CompletableDeferred<JsonObject>()
            messageJob = scope.launch(Dispatchers.IO) {
                try {
                    ws.messages.collect { message ->
                        if (!welcome.isCompleted) {
                            if (!message.isText) {
                                welcome.completeExceptionally(
                                    RexApiException(
                                        "protocol_error",
                                        "welcome was not text",
                                        0,
                                    ),
                                )
                                return@collect
                            }
                            val decoded = runCatching {
                                json.parseToJsonElement(message.text()).jsonObject
                            }.getOrNull()
                            if (decoded == null ||
                                decoded["type"]?.toString()?.trim('"') != "welcome" ||
                                decoded["protocol"]?.toString()?.trim('"') != CONTROL_PROTOCOL
                            ) {
                                welcome.completeExceptionally(
                                    RexApiException(
                                        "protocol_error",
                                        "unexpected first message from server",
                                        0,
                                    ),
                                )
                                return@collect
                            }
                            welcome.complete(decoded)
                            return@collect
                        }
                        handleMessage(message)
                    }
                    if (welcome.isCompleted) {
                        val info = runCatching { ws.closedSignal.await() }.getOrNull()
                        onSocketLost(
                            ws,
                            "control socket closed ${info?.code ?: ""} ${info?.reason ?: ""}".trim(),
                        )
                    } else {
                        welcome.completeExceptionally(
                            RexApiException(
                                "protocol_error",
                                "connection closed before welcome",
                                0,
                            ),
                        )
                    }
                } catch (t: Throwable) {
                    if (!welcome.isCompleted) {
                        welcome.completeExceptionally(t)
                    } else {
                        onSocketLost(ws, t.message ?: t.toString())
                    }
                }
            }

            val hello = buildJsonObject {
                put("type", "hello")
                put("api_revision", apiRevision)
                put(
                    "client",
                    buildJsonObject {
                        put("kind", "app")
                        put("name", clientName)
                        put("version", clientVersion)
                        put("platform", "other")
                    },
                )
                reconnectToken?.let { put("reconnect_token", it) }
            }
            ws.sendText(hello.toString())
            val welcomeObject = withTimeout(10000) { welcome.await() }
            if (closed.get()) {
                teardown(ws)
                return
            }
            Log.i(TAG, "welcome api=${welcomeObject["api_revision"]}")
            val client = welcomeObject["client"] as? JsonObject
            clientId = client?.get("id")?.toString()?.trim('"')
            Log.i(TAG, "control client id=$clientId")
            val token = client?.get("reconnect_token")?.toString()?.trim('"')
            if (!token.isNullOrEmpty()) reconnectToken = token
            negotiatedRevision =
                (welcomeObject["api_revision"] as? kotlinx.serialization.json.JsonPrimitive)?.int
                    ?: apiRevision
            attempt = 0
            lastError = null
            onLog("Control connection ready (api ${negotiatedRevision ?: 0})")
            _states.value = RexConnectionState.Connected
            rttJob = scope.launch(Dispatchers.IO) {
                ws.rttMs.collect { rtt ->
                    lastRttMs = rtt
                    _rtt.emit(rtt)
                }
            }
            scope.launch(Dispatchers.Main.immediate) {
                try {
                    onReady()
                } catch (t: Throwable) {
                    onLog("Failed to restore connection state: ${t.message}")
                    lastError = t.message
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "control open failed", t)
            lastError = t.message ?: t.toString()
            onLog("Control connection failed: ${t.message}")
            socket?.let { teardown(it) }
            scheduleReconnect()
        } finally {
            opening.set(false)
        }
    }

    private suspend fun handleMessage(message: WsMessage) {
        if (!message.isText) return
        val decoded = runCatching {
            json.parseToJsonElement(message.text()).jsonObject
        }.getOrNull() ?: return
        when (decoded["type"]?.toString()?.trim('"')) {
            "response" -> {
                val id = decoded["id"]?.toString()?.trim('"') ?: return
                val completer = pending.remove(id) ?: return
                if (completer.isCompleted) return
                val error = decoded["error"] as? JsonObject
                if (error != null) {
                    completer.completeExceptionally(
                        RexApiException(
                            error["code"]?.toString()?.trim('"') ?: "internal",
                            error["message"]?.toString()?.trim('"') ?: "request failed",
                            (error["status"] as? kotlinx.serialization.json.JsonPrimitive)?.int ?: 500,
                        ),
                    )
                } else {
                    completer.complete(decoded["payload"])
                }
            }
            "event" -> {
                RexEvent.fromEnvelope(decoded["payload"])?.let { _events.tryEmit(it) }
            }
        }
    }

    suspend fun request(
        method: String,
        payload: JsonObject? = null,
        timeoutMs: Long = 20000,
    ): JsonElement? {
        if (!isConnected) {
            throw RexApiException(
                "client_unavailable",
                "control connection is not open",
                409,
            )
        }
        val id = nextRequestId.getAndIncrement().toString()
        val completer = CompletableDeferred<JsonElement?>()
        pending[id] = completer
        val message = buildJsonObject {
            put("type", "request")
            put("id", id)
            put("method", method)
            if (payload != null) put("payload", payload)
        }
        val ws = socket
        if (ws == null) {
            pending.remove(id)
            throw RexApiException(
                "client_unavailable",
                "control connection is not open",
                409,
            )
        }
        try {
            ws.sendText(message.toString())
        } catch (t: Throwable) {
            pending.remove(id)
            throw t
        }
        return try {
            withTimeout(timeoutMs) { completer.await() }
        } catch (t: TimeoutCancellationException) {
            throw RexApiException("timeout", "$method timed out", 504)
        } finally {
            pending.remove(id)
        }
    }

    suspend fun measureRtt(timeoutMs: Long = 5000): Int {
        val ws = socket ?: throw RexApiException(
            "client_unavailable",
            "control connection is not open",
            409,
        )
        val rtt = ws.measureRtt(timeoutMs)
        lastRttMs = rtt
        return rtt
    }

    fun onSocketLost(ws: RawWebSocket, reason: String) {
        if (closed.get() || socket !== ws) return
        if (_states.value == RexConnectionState.Reconnecting) return
        Log.w(TAG, "control lost: $reason")
        lastError = reason
        onLog("Control connection lost: $reason")
        failPending(reason)
        teardown(ws)
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        if (closed.get()) return
        reconnectJob?.cancel()
        _states.value = RexConnectionState.Reconnecting
        attempt++
        val seconds = (1 shl (attempt - 1).coerceIn(0, 5)).coerceIn(1, 30)
        Log.w(TAG, "reconnect in ${seconds}s (attempt $attempt)")
        onLog("Reconnecting in ${seconds}s (attempt $attempt)")
        reconnectJob = scope.launch(Dispatchers.IO) {
            delay(seconds * 1000L)
            if (!closed.get()) open()
        }
    }

    private fun failPending(reason: String) {
        val entries = pending.toMap()
        pending.clear()
        for (completer in entries.values) {
            if (!completer.isCompleted) {
                completer.completeExceptionally(
                    RexApiException("client_unavailable", reason, 409),
                )
            }
        }
    }

    private fun teardown(ws: RawWebSocket) {
        if (socket === ws) socket = null
        messageJob?.cancel()
        messageJob = null
        rttJob?.cancel()
        rttJob = null
        runCatching { ws.close() }
    }

    fun close() {
        if (closed.getAndSet(true)) return
        Log.i(TAG, "closing control connection")
        reconnectJob?.cancel()
        reconnectJob = null
        failPending("connection closed")
        socket?.let { teardown(it) }
        _states.value = RexConnectionState.Disconnected
    }

    companion object {
        const val CONTROL_PATH = "/api/control"
        const val CONTROL_PROTOCOL = "rex.control.v1"
        private const val TAG = "RexConn"
    }
}
