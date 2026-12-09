package com.hrex.rexnative.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrex.rexnative.R
import com.hrex.rexnative.model.AppConnectionStatus
import com.hrex.rexnative.model.AppSessionStatus
import com.hrex.rexnative.model.SessionSummary
import com.hrex.rexnative.model.SshStage
import com.hrex.rexnative.state.AppViewModel
import com.hrex.rexnative.state.UiState

@Composable
fun SessionsScreen(
    ui: UiState,
    viewModel: AppViewModel,
    onOpenSession: (String) -> Unit,
    onBack: () -> Unit,
    onLogs: () -> Unit,
    onSettings: () -> Unit,
    embedded: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var newSessionOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SessionSummary?>(null) }
    var destroyTarget by remember { mutableStateOf<SessionSummary?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(RexColors.background),
    ) {
        SessionsHeader(
            ui = ui,
            onBack = onBack,
            onLogs = onLogs,
            onSettings = onSettings,
            onDisconnect = viewModel::disconnect,
            onReconnect = viewModel::reconnectLast,
        )
        when (ui.connectionStatus) {
            AppConnectionStatus.Reconnecting,
            AppConnectionStatus.Error,
            AppConnectionStatus.Disconnected,
            -> {
                ConnectionBanner(
                    status = ui.connectionStatus,
                    label = stringResource(connectionLabel(ui.connectionStatus)),
                    message = ui.lastError
                        ?: stringResource(R.string.reconnect_prompt),
                    onReconnect = viewModel::reconnectLast,
                    reconnectLabel = stringResource(R.string.reconnect_now),
                    actionLabel = if (ui.selectedHost?.useTailscale == true) {
                        stringResource(R.string.open_tailscale)
                    } else {
                        null
                    },
                    onAction = if (ui.selectedHost?.useTailscale == true) {
                        viewModel::openTailscale
                    } else {
                        null
                    },
                )
            }
            AppConnectionStatus.Connecting -> {
                ConnectionProgressCard(ui, onCancel = viewModel::disconnect)
            }
            else -> Unit
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionLabel(stringResource(R.string.sessions), Modifier.weight(1f))
            if (ui.sessions.isNotEmpty()) {
                IconButton(onClick = { newSessionOpen = true }) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = stringResource(R.string.new_session),
                        tint = RexColors.accent,
                    )
                }
            }
        }
        if (ui.sessions.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = Icons.Default.Terminal,
                    title = stringResource(R.string.no_sessions),
                    message = stringResource(R.string.no_sessions_hint),
                    action = {
                        Button(onClick = { newSessionOpen = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.new_session))
                        }
                    },
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(156.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(
                    start = 12.dp,
                    end = 12.dp,
                    top = 6.dp,
                    bottom = 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ui.sessions, key = { it.sessionId }) { session ->
                    val status = viewModel.sessionStatus(session.sessionId)
                    val blockCount = ui.views[session.sessionId]?.allBlocks?.size ?: 0
                    SessionCard(
                        session = session,
                        status = status,
                        blockCount = blockCount,
                        onOpen = { onOpenSession(session.sessionId) },
                        onRename = { renameTarget = session },
                        onDestroy = { destroyTarget = session },
                    )
                }
            }
        }
    }

    if (newSessionOpen) {
        RexLabelDialog(
            title = stringResource(R.string.new_session),
            initial = "",
            confirmLabel = stringResource(R.string.create),
            onDismiss = { newSessionOpen = false },
            onConfirm = { label ->
                newSessionOpen = false
                viewModel.createSession(label)
            },
        )
    }
    renameTarget?.let { target ->
        RexLabelDialog(
            title = stringResource(R.string.rename_session),
            initial = target.label,
            confirmLabel = stringResource(R.string.save),
            onDismiss = { renameTarget = null },
            onConfirm = { label ->
                renameTarget = null
                viewModel.renameSession(target.sessionId, label)
            },
        )
    }
    destroyTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { destroyTarget = null },
            title = { Text(stringResource(R.string.destroy_session)) },
            text = { Text(stringResource(R.string.destroy_session_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        destroyTarget = null
                        viewModel.destroySession(target.sessionId)
                    },
                ) {
                    Text(stringResource(R.string.delete), color = RexColors.red)
                }
            },
            dismissButton = {
                TextButton(onClick = { destroyTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            containerColor = RexColors.surface,
        )
    }
}

@Composable
private fun SessionsHeader(
    ui: UiState,
    onBack: () -> Unit,
    onLogs: () -> Unit,
    onSettings: () -> Unit,
    onDisconnect: () -> Unit,
    onReconnect: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val host = ui.selectedHost
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.back),
                tint = RexColors.textMuted,
            )
        }
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(RexColors.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Terminal, contentDescription = null, tint = RexColors.accent)
        }
        Column(Modifier.weight(1f)) {
            Text(
                host?.displayName ?: stringResource(R.string.sessions),
                color = RexColors.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(connectionColor(ui.connectionStatus), CircleShape),
                )
                Spacer(Modifier.width(5.dp))
                MonoText(
                    if (ui.connectionStatus == AppConnectionStatus.Connected) {
                        "${host?.username ?: ""}@${host?.endpoint ?: ""}"
                    } else {
                        stringResource(connectionLabel(ui.connectionStatus))
                    },
                    color = RexColors.textMuted,
                    fontSize = 10.5f,
                )
                ui.rttMs?.let {
                    Spacer(Modifier.width(8.dp))
                    MonoText(stringResource(R.string.latency, it), color = RexColors.textFaint, fontSize = 10f)
                }
            }
        }
        IconButton(onClick = onLogs) {
            Icon(Icons.Default.ReceiptLong, contentDescription = stringResource(R.string.logs))
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.session_menu))
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                containerColor = RexColors.surfaceHigh,
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.reconnect_now)) },
                    onClick = {
                        menuOpen = false
                        onReconnect()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.disconnect), color = RexColors.red) },
                    onClick = {
                        menuOpen = false
                        onDisconnect()
                    },
                )
            }
        }
    }
}

@Composable
private fun ConnectionProgressCard(ui: UiState, onCancel: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(RexColors.accent.copy(alpha = 0.07f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 2.dp,
                color = RexColors.accent,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.connecting),
                color = RexColors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.cancel), fontSize = 11.sp)
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (stage in SshStage.values()) {
                val elapsed = ui.stageTimings[stage]
                if (elapsed != null) {
                    StageChip(stage, elapsed, StageState.Done)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionCard(
    session: SessionSummary,
    status: AppSessionStatus,
    blockCount: Int,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDestroy: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().height(170.dp),
        colors = CardDefaults.cardColors(containerColor = RexColors.surface),
        border = BorderStroke(1.dp, RexColors.border),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(sessionTint(session.sessionId).copy(alpha = 0.14f))
                        .border(
                            1.dp,
                            sessionTint(session.sessionId).copy(alpha = 0.28f),
                            RoundedCornerShape(11.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Terminal,
                        contentDescription = null,
                        tint = sessionTint(session.sessionId),
                        modifier = Modifier.size(20.dp),
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(12.dp)
                            .background(RexColors.surface, CircleShape)
                            .padding(2.5.dp)
                            .background(statusColor(status), CircleShape),
                    )
                }
                Spacer(Modifier.weight(1f))
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.session_menu),
                            tint = RexColors.textMuted,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = RexColors.surfaceHigh,
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename_session)) },
                            onClick = {
                                menuOpen = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.destroy_session), color = RexColors.red) },
                            onClick = {
                                menuOpen = false
                                onDestroy()
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.size(10.dp))
            Text(
                session.label.ifBlank { session.sessionId },
                color = RexColors.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.size(4.dp))
            MonoText(shortId(session.sessionId), fontSize = 10f)
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (blockCount > 0) {
                    MonoText(
                        stringResource(R.string.panes_count, blockCount),
                        color = RexColors.textFaint,
                        fontSize = 9.5f,
                    )
                }
                Spacer(Modifier.weight(1f))
                StatusPill(status, stringResource(statusLabel(status)))
            }
        }
    }
}

private fun sessionTint(sessionId: String): Color {
    val palette = listOf(
        RexColors.accent,
        RexColors.purple,
        RexColors.cyan,
        RexColors.green,
        RexColors.amber,
    )
    val index = ((sessionId.hashCode() % palette.size) + palette.size) % palette.size
    return palette[index]
}
