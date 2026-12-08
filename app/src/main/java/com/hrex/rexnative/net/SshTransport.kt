package com.hrex.rexnative.net

import android.util.Log
import com.hrex.rexnative.model.Host
import com.hrex.rexnative.model.SshStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.PublicKey
import java.util.concurrent.atomic.AtomicBoolean

class SshTransportException(
    val stage: SshStage,
    override val message: String,
) : Exception(message)

class LocalForward(
    val localPort: Int,
    private val serverSocket: ServerSocket,
    private val forwarder: LocalPortForwarder,
    private val job: Job,
) : AutoCloseable {
    override fun close() {
        job.cancel()
        runCatching { forwarder.close() }
        runCatching { serverSocket.close() }
    }
}

class SshTransport(
    private val host: Host,
    private val password: String,
    private val scope: CoroutineScope,
    private val onHostKey: suspend (type: String, fingerprint: String) -> Boolean,
    private val onLog: (String) -> Unit,
    private val onStage: (SshStage, String) -> Unit,
) : AutoCloseable {
    private var client: SSHClient? = null
    private val channelGate = Mutex()

    val isConnected: Boolean get() = client?.isConnected == true

    suspend fun connect(timeoutMs: Int = 30000) = withContext(Dispatchers.IO) {
        onStage(SshStage.TCP, "Connecting to ${host.host}:${host.port}")
        val ssh = SSHClient()
        ssh.connectTimeout = timeoutMs
        ssh.timeout = timeoutMs
        ssh.addHostKeyVerifier(object : HostKeyVerifier {
            override fun verify(hostname: String?, port: Int, key: PublicKey): Boolean {
                val fingerprint = fingerprint(key)
                onStage(SshStage.HANDSHAKE, "Host key ${key.algorithm} $fingerprint")
                val known = host.knownHostKey?.takeIf { it.isNotBlank() }
                if (known != null) return known == fingerprint
                return runBlocking { onHostKey(key.algorithm, fingerprint) }
            }

            override fun findExistingAlgorithms(hostname: String?, port: Int): List<String> {
                return emptyList()
            }
        })
        try {
            ssh.connect(host.host, host.port)
        } catch (t: Throwable) {
            runCatching { ssh.close() }
            throw SshTransportException(
                SshStage.HANDSHAKE,
                t.message ?: t.toString(),
            )
        }
        onStage(SshStage.AUTH, "Authenticating as ${host.username}")
        try {
            ssh.authPassword(host.username, password)
        } catch (t: Throwable) {
            runCatching { ssh.close() }
            throw SshTransportException(
                SshStage.AUTH,
                t.message ?: t.toString(),
            )
        }
        client = ssh
        Log.i(TAG, "SSH connected ${host.endpoint}")
        onLog("SSH connected to ${host.endpoint}")
    }

    suspend fun openWebSocket(path: String, subprotocol: String): RawWebSocket =
        withContext(Dispatchers.IO) {
            val ssh = client ?: throw SshTransportException(
                SshStage.REX,
                "SSH is not connected",
            )
            Log.i(TAG, "openWebSocket path=$path sshConnected=${ssh.isConnected}")
            onStage(SshStage.DIAL_STDIO, "Starting rex __internal dial-stdio")
            // Opening and closing channels must not overlap: closing one exec
            // channel while another is being opened made the OpenSSH/frp
            // endpoint drop the whole transport. Serialise the two operations.
            val command = channelGate.withLock {
                val opened = try {
                    ssh.startSession()
                } catch (t: Throwable) {
                    throw SshTransportException(SshStage.REX, t.message ?: t.toString())
                }
                try {
                    opened.exec(commandLine())
                } catch (t: Throwable) {
                    runCatching { opened.close() }
                    throw SshTransportException(SshStage.REX, t.message ?: t.toString())
                }
            }
            val stderrJob = scope.launch(Dispatchers.IO) {
                runCatching {
                    command.errorStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            if (line.isNotBlank()) onLog("rex: $line")
                        }
                    }
                }
            }
            val handshakeTimedOut = AtomicBoolean(false)
            // Session.Command and Session are the same SSHj channel object.
            // Close it exactly once and only inside the channel gate.
            val channelClosed = AtomicBoolean(false)
            val closeChannel: () -> Unit = {
                if (channelClosed.compareAndSet(false, true)) {
                    Log.i(
                        TAG,
                        "closing SSH channel path=$path sshConnected=${runCatching { ssh.isConnected }.getOrDefault(false)}",
                    )
                    scope.launch(Dispatchers.IO) {
                        channelGate.withLock {
                            runCatching { command.outputStream.close() }
                            runCatching { command.close() }
                        }
                        stderrJob.cancel()
                    }
                    Unit
                }
            }
            val watchdog = scope.launch(Dispatchers.IO) {
                delay(15000)
                if (!channelClosed.get()) {
                    handshakeTimedOut.set(true)
                    closeChannel()
                }
            }
            try {
                onStage(SshStage.WELCOME, "Opening $path")
                RawWebSocket.connect(
                    input = command.inputStream,
                    output = command.outputStream,
                    path = path,
                    subprotocol = subprotocol,
                    handshakeTimeoutMs = 15000,
                    pingIntervalMs = 20000,
                    pongTimeoutMs = 20000,
                    closeTransport = closeChannel,
                )
            } catch (t: Throwable) {
                closeChannel()
                val message = if (handshakeTimedOut.get()) {
                    "timed out waiting for the rex dial-stdio handshake"
                } else {
                    t.message ?: t.toString()
                }
                throw SshTransportException(SshStage.REX, message)
            } finally {
                watchdog.cancel()
            }
        }

    suspend fun forwardLocal(remoteHost: String, remotePort: Int): LocalForward =
        withContext(Dispatchers.IO) {
            val ssh = client ?: throw SshTransportException(
                SshStage.REX,
                "SSH is not connected",
            )
            val serverSocket = ServerSocket(
                0,
                50,
                InetAddress.getByName("127.0.0.1"),
            )
            val parameters = Parameters(
                "127.0.0.1",
                serverSocket.localPort,
                remoteHost,
                remotePort,
            )
            val forwarder = ssh.newLocalPortForwarder(parameters, serverSocket)
            val job = scope.launch(Dispatchers.IO) {
                runCatching { forwarder.listen() }
            }
            LocalForward(serverSocket.localPort, serverSocket, forwarder, job)
        }

    fun commandLine(): String {
        val custom = host.rexCommand.trim()
        val server = host.rexServer.trim()
        val envPrefix = if (server.isEmpty()) "" else "REX_SERVER=${shellQuote(server)} "
        if (custom.isNotEmpty()) {
            return "${envPrefix}sh -c ${shellQuote("exec $custom __internal dial-stdio")}"
        }
        return "${envPrefix}sh -c ${shellQuote(defaultScript)}"
    }

    override fun close() {
        Log.w(TAG, "SSH close called", Throwable("SSH close stack"))
        val ssh = client
        client = null
        runCatching { ssh?.close() }
    }

    companion object {
        private const val TAG = "RexSsh"

        private val DEFAULT_SCRIPT = """
if command -v rex >/dev/null 2>&1; then
  rex_path=${'$'}(command -v rex)
  echo "rex: using ${'$'}rex_path" >&2
  exec "${'$'}rex_path" __internal dial-stdio
fi
for rex_path in \
  "${'$'}HOME/.local/bin/rex" \
  /usr/local/bin/rex \
  /opt/homebrew/bin/rex \
  "/Applications/Rex Server.app/Contents/MacOS/rex" \
  "${'$'}HOME/Library/Application Support/com.superlogical.rex/RexServer/Versions/Current/Rex Server.app/Contents/MacOS/rex"
do
  if [ -x "${'$'}rex_path" ]; then
    echo "rex: using ${'$'}rex_path" >&2
    exec "${'$'}rex_path" __internal dial-stdio
  fi
done
echo "rex not found: install Rex Server or set a custom remote rex command in the host settings" >&2
exit 127
"""

        private val defaultScript: String = DEFAULT_SCRIPT.trimIndent()

        private fun shellQuote(value: String): String =
            "'" + value.replace("'", "'\"'\"'") + "'"

        fun fingerprint(key: PublicKey): String {
            // Use the SSH wire-format public key blob, not the X.509 encoding,
            // so the value matches `ssh-keygen -lf` and OpenSSH known_hosts.
            val blob = Buffer.PlainBuffer().putPublicKey(key).compactData
            val digest = MessageDigest.getInstance("SHA-256").digest(blob)
            val base64 = android.util.Base64.encodeToString(
                digest,
                android.util.Base64.NO_WRAP,
            ).trimEnd('=')
            return "SHA256:$base64"
        }
    }
}
