package com.hrex.rexnative.state

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hrex.rexnative.R
import com.hrex.rexnative.model.AppConnectionStatus
import com.hrex.rexnative.model.AppSessionStatus
import com.hrex.rexnative.model.BlockRuntime
import com.hrex.rexnative.model.ConnectionTestResult
import com.hrex.rexnative.model.Host
import com.hrex.rexnative.model.LogEntry
import com.hrex.rexnative.model.ProgramRecord
import com.hrex.rexnative.model.RexBlock
import com.hrex.rexnative.model.RexEvent
import com.hrex.rexnative.model.RexPort
import com.hrex.rexnative.model.RexView
import com.hrex.rexnative.model.SessionSummary
import com.hrex.rexnative.model.SshStage
import com.hrex.rexnative.model.array
import com.hrex.rexnative.model.bool
import com.hrex.rexnative.model.int
import com.hrex.rexnative.model.obj
import com.hrex.rexnative.model.str
import com.hrex.rexnative.net.LocalForward
import com.hrex.rexnative.net.RexApiException
import com.hrex.rexnative.net.RexConnection
import com.hrex.rexnative.net.RexConnectionState
import com.hrex.rexnative.net.RexDataConnection
import com.hrex.rexnative.net.SshTransport
import com.hrex.rexnative.net.SshTransportException
import com.hrex.rexnative.term.TerminalSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap

data class HostKeyRequest(
    val host: Host,
    val type: String,
    val fingerprint: String,
)

data class UiState(
    val initialized: Boolean = false,
    val hosts: List<Host> = emptyList(),
    val selectedHost: Host? = null,
    val connectionStatus: AppConnectionStatus = AppConnectionStatus.Idle,
    val lastError: String? = null,
    val sessions: List<SessionSummary> = emptyList(),
    val views: Map<String, RexView> = emptyMap(),
    val blocks: Map<String, BlockRuntime> = emptyMap(),
    val activeSessionId: String? = null,
    val logs: List<LogEntry> = emptyList(),
    val rttMs: Int? = null,
    val stageTimings: Map<SshStage, Long> = emptyMap(),
    val ownBlockMode: String = "take",
    val hostKeyRequest: HostKeyRequest? = null,
    val testResult: ConnectionTestResult? = null,
    val testing: Boolean = false,
    val connecting: Boolean = false,
    val connectionGeneration: Int = 0,
    val language: String = "system",
    val orientation: String = "portrait",
    val quickKeyOrder: List<String> = emptyList(),
    val revision: Long = 0,
)

private data class DataTicket(
    val sessionId: String,
    val ticket: String,
    val expiresAt: Long,
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val hostStore = HostStore(application)
    private val credentialStore = CredentialStore(application)

    private val hosts = mutableListOf<Host>()
    private var selectedHost: Host? = null
    private val sessions = LinkedHashMap<String, SessionSummary>()
    private val views = LinkedHashMap<String, RexView>()
    private val blocks = LinkedHashMap<String, BlockRuntime>()
    private val logs = mutableListOf<LogEntry>()
    private val attachedSessions = mutableSetOf<String>()
    private val attachingSessions = mutableSetOf<String>()
    private val runtimeLoaded = mutableSetOf<String>()
    private val dataTickets = mutableMapOf<String, DataTicket>()
    private val forwards = mutableMapOf<String, LocalForward>()
    private val viewRefreshJobs = mutableMapOf<String, Job>()
    private val stageTimings = ConcurrentHashMap<SshStage, Long>()

    private var connection: RexConnection? = null
    private var transport: SshTransport? = null
    private var eventJob: Job? = null
    private var stateJob: Job? = null
    private var rttJob: Job? = null
    private var readyDeferred: CompletableDeferred<Unit>? = null
    private var reconnectWatchdog: Job? = null
    private var publishJob: Job? = null
    private var backgroundJob: Job? = null
    private var backgroundDisconnected = false
    private var hostKeyDeferred: CompletableDeferred<Boolean>? = null

    private var connectionStatus = AppConnectionStatus.Idle
    private var lastError: String? = null
    private var activeSessionId: String? = null
    private var preferredSessionId: String? = null
    private var rttMs: Int? = null
    private var ownBlockMode = "take"
    private var language = com.hrex.rexnative.LocaleHelper.SYSTEM
    private var orientation = com.hrex.rexnative.OrientationHelper.PORTRAIT
    private var quickKeyOrder: List<String> = com.hrex.rexnative.model.QuickKey.defaultOrder
    private var connectionGeneration = 0
    private var connecting = false
    private var testing = false
    private var testResult: ConnectionTestResult? = null
    private var hostKeyRequest: HostKeyRequest? = null
    private var stateRevision = 0L

    @Volatile
    private var stageStart = System.currentTimeMillis()

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    init {
        ownBlockMode = hostStore.ownBlockMode
        language = hostStore.language
        orientation = hostStore.orientation
        quickKeyOrder = com.hrex.rexnative.model.QuickKey
            .parse(hostStore.quickKeyOrder)
            .map { it.id }
        hosts.addAll(hostStore.loadHosts())
        selectedHost = hosts.firstOrNull { it.id == hostStore.lastHostId }
        publish()
    }

    fun passwordFor(host: Host): String? = credentialStore.readPassword(host.id)

    fun saveHost(host: Host, password: String? = null) {
        val index = hosts.indexOfFirst { it.id == host.id }
        if (index >= 0) hosts[index] = host else hosts.add(host)
        hostStore.saveHosts(hosts)
        if (!password.isNullOrEmpty()) credentialStore.writePassword(host.id, password)
        selectedHost = host
        hostStore.lastHostId = host.id
        publish()
    }

    fun deleteHost(host: Host) {
        hosts.removeAll { it.id == host.id }
        hostStore.saveHosts(hosts)
        credentialStore.deletePassword(host.id)
        if (selectedHost?.id == host.id) selectedHost = null
        publish()
    }

    fun setOwnBlockMode(mode: String) {
        ownBlockMode = mode
        hostStore.ownBlockMode = mode
        publish()
    }

    fun setLanguage(value: String) {
        language = value
        hostStore.language = value
        publish()
    }

    fun setOrientation(value: String) {
        orientation = value
        hostStore.orientation = value
        publish()
    }

    fun setQuickKeyOrder(ids: List<String>) {
        val normalized = com.hrex.rexnative.model.QuickKey
            .ordered(ids)
            .map { it.id }
        quickKeyOrder = normalized
        hostStore.quickKeyOrder = normalized.joinToString(",")
        publish()
    }

    fun respondHostKey(accept: Boolean) {
        hostKeyDeferred?.complete(accept)
    }

    fun addLog(message: String, isError: Boolean = false) {
        viewModelScope.launch {
            logs.add(LogEntry(message, isError))
            if (logs.size > 500) logs.subList(0, logs.size - 500).clear()
            schedulePublish()
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            logs.clear()
            publish()
        }
    }

    fun connect(host: Host, password: String) {
        if (connecting) return
        viewModelScope.launch {
            if (host.useTailscale && !com.hrex.rexnative.TailscaleHelper.isVpnActive(getApplication())) {
                selectedHost = host
                hostStore.lastHostId = host.id
                lastError = getApplication<Application>().getString(R.string.tailscale_not_connected)
                connectionStatus = AppConnectionStatus.Error
                connecting = false
                addLog(lastError ?: "Tailscale is not connected", true)
                publish()
                return@launch
            }
            val preferred = preferredSessionId ?: activeSessionId
            disconnectInternal(clear = true)
            preferredSessionId = preferred
            selectedHost = host
            hostStore.lastHostId = host.id
            connecting = true
            connectionStatus = AppConnectionStatus.Connecting
            lastError = null
            rttMs = null
            stageTimings.clear()
            stageStart = System.currentTimeMillis()
            addLog("Connecting to ${host.endpoint}")
            publish()
            try {
                val effective = host.copy(
                    knownHostKey = host.knownHostKey
                        ?: hostStore.knownHostKey(host.endpoint),
                )
                val tx = SshTransport(
                    host = effective,
                    password = password,
                    scope = viewModelScope,
                    onHostKey = { type, fingerprint ->
                        requestHostKey(effective, type, fingerprint)
                    },
                    onLog = { addLog(it) },
                    onStage = { stage, detail -> recordStage(stage, detail) },
                )
                transport = tx
                tx.connect()
                val conn = RexConnection(
                    opener = tx::openWebSocket,
                    scope = viewModelScope,
                    onLog = { addLog(it) },
                    onReady = { bootstrap() },
                )
                connection = conn
                subscribe(conn)
                readyDeferred = CompletableDeferred()
                conn.connect()
                withTimeoutOrNull(30000) { readyDeferred?.await() }
                connectionStatus = AppConnectionStatus.Connected
                connecting = false
                connectionGeneration++
                addLog("Connected to ${host.endpoint}")
                publish()
                viewModelScope.launch {
                    runCatching { conn.measureRtt() }.onSuccess {
                        rttMs = it
                        publish()
                    }
                }
            } catch (error: SshTransportException) {
                Log.e(TAG, "SSH connection failed", error)
                lastError = error.message
                connectionStatus = AppConnectionStatus.Error
                connecting = false
                addLog(error.message, true)
                disconnectInternal(clear = false)
                publish()
            } catch (error: Throwable) {
                Log.e(TAG, "connect failed", error)
                lastError = error.message ?: error.toString()
                connectionStatus = AppConnectionStatus.Error
                connecting = false
                addLog(lastError ?: "connection failed", true)
                disconnectInternal(clear = false)
                publish()
            }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            disconnectInternal(clear = true)
            publish()
        }
    }

    fun reconnectLast() {
        val host = selectedHost ?: return
        val password = credentialStore.readPassword(host.id)
        if (password.isNullOrEmpty()) {
            addLog("No saved password for ${host.endpoint}", true)
            return
        }
        connect(host, password)
    }

    fun openTailscale() {
        if (!com.hrex.rexnative.TailscaleHelper.open(getApplication())) {
            addLog(
                getApplication<Application>().getString(R.string.tailscale_open_failed),
                true,
            )
        }
    }

    fun onBackground() {
        if (!isConnected()) return
        backgroundJob?.cancel()
        backgroundJob = viewModelScope.launch {
            delay(60000)
            backgroundDisconnected = true
            disconnectInternal(clear = false)
            publish()
        }
    }

    fun onForeground() {
        backgroundJob?.cancel()
        backgroundJob = null
        if (backgroundDisconnected) {
            backgroundDisconnected = false
            reconnectLast()
        }
    }

    fun isConnected(): Boolean =
        connectionStatus == AppConnectionStatus.Connected

    private fun subscribe(conn: RexConnection) {
        eventJob?.cancel()
        stateJob?.cancel()
        rttJob?.cancel()
        eventJob = viewModelScope.launch {
            conn.events.collect { handleEvent(it) }
        }
        stateJob = viewModelScope.launch {
            var firstState = true
            conn.states.collect { state ->
                if (firstState && state == RexConnectionState.Disconnected) {
                    firstState = false
                    return@collect
                }
                firstState = false
                connectionStatus = when (state) {
                    RexConnectionState.Connecting -> AppConnectionStatus.Connecting
                    RexConnectionState.Connected -> AppConnectionStatus.Connected
                    RexConnectionState.Reconnecting -> AppConnectionStatus.Reconnecting
                    RexConnectionState.Disconnected -> AppConnectionStatus.Disconnected
                }
                if (state == RexConnectionState.Reconnecting ||
                    state == RexConnectionState.Disconnected
                ) {
                    attachedSessions.clear()
                    dataTickets.clear()
                    rttMs = null
                }
                if (state == RexConnectionState.Reconnecting) {
                    if (transport?.isConnected != true) {
                        // Retrying the control WebSocket on a dead SSH transport
                        // can never succeed; rebuild the whole SSH connection
                        // right away instead of waiting for the watchdog.
                        Log.w(TAG, "SSH transport lost; rebuilding connection")
                        addLog("SSH transport lost; rebuilding connection", true)
                        reconnectLast()
                    } else {
                        startReconnectWatchdog()
                    }
                } else if (state == RexConnectionState.Connected) {
                    reconnectWatchdog?.cancel()
                    reconnectWatchdog = null
                }
                schedulePublish()
            }
        }
        rttJob = viewModelScope.launch {
            conn.rttMs.collect {
                rttMs = it
                schedulePublish()
            }
        }
    }

    private fun startReconnectWatchdog() {
        reconnectWatchdog?.cancel()
        reconnectWatchdog = viewModelScope.launch {
            delay(15000)
            if (connectionStatus == AppConnectionStatus.Reconnecting) {
                Log.w(TAG, "control reconnect stalled; rebuilding SSH connection")
                addLog("Control reconnect stalled; rebuilding SSH connection", true)
                reconnectWatchdog = null
                reconnectLast()
            }
        }
    }

    private suspend fun bootstrap() {
        val conn = connection ?: return
        try {
            addLog("Bootstrapping Rex connection")
            val preferred = preferredSessionId ?: activeSessionId
            val payload = buildJsonObject {
                put("event_scope", "all")
                if (preferred != null) put("preferred_session_id", preferred)
                put(
                    "data_tickets",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("creator_name", "com.superlogical.terminal")
                                put("data_ref_id", "terminal")
                                put("subprotocol", RexDataConnection.TERMINAL_PROTOCOL)
                            },
                        )
                    },
                )
            }
            val result: JsonObject = try {
                conn.request("session.bootstrap", payload) as? JsonObject
                    ?: JsonObject(emptyMap())
            } catch (error: RexApiException) {
                addLog(
                    "session.bootstrap unavailable (${error.code}); falling back to attach_all",
                )
                val fallback = conn.request(
                    "session.attach_all",
                    buildJsonObject { put("event_scope", "all") },
                ) as? JsonObject ?: JsonObject(emptyMap())
                buildJsonObject { put("attach_all", fallback) }
            }

            attachedSessions.clear()
            dataTickets.clear()
            blocks.clear()
            runtimeLoaded.clear()

            val attachAll = result.obj("attach_all")
            val list = attachAll?.array("sessions")
            val loaded = mutableSetOf<String>()
            if (list != null) {
                for (element in list) {
                    val obj = element as? JsonObject ?: continue
                    val id = obj.str("session_id") ?: continue
                    val label = obj.str("label") ?: ""
                    loaded.add(id)
                    val existing = sessions[id]
                    if (existing == null) {
                        sessions[id] = SessionSummary(id, label)
                    } else {
                        existing.label = label
                    }
                }
            }
            val stale = sessions.keys.filter { it !in loaded }
            for (id in stale) {
                sessions.remove(id)
                views.remove(id)
            }

            fun adopt(value: JsonObject?) {
                if (value == null) return
                val session = value.obj("session")
                if (session != null) {
                    val id = session.str("session_id")
                    val label = session.str("label") ?: ""
                    if (id != null) {
                        attachedSessions.add(id)
                        sessions.getOrPut(id) { SessionSummary(id, label) }.label = label
                    }
                }
                val view = value.obj("view")
                if (view != null) storeView(RexView.fromJson(view))
            }

            result.array("attached_sessions")?.forEach { adopt(it as? JsonObject) }
            adopt(result.obj("selected_session"))

            result.array("data_tickets")?.forEach { element ->
                val obj = element as? JsonObject ?: return@forEach
                val sessionId = obj.str("session_id") ?: return@forEach
                val blockId = obj.str("block_id") ?: return@forEach
                val ticket = obj.str("ticket") ?: return@forEach
                val expires = obj.int("expires_in_ms") ?: 60000
                dataTickets[blockId] = DataTicket(
                    sessionId,
                    ticket,
                    System.currentTimeMillis() + expires,
                )
            }

            for (id in attachedSessions.toList()) loadRuntimeForSession(id)
            if (activeSessionId == null && attachedSessions.isNotEmpty()) {
                activeSessionId = attachedSessions.first()
            }
            connectionStatus = AppConnectionStatus.Connected
            addLog(
                "Loaded ${sessions.size} session(s), " +
                    "attached ${attachedSessions.size}, tickets ${dataTickets.size}",
            )
            publish()
        } catch (error: Throwable) {
            Log.e(TAG, "bootstrap failed", error)
            lastError = error.message
            addLog("Failed to load sessions: ${error.message}", true)
            publish()
        } finally {
            readyDeferred?.complete(Unit)
        }
    }

    private fun storeView(view: RexView) {
        if (view.sessionId.isEmpty()) return
        val existing = views[view.sessionId]
        if (existing != null && existing.revision > view.revision) return
        views[view.sessionId] = view
        for (block in view.allBlocks) {
            val runtime = blocks.getOrPut(block.blockId) {
                BlockRuntime(view.sessionId, block.blockId)
            }
            runtime.owner = block.owner
        }
        sessions.getOrPut(view.sessionId) {
            SessionSummary(view.sessionId, view.label)
        }.label = view.label
        schedulePublish()
    }

    private fun handleEvent(event: RexEvent) {
        when (event.type) {
            "block_event" -> {
                val sessionId = event.sessionId ?: return
                handleBlockEvent(sessionId, event)
                return
            }
            "session_created" -> {
                val session = event.payload.obj("session") ?: return
                val id = session.str("session_id") ?: return
                sessions[id] = SessionSummary(id, session.str("label") ?: "")
                schedulePublish()
                return
            }
            "session_destroyed" -> {
                val id = event.payload.str("session_id") ?: event.sessionId ?: return
                sessions.remove(id)
                views.remove(id)
                attachedSessions.remove(id)
                dataTickets.entries.removeAll { it.value.sessionId == id }
                blocks.entries.removeAll { it.value.sessionId == id }
                if (activeSessionId == id) activeSessionId = null
                schedulePublish()
                return
            }
            "session_label_changed" -> {
                val id = event.payload.str("session_id") ?: event.sessionId ?: return
                val label = event.payload.str("label") ?: return
                sessions[id]?.label = label
                schedulePublish()
                return
            }
            "session_view_changed",
            "block_created",
            "block_closed",
            "window_created",
            "window_closed",
            "active_window_changed",
            -> {
                val sessionId = event.sessionId ?: return
                scheduleViewRefresh(sessionId)
            }
        }
    }

    private fun handleBlockEvent(sessionId: String, event: RexEvent) {
        val blockId = event.blockId ?: return
        val name = event.name ?: return
        val runtime = blocks.getOrPut(blockId) {
            BlockRuntime(sessionId, blockId)
        }
        when (name) {
            "program_status_changed" -> runtime.applyProgramStatus(event.payload)
            "program_status_removed" -> runtime.removeProgramStatus(event.payload)
            "ports_changed" -> {
                runtime.ports = event.payload.array("ports")
                    ?.mapNotNull { (it as? JsonObject)?.let(RexPort::fromJson) }
                    ?: emptyList()
            }
            "title_changed" -> runtime.title = event.payload.str("title")
            "pwd_changed" -> runtime.pwd = event.payload.str("pwd")
            "child_exited" -> runtime.exitCode = event.payload.int("exit_code")
            "size_changed" -> {
                runtime.columns = event.payload.int("columns")
                runtime.rows = event.payload.int("rows")
            }
            else -> return
        }
        schedulePublish()
    }

    private fun scheduleViewRefresh(sessionId: String) {
        if (sessionId !in attachedSessions) return
        viewRefreshJobs[sessionId]?.cancel()
        viewRefreshJobs[sessionId] = viewModelScope.launch {
            delay(150)
            refreshView(sessionId)
        }
    }

    private suspend fun refreshView(sessionId: String) {
        if (sessionId !in attachedSessions) return
        val conn = connection ?: return
        try {
            val payload = conn.request(
                "session.view",
                buildJsonObject { put("session_id", sessionId) },
            ) as? JsonObject ?: return
            storeView(RexView.fromJson(payload))
            loadRuntimeForSession(sessionId)
            publish()
        } catch (error: RexApiException) {
            if (error.isSessionNotFound) {
                sessions.remove(sessionId)
                views.remove(sessionId)
                attachedSessions.remove(sessionId)
                publish()
            }
        } catch (error: Throwable) {
            Log.w(TAG, "refresh view failed $sessionId: ${error.message}")
        }
    }

    private suspend fun attachSession(sessionId: String) {
        if (sessionId in attachedSessions) {
            refreshView(sessionId)
            return
        }
        val conn = connection ?: return
        if (!attachingSessions.add(sessionId)) return
        try {
            val payload = conn.request(
                "session.attach",
                buildJsonObject { put("session_id", sessionId) },
            ) as? JsonObject ?: return
            attachedSessions.add(sessionId)
            Log.i(TAG, "attached session $sessionId")
            val view = payload.obj("view")
            if (view != null) storeView(RexView.fromJson(view))
            loadRuntimeForSession(sessionId)
            publish()
        } catch (error: RexApiException) {
            if (error.isSessionNotFound) {
                sessions.remove(sessionId)
                views.remove(sessionId)
                attachedSessions.remove(sessionId)
            } else {
                Log.w(TAG, "attach failed $sessionId: ${error.message}")
                addLog("session.attach $sessionId: ${error.message}")
            }
        } catch (error: Throwable) {
            addLog("session.attach $sessionId: ${error.message}")
        } finally {
            attachingSessions.remove(sessionId)
        }
    }

    fun openSession(sessionId: String) {
        Log.i(TAG, "openSession $sessionId")
        activeSessionId = sessionId
        preferredSessionId = sessionId
        publish()
        viewModelScope.launch {
            if (sessionId !in attachedSessions) {
                attachSession(sessionId)
            } else {
                loadRuntimeForSession(sessionId)
                refreshView(sessionId)
            }
        }
    }

    fun closeSessionView() {
        activeSessionId = null
        publish()
    }

    private fun loadRuntimeForSession(sessionId: String) {
        val view = views[sessionId] ?: return
        val terminalBlocks = view.allBlocks.filter {
            it.isTerminal && it.blockId !in runtimeLoaded
        }
        for (block in terminalBlocks) {
            runtimeLoaded.add(block.blockId)
            viewModelScope.launch { loadBlockRuntime(sessionId, block) }
        }
    }

    private suspend fun loadBlockRuntime(sessionId: String, block: RexBlock) {
        val runtime = blocks.getOrPut(block.blockId) {
            BlockRuntime(sessionId, block.blockId)
        }
        runCatching {
            connection?.request(
                "com.superlogical.terminal.program_status",
                blockPayload(sessionId, block, buildJsonObject {}),
            ) as? JsonObject
        }.onSuccess { payload ->
            payload?.array("records")?.forEach { element ->
                val record = element as? JsonObject ?: return@forEach
                val id = record.str("id") ?: ""
                runtime.records[id] = ProgramRecord.fromJson(id, record)
            }
        }
        runCatching {
            connection?.request(
                "com.superlogical.terminal.ports",
                blockPayload(sessionId, block, buildJsonObject {}),
            ) as? JsonObject
        }.onSuccess { payload ->
            runtime.ports = payload?.array("ports")
                ?.mapNotNull { (it as? JsonObject)?.let(RexPort::fromJson) }
                ?: emptyList()
        }
        runCatching {
            connection?.request(
                "com.superlogical.terminal.title",
                blockPayload(sessionId, block, buildJsonObject {}),
            ) as? JsonObject
        }.onSuccess { payload ->
            runtime.title = payload?.str("title")
        }
        runCatching {
            connection?.request(
                "com.superlogical.terminal.pwd",
                blockPayload(sessionId, block, buildJsonObject {}),
            ) as? JsonObject
        }.onSuccess { payload ->
            runtime.pwd = payload?.str("pwd")
        }
        schedulePublish()
    }

    private fun blockPayload(
        sessionId: String,
        block: RexBlock,
        args: JsonObject,
    ): JsonObject = buildJsonObject {
        put("session_id", sessionId)
        put("block_id", block.blockId)
        put("args", args)
    }

    fun createSession(label: String?) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            try {
                val payload = buildJsonObject {
                    if (!label.isNullOrBlank()) put("label", label)
                    put(
                        "initial_windows",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put(
                                        "layout",
                                        buildJsonObject {
                                            put(
                                                "block",
                                                buildJsonObject {
                                                    put(
                                                        "flavor",
                                                        "com.superlogical.terminal.shell",
                                                    )
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                }
                val result = conn.request("session.create", payload) as? JsonObject
                val id = result?.str("session_id") ?: return@launch
                val summary = sessions.getOrPut(id) {
                    SessionSummary(id, label ?: "")
                }
                if (!label.isNullOrBlank()) summary.label = label
                attachSession(id)
                activeSessionId = id
                preferredSessionId = id
                publish()
            } catch (error: Throwable) {
                addLog("session.create failed: ${error.message}", true)
            }
        }
    }

    fun destroySession(sessionId: String) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            try {
                conn.request(
                    "session.destroy",
                    buildJsonObject { put("session_id", sessionId) },
                )
                sessions.remove(sessionId)
                views.remove(sessionId)
                attachedSessions.remove(sessionId)
                dataTickets.entries.removeAll { it.value.sessionId == sessionId }
                blocks.entries.removeAll { it.value.sessionId == sessionId }
                if (activeSessionId == sessionId) activeSessionId = null
                publish()
            } catch (error: Throwable) {
                addLog("session.destroy failed: ${error.message}", true)
            }
        }
    }

    fun renameSession(sessionId: String, label: String) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            try {
                conn.request(
                    "session.set_label",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("label", label)
                    },
                )
                sessions[sessionId]?.label = label
                views[sessionId]?.let {
                    views[sessionId] = it.copy(label = label, revision = it.revision + 1)
                }
                publish()
            } catch (error: Throwable) {
                addLog("session.set_label failed: ${error.message}", true)
            }
        }
    }

    fun renameWindow(sessionId: String, windowId: String, label: String) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            try {
                conn.request(
                    "session.set_window_label",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("window_id", windowId)
                        put("label", label)
                    },
                )
                refreshView(sessionId)
            } catch (error: Throwable) {
                addLog("session.set_window_label failed: ${error.message}", true)
            }
        }
    }

    fun newWindow(sessionId: String) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            try {
                conn.request(
                    "session.new_window",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put(
                            "layout",
                            buildJsonObject {
                                put(
                                    "block",
                                    buildJsonObject {
                                        put("flavor", "com.superlogical.terminal.shell")
                                    },
                                )
                            },
                        )
                    },
                )
                refreshView(sessionId)
            } catch (error: Throwable) {
                addLog("session.new_window failed: ${error.message}", true)
            }
        }
    }

    fun newSplit(sessionId: String, blockId: String, direction: String) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            try {
                conn.request(
                    "session.new_split",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("anchor_id", blockId)
                        put("direction", direction)
                        put("side", "after")
                        put("focus", true)
                        put(
                            "layout",
                            buildJsonObject {
                                put(
                                    "block",
                                    buildJsonObject {
                                        put("flavor", "com.superlogical.terminal.shell")
                                    },
                                )
                            },
                        )
                    },
                )
                refreshView(sessionId)
            } catch (error: Throwable) {
                addLog("session.new_split failed: ${error.message}", true)
            }
        }
    }

    fun closeBlock(sessionId: String, blockId: String) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            try {
                conn.request(
                    "block.close",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("block_id", blockId)
                    },
                )
                refreshView(sessionId)
            } catch (error: Throwable) {
                addLog("block.close failed: ${error.message}", true)
            }
        }
    }

    fun closeWindow(sessionId: String, windowId: String) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            try {
                conn.request(
                    "session.close_window",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("window_id", windowId)
                    },
                )
                refreshView(sessionId)
            } catch (error: Throwable) {
                addLog("session.close_window failed: ${error.message}", true)
            }
        }
    }

    fun fetchPorts(sessionId: String, blockId: String, onResult: (List<RexPort>) -> Unit) {
        viewModelScope.launch {
            val conn = connection ?: return@launch
            runCatching {
                conn.request(
                    "com.superlogical.terminal.ports",
                    buildJsonObject {
                        put("session_id", sessionId)
                        put("block_id", blockId)
                        put("args", buildJsonObject {})
                    },
                ) as? JsonObject
            }.onSuccess { payload ->
                val ports = payload?.array("ports")
                    ?.mapNotNull { (it as? JsonObject)?.let(RexPort::fromJson) }
                    ?: emptyList()
                onResult(ports)
            }.onFailure {
                addLog("terminal.ports failed: ${it.message}", true)
                onResult(emptyList())
            }
        }
    }

    suspend fun forwardPort(port: RexPort): Int? {
        forwards[port.key]?.let { return it.localPort }
        val tx = transport ?: return null
        return runCatching {
            val forward = tx.forwardLocal(remoteHost(port.address), port.port)
            forwards[port.key] = forward
            forward.localPort
        }.onFailure {
            addLog("port forward failed: ${it.message}", true)
        }.getOrNull()
    }

    fun isForwarded(port: RexPort): Boolean = forwards.containsKey(port.key)

    fun stopForward(port: RexPort) {
        forwards.remove(port.key)?.close()
    }

    fun takeDataTicket(sessionId: String, blockId: String): String? {
        val ticket = dataTickets.remove(blockId) ?: return null
        if (ticket.sessionId != sessionId || ticket.expiresAt < System.currentTimeMillis()) {
            return null
        }
        return ticket.ticket
    }

    fun createTerminalSession(sessionId: String, blockId: String): TerminalSession? {
        val conn = connection ?: return null
        val tx = transport ?: return null
        return TerminalSession(
            rex = conn,
            transport = tx,
            sessionId = sessionId,
            blockId = blockId,
            ownMode = ownBlockMode,
            takeTicket = { takeDataTicket(sessionId, blockId) },
            ownerScope = viewModelScope,
            onLog = { addLog(it) },
        )
    }

    fun testConnection(host: Host, password: String) {
        if (testing) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            if (host.useTailscale && !com.hrex.rexnative.TailscaleHelper.isVpnActive(app)) {
                testResult = ConnectionTestResult(
                    success = false,
                    message = app.getString(R.string.tailscale_not_connected),
                )
                publish()
                return@launch
            }
            testing = true
            testResult = null
            publish()
            val timings = ConcurrentHashMap<SshStage, Long>()
            val start = System.currentTimeMillis()
            val tempScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            var tx: SshTransport? = null
            var conn: RexConnection? = null
            var lastStage: SshStage? = null
            try {
                val effective = host.copy(
                    knownHostKey = host.knownHostKey
                        ?: hostStore.knownHostKey(host.endpoint),
                )
                tx = SshTransport(
                    host = effective,
                    password = password,
                    scope = tempScope,
                    onHostKey = { type, fingerprint ->
                        requestHostKey(effective, type, fingerprint)
                    },
                    onLog = { addLog(it) },
                    onStage = { stage, detail ->
                        lastStage = stage
                        timings[stage] = System.currentTimeMillis() - start
                        addLog("[${stage.name.lowercase()}] $detail")
                    },
                )
                tx.connect()
                conn = RexConnection(
                    opener = tx::openWebSocket,
                    scope = tempScope,
                    onLog = { addLog(it) },
                    onReady = {},
                )
                conn.connect()
                runCatching {
                    conn.request(
                        "session.bootstrap",
                        buildJsonObject { put("event_scope", "session") },
                    )
                }
                timings[SshStage.READY] = System.currentTimeMillis() - start
                val rtt = runCatching { conn.measureRtt() }.getOrNull()
                testResult = ConnectionTestResult(
                    success = true,
                    message = "Connected",
                    revision = conn.negotiatedRevision,
                    stage = SshStage.READY,
                    timings = timings,
                    rttMs = rtt,
                )
            } catch (error: SshTransportException) {
                timings[error.stage] = System.currentTimeMillis() - start
                testResult = ConnectionTestResult(
                    success = false,
                    message = error.message,
                    stage = error.stage,
                    timings = timings,
                )
            } catch (error: Throwable) {
                testResult = ConnectionTestResult(
                    success = false,
                    message = error.message ?: error.toString(),
                    stage = lastStage,
                    timings = timings,
                )
            } finally {
                runCatching { conn?.close() }
                runCatching { tx?.close() }
                tempScope.cancel()
                testing = false
                publish()
            }
        }
    }

    private suspend fun requestHostKey(
        host: Host,
        type: String,
        fingerprint: String,
    ): Boolean = withContext(Dispatchers.Main.immediate) {
        val known = host.knownHostKey?.takeIf { it.isNotEmpty() }
            ?: hostStore.knownHostKey(host.endpoint)
        if (!known.isNullOrEmpty()) {
            if (known == fingerprint) return@withContext true
            addLog("Host key mismatch for ${host.endpoint}: $fingerprint", true)
            return@withContext false
        }
        val deferred = CompletableDeferred<Boolean>()
        hostKeyDeferred = deferred
        hostKeyRequest = HostKeyRequest(host, type, fingerprint)
        publish()
        val accepted = withTimeoutOrNull(90000) { deferred.await() } ?: false
        hostKeyRequest = null
        hostKeyDeferred = null
        if (accepted) {
            hostStore.saveKnownHostKey(host.endpoint, fingerprint)
            val index = hosts.indexOfFirst { it.id == host.id }
            if (index >= 0) {
                hosts[index] = hosts[index].copy(knownHostKey = fingerprint)
                hostStore.saveHosts(hosts)
                if (selectedHost?.id == host.id) selectedHost = hosts[index]
            }
            addLog("Pinned host key for ${host.endpoint}")
        }
        publish()
        accepted
    }

    fun sessionStatus(sessionId: String): AppSessionStatus {
        val view = views[sessionId]
        val ids = LinkedHashSet<String>()
        view?.allBlocks?.forEach { ids.add(it.blockId) }
        blocks.values.filter { it.sessionId == sessionId }.forEach { ids.add(it.blockId) }
        var best = AppSessionStatus.Idle
        for (id in ids) {
            val status = blockStatus(blocks[id])
            if (statusRank(status) > statusRank(best)) best = status
        }
        return best
    }

    fun blockStatus(runtime: BlockRuntime?): AppSessionStatus {
        val record = runtime?.primaryRecord
        return when {
            record == null && runtime?.exitCode == null -> AppSessionStatus.Idle
            record?.isError == true -> AppSessionStatus.Failed
            record?.isBlocked == true -> AppSessionStatus.Waiting
            record?.isWorking == true -> AppSessionStatus.Working
            record?.isDone == true -> AppSessionStatus.Finished
            runtime?.exitCode == 0 -> AppSessionStatus.Finished
            runtime?.exitCode != null -> AppSessionStatus.Failed
            else -> AppSessionStatus.Idle
        }
    }

    private fun statusRank(status: AppSessionStatus): Int = when (status) {
        AppSessionStatus.Failed -> 4
        AppSessionStatus.Waiting -> 3
        AppSessionStatus.Working -> 2
        AppSessionStatus.Finished -> 1
        AppSessionStatus.Idle -> 0
    }

    private fun schedulePublish() {
        if (publishJob?.isActive == true) return
        publishJob = viewModelScope.launch {
            delay(80)
            publish()
        }
    }

    private fun publish() {
        stateRevision++
        _ui.value = UiState(
            initialized = true,
            hosts = hosts.toList(),
            selectedHost = selectedHost,
            connectionStatus = connectionStatus,
            lastError = lastError,
            sessions = sessions.values.map { SessionSummary(it.sessionId, it.label) },
            views = LinkedHashMap(views),
            blocks = LinkedHashMap(blocks),
            activeSessionId = activeSessionId,
            logs = logs.toList(),
            rttMs = rttMs,
            stageTimings = LinkedHashMap(stageTimings),
            ownBlockMode = ownBlockMode,
            hostKeyRequest = hostKeyRequest,
            testResult = testResult,
            testing = testing,
            connecting = connecting,
            connectionGeneration = connectionGeneration,
            language = language,
            orientation = orientation,
            quickKeyOrder = quickKeyOrder,
            revision = stateRevision,
        )
    }

    private fun recordStage(stage: SshStage, detail: String) {
        val elapsed = System.currentTimeMillis() - stageStart
        stageTimings[stage] = elapsed
        addLog("[${stage.name.lowercase()} +${elapsed}ms] $detail")
    }

    private fun disconnectInternal(clear: Boolean) {
        reconnectWatchdog?.cancel()
        reconnectWatchdog = null
        eventJob?.cancel()
        stateJob?.cancel()
        rttJob?.cancel()
        eventJob = null
        stateJob = null
        rttJob = null
        runCatching { connection?.close() }
        connection = null
        runCatching { transport?.close() }
        transport = null
        for (forward in forwards.values) runCatching { forward.close() }
        forwards.clear()
        readyDeferred = null
        if (clear) {
            sessions.clear()
            views.clear()
            blocks.clear()
            attachedSessions.clear()
            runtimeLoaded.clear()
            dataTickets.clear()
            for (job in viewRefreshJobs.values) job.cancel()
            viewRefreshJobs.clear()
            activeSessionId = null
            connectionStatus = AppConnectionStatus.Disconnected
            rttMs = null
        }
    }

    private fun remoteHost(address: String): String {
        if (address.isEmpty() || address == "0.0.0.0" || address == "::") {
            return "127.0.0.1"
        }
        if (address.startsWith("::ffff:")) return address.removePrefix("::ffff:")
        return address
    }

    companion object {
        private const val TAG = "RexVM"
    }

    override fun onCleared() {
        disconnectInternal(clear = true)
        super.onCleared()
    }
}
