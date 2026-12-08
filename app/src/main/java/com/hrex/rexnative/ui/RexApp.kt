package com.hrex.rexnative.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hrex.rexnative.OrientationHelper
import com.hrex.rexnative.R
import com.hrex.rexnative.findActivity
import com.hrex.rexnative.model.AppConnectionStatus
import com.hrex.rexnative.model.Host
import com.hrex.rexnative.state.AppViewModel
import com.hrex.rexnative.state.HostKeyRequest
import com.hrex.rexnative.state.UiState

@Composable
fun RexApp(viewModel: AppViewModel) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var addingHost by remember { mutableStateOf(false) }
    var editingHost by remember { mutableStateOf<Host?>(null) }
    var activeSession by remember { mutableStateOf<String?>(null) }
    var showLogs by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var lastGeneration by remember { mutableStateOf(ui.connectionGeneration) }

    LaunchedEffect(ui.connectionGeneration) {
        if (lastGeneration != ui.connectionGeneration) {
            lastGeneration = ui.connectionGeneration
            activeSession = null
        }
    }

    val showWorkspace = ui.selectedHost != null &&
        ui.connectionStatus != AppConnectionStatus.Idle &&
        ui.connectionStatus != AppConnectionStatus.Disconnected

    BackHandler(
        enabled = showLogs || addingHost || editingHost != null ||
            showSettings || activeSession != null || showWorkspace,
    ) {
        when {
            showLogs -> showLogs = false
            addingHost || editingHost != null -> {
                addingHost = false
                editingHost = null
            }
            showSettings -> showSettings = false
            activeSession != null -> {
                activeSession = null
                viewModel.closeSessionView()
            }
            showWorkspace -> viewModel.disconnect()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RexColors.background)
            .statusBarsPadding(),
    ) {
        when {
            showLogs -> LogsScreen(
                logs = ui.logs,
                onClear = viewModel::clearLogs,
                onClose = { showLogs = false },
            )
            addingHost || editingHost != null -> HostEditScreen(
                host = editingHost,
                ui = ui,
                storedPassword = viewModel::passwordFor,
                onClose = {
                    addingHost = false
                    editingHost = null
                },
                onSave = { host, password -> viewModel.saveHost(host, password) },
                onConnect = { host, password -> viewModel.connect(host, password) },
                onTest = { host, password -> viewModel.testConnection(host, password) },
            )
            showWorkspace -> Workspace(
                ui = ui,
                viewModel = viewModel,
                activeSession = activeSession,
                onOpenSession = {
                    activeSession = it
                    viewModel.openSession(it)
                },
                onBack = {
                    activeSession = null
                    viewModel.closeSessionView()
                },
                onLeaveHost = {
                    activeSession = null
                    viewModel.disconnect()
                },
                onLogs = { showLogs = true },
                onSettings = { showSettings = true },
            )
            else -> HostsScreen(
                ui = ui,
                storedPassword = viewModel::passwordFor,
                onAdd = {
                    editingHost = null
                    addingHost = true
                },
                onEdit = {
                    editingHost = it
                    addingHost = false
                },
                onConnect = { host, password -> viewModel.connect(host, password) },
                onDelete = viewModel::deleteHost,
                onLogs = { showLogs = true },
                onSettings = { showSettings = true },
            )
        }

        if (showSettings) {
            SettingsDialog(
                ui = ui,
                onModeChange = viewModel::setOwnBlockMode,
                onLanguageChange = { language ->
                    viewModel.setLanguage(language)
                    activity?.recreate()
                },
                onOrientationChange = { value ->
                    viewModel.setOrientation(value)
                    activity?.requestedOrientation =
                        OrientationHelper.requestedOrientation(value)
                },
                onClose = { showSettings = false },
            )
        }

        ui.hostKeyRequest?.let { request ->
            HostKeyDialog(
                request = request,
                onAccept = { viewModel.respondHostKey(true) },
                onReject = { viewModel.respondHostKey(false) },
            )
        }
    }
}

@Composable
private fun Workspace(
    ui: UiState,
    viewModel: AppViewModel,
    activeSession: String?,
    onOpenSession: (String) -> Unit,
    onBack: () -> Unit,
    onLeaveHost: () -> Unit,
    onLogs: () -> Unit,
    onSettings: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(360.dp).fillMaxHeight()) {
                    SessionsScreen(
                        ui = ui,
                        viewModel = viewModel,
                        onOpenSession = onOpenSession,
                        onBack = onLeaveHost,
                        onLogs = onLogs,
                        onSettings = onSettings,
                        embedded = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(RexColors.border))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (activeSession != null) {
                        SessionScreen(
                            ui = ui,
                            viewModel = viewModel,
                            sessionId = activeSession,
                            onBack = onBack,
                            onLogs = onLogs,
                            onSettings = onSettings,
                            embedded = true,
                        )
                    } else {
                        EmptyDetail()
                    }
                }
            }
        } else {
            if (activeSession != null) {
                SessionScreen(
                    ui = ui,
                    viewModel = viewModel,
                    sessionId = activeSession,
                    onBack = onBack,
                    onLogs = onLogs,
                    onSettings = onSettings,
                )
            } else {
                SessionsScreen(
                    ui = ui,
                    viewModel = viewModel,
                    onOpenSession = onOpenSession,
                    onBack = onLeaveHost,
                    onLogs = onLogs,
                    onSettings = onSettings,
                )
            }
        }
    }
}

@Composable
private fun EmptyDetail() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(
            icon = Icons.Default.Terminal,
            title = stringResource(R.string.no_active_session),
            message = stringResource(R.string.no_active_session_hint),
        )
    }
}

@Composable
private fun HostKeyDialog(
    request: HostKeyRequest,
    onAccept: () -> Unit,
    onReject: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onReject,
        title = { Text(stringResource(R.string.host_key_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.host_key_prompt),
                    color = RexColors.textMuted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                SectionLabel(stringResource(R.string.host_key_fingerprint))
                SelectionContainer {
                    Text(
                        request.fingerprint,
                        color = RexColors.text,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
                Text(
                    "${request.host.displayName}  ${request.type}",
                    color = RexColors.textFaint,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept) {
                Text(stringResource(R.string.trust_and_connect))
            }
        },
        dismissButton = {
            TextButton(onClick = onReject) {
                Text(stringResource(R.string.cancel))
            }
        },
        containerColor = RexColors.surface,
    )
}
