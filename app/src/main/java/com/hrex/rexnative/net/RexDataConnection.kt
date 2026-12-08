package com.hrex.rexnative.net

import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

class RexDataException(message: String) : Exception(message)

class RexDataConnection private constructor(
    val sessionId: String,
    val blockId: String,
    val channelNonce: ULong,
    val parser: TerminalStreamParser,
    private val socket: RawWebSocket,
    private val job: Job,
) : AutoCloseable {
    val done = CompletableDeferred<WebSocketCloseInfo?>()
    private var closed = false
    private var closeNotified = false

    override fun close() {
        if (closed) return
        closed = true
        job.cancel()
        kotlinx.coroutines.runBlocking {
            runCatching { socket.close(1000, "") }
        }
        if (!done.isCompleted) done.complete(null)
    }

    internal fun notifyClosed(info: WebSocketCloseInfo?) {
        if (!done.isCompleted) done.complete(info)
    }

    internal fun markCloseNotified(): Boolean {
        if (closeNotified) return false
        closeNotified = true
        return true
    }

    companion object {
        const val DATA_PATH = "/api/data"
        const val TERMINAL_PROTOCOL = "rex.data.terminal.v1"

        suspend fun open(
            control: RexConnection,
            opener: RexWebSocketOpener,
            sessionId: String,
            blockId: String,
            onSnapshot: (ByteArray) -> Unit,
            onData: (ByteArray) -> Unit,
            onMessage: (TerminalApcMessage) -> Unit,
            onSnapshotTimeout: () -> Unit = {},
            initialTicket: String? = null,
            scope: CoroutineScope,
            snapshotTimeoutMs: Long = 5000,
            handshakeTimeoutMs: Long = 10000,
        ): RexDataConnection {
            var ticketText = initialTicket
            if (ticketText.isNullOrEmpty()) {
                val payload = buildJsonObject {
                    put("session_id", sessionId)
                    put("block_id", blockId)
                    put("data_ref_id", "terminal")
                    put("subprotocol", TERMINAL_PROTOCOL)
                }
                val result = control.request("data.connect", payload)
                ticketText = (result as? JsonObject)?.get("ticket")?.let {
                    (it as? JsonPrimitive)?.contentOrNull
                }
                if (ticketText.isNullOrEmpty()) {
                    throw RexDataException("data.connect did not return a ticket")
                }
            }
            val ticket = try {
                Base64.decode(
                    ticketText,
                    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
                )
            } catch (t: Throwable) {
                throw RexDataException("invalid data ticket")
            }
            if (ticket.size != 16) {
                throw RexDataException("ticket is ${ticket.size} bytes, expected 16")
            }

            val socket = withTimeout(handshakeTimeoutMs) {
                opener(DATA_PATH, TERMINAL_PROTOCOL)
            }
            val welcome = CompletableDeferred<ByteArray>()
            val lock = Any()
            val pendingData = ArrayList<ByteArray>()
            var parser: TerminalStreamParser? = null
            var welcomeDone = false

            val job = scope.launch(Dispatchers.IO) {
                try {
                    socket.messages.collect { message ->
                        if (!message.isBinary) return@collect
                        val data = message.data
                        if (!welcomeDone) {
                            if (data.isEmpty()) return@collect
                            if (data[0] == 0x82.toByte()) {
                                val reason = if (data.size > 1) data[1].toInt() and 0xff else 0
                                welcome.completeExceptionally(
                                    RexDataException(
                                        "server rejected the data handshake (reason $reason)",
                                    ),
                                )
                                return@collect
                            }
                            if (data[0] != 0x81.toByte() || data.size < 32) {
                                welcome.completeExceptionally(
                                    RexDataException(
                                        "unexpected data handshake ${data.size} bytes",
                                    ),
                                )
                                return@collect
                            }
                            welcomeDone = true
                            welcome.complete(data.copyOfRange(0, 32))
                            return@collect
                        }
                        synchronized(lock) {
                            val p = parser
                            if (p == null) pendingData.add(data) else p.add(data)
                        }
                    }
                    welcome.completeExceptionally(
                        RexDataException("data connection closed during handshake"),
                    )
                } catch (t: Throwable) {
                    if (!welcome.isCompleted) {
                        welcome.completeExceptionally(t)
                    }
                }
            }

            val hello = ByteArray(17)
            hello[0] = 0x01
            ticket.copyInto(hello, 1)
            try {
                socket.sendBinary(hello)
            } catch (t: Throwable) {
                job.cancel()
                runCatching { socket.close() }
                throw RexDataException("failed to send the data HELLO: ${t.message}")
            }

            val welcomeBytes = try {
                withTimeout(handshakeTimeoutMs) { welcome.await() }
            } catch (t: Throwable) {
                job.cancel()
                runCatching { socket.close() }
                throw t
            }
            val nonce = TerminalStreamParser.nonceFromWelcome(welcomeBytes)
            val streamParser = TerminalStreamParser(
                nonce = nonce,
                onSnapshot = onSnapshot,
                onData = onData,
                onMessage = onMessage,
            )
            val connection = RexDataConnection(
                sessionId = sessionId,
                blockId = blockId,
                channelNonce = nonce,
                parser = streamParser,
                socket = socket,
                job = job,
            )
            synchronized(lock) {
                parser = streamParser
                for (data in pendingData) streamParser.add(data)
                pendingData.clear()
            }

            scope.launch(Dispatchers.IO) {
                delay(snapshotTimeoutMs)
                if (!streamParser.hasSnapshot) {
                    streamParser.abandonSnapshot()
                    onSnapshotTimeout()
                }
            }

            scope.launch(Dispatchers.IO) {
                val info = try {
                    socket.closedSignal.await()
                } catch (t: Throwable) {
                    null
                }
                connection.notifyClosed(info)
                if (connection.markCloseNotified()) {
                    // The caller observes `done`; the terminal session reconnects.
                }
            }

            return connection
        }
    }
}
