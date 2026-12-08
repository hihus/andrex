package com.hrex.rexnative.net

import android.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean

data class WsMessage(
    val opcode: Int,
    val data: ByteArray,
) {
    val isText: Boolean get() = opcode == 0x1
    val isBinary: Boolean get() = opcode == 0x2
    fun text(): String = data.toString(Charsets.UTF_8)
}

data class WebSocketCloseInfo(
    val code: Int,
    val reason: String,
)

class RawWebSocketException(message: String) : Exception(message)

/**
 * Minimal RFC 6455 client that runs on any bidirectional byte stream. It is used
 * for both `/api/control` (text JSON) and `/api/data` (binary terminal stream).
 */
class RawWebSocket private constructor(
    private val reader: StreamReader,
    private val output: OutputStream,
    private val closeTransport: () -> Unit,
    val subprotocol: String,
    private val pingIntervalMs: Long,
    private val pongTimeoutMs: Long,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val closed = AtomicBoolean(false)
    private val _messages = Channel<WsMessage>(Channel.BUFFERED)
    private val _rtt = MutableSharedFlow<Int>(extraBufferCapacity = 16)
    private val done = CompletableDeferred<WebSocketCloseInfo?>()

    @Volatile
    var lastRttMs: Int? = null
        private set

    @Volatile
    private var lastActivity = System.currentTimeMillis()

    @Volatile
    private var pingSentAt: Long = 0L

    @Volatile
    private var pingOutstanding = false

    private var rttWaiter: CompletableDeferred<Int>? = null
    private var fragmentOpcode: Int? = null
    private val fragments = ArrayList<Byte>()

    val messages: Flow<WsMessage> get() = _messages.receiveAsFlow()
    val rttMs: SharedFlow<Int> get() = _rtt
    val closedSignal: CompletableDeferred<WebSocketCloseInfo?> get() = done

    init {
        scope.launch { readLoop() }
        scope.launch { keepaliveLoop() }
    }

    private suspend fun readLoop() {
        try {
            while (!closed.get()) {
                val frame = reader.readFrame()
                lastActivity = System.currentTimeMillis()
                when (frame.opcode) {
                    0x9 -> sendFrame(0xA, frame.payload)
                    0xA -> onPong()
                    0x8 -> {
                        val info = parseClose(frame.payload)
                        if (!closed.get()) {
                            runCatching { sendFrame(0x8, encodeClose(info.code, "")) }
                        }
                        finish(info)
                        return
                    }
                    0x0 -> {
                        val op = fragmentOpcode
                        if (op == null) {
                            throw RawWebSocketException("continuation without data frame")
                        }
                        fragments.addAll(frame.payload.toList())
                        if (frame.fin) {
                            val data = fragments.toByteArray()
                            fragments.clear()
                            fragmentOpcode = null
                            _messages.send(WsMessage(op, data))
                        }
                    }
                    0x1, 0x2 -> {
                        if (fragmentOpcode != null) {
                            throw RawWebSocketException("new data frame during fragmentation")
                        }
                        if (frame.fin) {
                            _messages.send(WsMessage(frame.opcode, frame.payload))
                        } else {
                            fragmentOpcode = frame.opcode
                            fragments.clear()
                            fragments.addAll(frame.payload.toList())
                        }
                    }
                    else -> throw RawWebSocketException("unknown frame opcode ${frame.opcode}")
                }
            }
        } catch (t: Throwable) {
            fail(t)
        }
    }

    private suspend fun keepaliveLoop() {
        while (!closed.get()) {
            kotlinx.coroutines.delay(1000L)
            if (closed.get()) return
            val now = System.currentTimeMillis()
            if (pingOutstanding && now - pingSentAt > pongTimeoutMs) {
                fail(RawWebSocketException("server did not answer a ping"))
                return
            }
            if (now - lastActivity > pingIntervalMs + pongTimeoutMs * 2) {
                fail(RawWebSocketException("connection went idle"))
                return
            }
            if (!pingOutstanding && now - pingSentAt >= pingIntervalMs) {
                pingSentAt = now
                pingOutstanding = true
                runCatching { sendFrame(0x9, ByteArray(0)) }
            }
        }
    }

    private suspend fun onPong() {
        if (!pingOutstanding) return
        val sentAt = pingSentAt
        pingOutstanding = false
        val rtt = (System.currentTimeMillis() - sentAt).toInt().coerceAtLeast(0)
        lastRttMs = rtt
        _rtt.tryEmit(rtt)
        rttWaiter?.let {
            rttWaiter = null
            if (!it.isCompleted) it.complete(rtt)
        }
    }

    suspend fun measureRtt(timeoutMs: Long = 5000L): Int {
        val waiter = CompletableDeferred<Int>()
        rttWaiter = waiter
        pingSentAt = System.currentTimeMillis()
        pingOutstanding = true
        sendFrame(0x9, ByteArray(0))
        return withTimeoutOrNull(timeoutMs) { waiter.await() }
            ?: run {
                if (rttWaiter === waiter) rttWaiter = null
                throw RawWebSocketException("timed out waiting for a pong")
            }
    }

    suspend fun sendText(text: String) = sendFrame(0x1, text.toByteArray(Charsets.UTF_8))

    suspend fun sendBinary(data: ByteArray) = sendFrame(0x2, data)

    suspend fun sendPing(payload: ByteArray = ByteArray(0)) = sendFrame(0x9, payload)

    private suspend fun sendFrame(opcode: Int, payload: ByteArray) {
        if (closed.get() && opcode != 0x8) return
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                val header = ArrayList<Byte>(14)
                header.add((0x80 or opcode).toByte())
                val length = payload.size
                when {
                    length < 126 -> header.add((0x80 or length).toByte())
                    length < 65536 -> {
                        header.add((0x80 or 126).toByte())
                        header.add(((length ushr 8) and 0xff).toByte())
                        header.add((length and 0xff).toByte())
                    }
                    else -> {
                        header.add((0x80 or 127).toByte())
                        for (i in 7 downTo 0) {
                            header.add(((length.toLong() ushr (i * 8)) and 0xff).toByte())
                        }
                    }
                }
                val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
                header.addAll(mask.toList())
                val masked = ByteArray(length)
                for (i in payload.indices) {
                    masked[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                }
                output.write(header.toByteArray())
                if (masked.isNotEmpty()) output.write(masked)
                output.flush()
            }
        }
    }

    private fun finish(info: WebSocketCloseInfo?) {
        if (!closed.compareAndSet(false, true)) return
        _messages.close()
        if (!done.isCompleted) done.complete(info)
        rttWaiter?.let {
            rttWaiter = null
            if (!it.isCompleted) it.completeExceptionally(RawWebSocketException("socket closed"))
        }
        runCatching { closeTransport() }
        scope.cancel()
    }

    private fun fail(error: Throwable) {
        if (!closed.compareAndSet(false, true)) return
        _messages.close(error)
        if (!done.isCompleted) done.completeExceptionally(error)
        rttWaiter?.let {
            rttWaiter = null
            if (!it.isCompleted) it.completeExceptionally(error)
        }
        runCatching { closeTransport() }
        scope.cancel()
    }

    suspend fun close(code: Int = 1000, reason: String = "") {
        if (closed.get()) return
        runCatching { sendFrame(0x8, encodeClose(code, reason)) }
        finish(WebSocketCloseInfo(code, reason))
    }

    override fun close() {
        if (closed.getAndSet(true)) return
        _messages.close()
        if (!done.isCompleted) done.complete(null)
        runCatching { closeTransport() }
        scope.cancel()
    }

    private fun parseClose(payload: ByteArray): WebSocketCloseInfo {
        if (payload.size < 2) return WebSocketCloseInfo(1005, "")
        val code = ((payload[0].toInt() and 0xff) shl 8) or (payload[1].toInt() and 0xff)
        val reason = if (payload.size > 2) {
            String(payload, 2, payload.size - 2, Charsets.UTF_8)
        } else {
            ""
        }
        return WebSocketCloseInfo(code, reason)
    }

    private fun encodeClose(code: Int, reason: String): ByteArray {
        val reasonBytes = reason.toByteArray(Charsets.UTF_8)
        val data = ByteArray(2 + reasonBytes.size)
        data[0] = ((code ushr 8) and 0xff).toByte()
        data[1] = (code and 0xff).toByte()
        reasonBytes.copyInto(data, 2)
        return data
    }

    data class Frame(
        val fin: Boolean,
        val opcode: Int,
        val payload: ByteArray,
    )

    class StreamReader(private val input: InputStream) {
        private val buffer = ByteArray(65536)
        private var start = 0
        private var end = 0

        private fun ensure(): Boolean {
            if (start < end) return true
            start = 0
            end = input.read(buffer)
            return end > 0
        }

        fun readExact(length: Int): ByteArray {
            if (length == 0) return ByteArray(0)
            val result = ByteArray(length)
            var copied = 0
            while (copied < length) {
                if (!ensure()) throw RawWebSocketException("unexpected end of stream")
                val take = minOf(length - copied, end - start)
                System.arraycopy(buffer, start, result, copied, take)
                start += take
                copied += take
            }
            return result
        }

        fun readHttpHead(): String {
            val bytes = ArrayList<Byte>(1024)
            while (bytes.size < 65536) {
                val b = readExact(1)[0].toInt() and 0xff
                bytes.add(b.toByte())
                val n = bytes.size
                if (n >= 4 &&
                    bytes[n - 4] == 13.toByte() &&
                    bytes[n - 3] == 10.toByte() &&
                    bytes[n - 2] == 13.toByte() &&
                    bytes[n - 1] == 10.toByte()
                ) {
                    return String(bytes.toByteArray(), 0, n - 4, Charsets.UTF_8)
                }
            }
            throw RawWebSocketException("HTTP response headers are too large")
        }

        fun readFrame(): Frame {
            val header = readExact(2)
            val fin = (header[0].toInt() and 0x80) != 0
            val rsv = header[0].toInt() and 0x70
            val opcode = header[0].toInt() and 0x0f
            val masked = (header[1].toInt() and 0x80) != 0
            var length = (header[1].toInt() and 0x7f).toLong()
            if (rsv != 0) throw RawWebSocketException("server set reserved frame bits")
            if (length == 126L) {
                val ext = readExact(2)
                length = (((ext[0].toInt() and 0xff) shl 8) or (ext[1].toInt() and 0xff)).toLong()
            } else if (length == 127L) {
                val ext = readExact(8)
                length = 0
                for (b in ext) {
                    length = (length shl 8) or (b.toLong() and 0xff)
                }
                if (length < 0 || length > 0x7fffffffL) {
                    throw RawWebSocketException("frame is too large")
                }
            }
            if (length > 8L * 1024L * 1024L) {
                throw RawWebSocketException("frame is too large")
            }
            val mask = if (masked) readExact(4) else null
            val payload = readExact(length.toInt())
            if (mask != null) {
                for (i in payload.indices) {
                    payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                }
            }
            return Frame(fin, opcode, payload)
        }
    }

    companion object {
        private const val GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        suspend fun connect(
            input: InputStream,
            output: OutputStream,
            path: String,
            subprotocol: String,
            host: String = "localhost",
            handshakeTimeoutMs: Long = 15000L,
            pingIntervalMs: Long = 20000L,
            pongTimeoutMs: Long = 20000L,
            closeTransport: () -> Unit,
        ): RawWebSocket = withContext(Dispatchers.IO) {
            val reader = StreamReader(input)
            val keyBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val key = Base64.encodeToString(keyBytes, Base64.NO_WRAP)
            val request = buildString {
                append("GET $path HTTP/1.1\r\n")
                append("Host: $host\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: $key\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("Sec-WebSocket-Protocol: $subprotocol\r\n")
                append("\r\n")
            }
            output.write(request.toByteArray(Charsets.UTF_8))
            output.flush()

            val head = withTimeoutOrNull(handshakeTimeoutMs) { reader.readHttpHead() }
                ?: run {
                    runCatching { closeTransport() }
                    throw RawWebSocketException("timed out waiting for the upgrade response")
                }
            val lines = head.split("\r\n")
            val statusLine = lines.firstOrNull() ?: ""
            if (!statusLine.contains(" 101 ")) {
                runCatching { closeTransport() }
                throw RawWebSocketException("server refused the upgrade: $statusLine")
            }
            val headers = HashMap<String, String>()
            for (line in lines.drop(1)) {
                val index = line.indexOf(':')
                if (index <= 0) continue
                headers[line.substring(0, index).trim().lowercase()] =
                    line.substring(index + 1).trim()
            }
            if (headers["upgrade"]?.lowercase() != "websocket" ||
                !(headers["connection"]?.lowercase()?.contains("upgrade") ?: false)
            ) {
                runCatching { closeTransport() }
                throw RawWebSocketException("server did not upgrade to WebSocket")
            }
            val expected = Base64.encodeToString(
                MessageDigest.getInstance("SHA-1")
                    .digest("$key$GUID".toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP,
            )
            if (headers["sec-websocket-accept"] != expected) {
                runCatching { closeTransport() }
                throw RawWebSocketException("invalid Sec-WebSocket-Accept")
            }
            val accepted = headers["sec-websocket-protocol"]
            if (accepted != subprotocol) {
                runCatching { closeTransport() }
                throw RawWebSocketException(
                    "server selected subprotocol ${accepted ?: "(none)"}, expected $subprotocol",
                )
            }
            if (headers.containsKey("sec-websocket-extensions")) {
                runCatching { closeTransport() }
                throw RawWebSocketException("server enabled an unexpected extension")
            }
            RawWebSocket(
                reader = reader,
                output = output,
                closeTransport = closeTransport,
                subprotocol = subprotocol,
                pingIntervalMs = pingIntervalMs,
                pongTimeoutMs = pongTimeoutMs,
            )
        }
    }
}
