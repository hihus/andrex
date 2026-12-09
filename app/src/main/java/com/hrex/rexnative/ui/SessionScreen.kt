package com.hrex.rexnative.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hrex.rexnative.OrientationHelper
import com.hrex.rexnative.R
import com.hrex.rexnative.findActivity
import com.hrex.rexnative.model.AppConnectionStatus
import com.hrex.rexnative.model.AppSessionStatus
import com.hrex.rexnative.model.BlockRuntime
import com.hrex.rexnative.model.QuickKey
import com.hrex.rexnative.model.RexBlock
import com.hrex.rexnative.model.RexWindow
import com.hrex.rexnative.state.AppViewModel
import com.hrex.rexnative.state.UiState
import com.hrex.rexnative.term.TerminalModes
import com.hrex.rexnative.term.TerminalSession
import com.hrex.rexnative.term.TerminalSessionStatus
import com.hrex.rexnative.term.TerminalUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt
import org.connectbot.terminal.Terminal as TerminalView

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SessionScreen(
    ui: UiState,
    viewModel: AppViewModel,
    sessionId: String,
    onBack: () -> Unit,
    onLogs: () -> Unit,
    onSettings: () -> Unit,
    embedded: Boolean = false,
) {
    val view = ui.views[sessionId]
    if (view == null) {
        LaunchedEffect(sessionId, ui.connectionGeneration) {
            if (ui.connectionStatus == AppConnectionStatus.Connected) {
                viewModel.openSession(sessionId)
            }
        }
        MissingSession(ui, onBack)
        return
    }

    // Pin the initial window/pane. Without this the selection followed the
    // server-side focused block, so an own_block or view refresh could make the
    // UI jump to another pane and open an extra terminal stream.
    var windowId by remember(sessionId) {
        mutableStateOf(view.activeWindow?.windowId ?: view.windows.firstOrNull()?.windowId)
    }
    var blockId by remember(sessionId) {
        mutableStateOf(
            view.activeWindow?.focusedBlockId
                ?: view.activeWindow?.blocks?.firstOrNull()?.blockId,
        )
    }
    var hierarchyOpen by remember { mutableStateOf(false) }
    var renameSessionOpen by remember { mutableStateOf(false) }
    var renameWindowOpen by remember { mutableStateOf(false) }
    var closePaneTarget by remember { mutableStateOf<RexBlock?>(null) }
    var closeWindowTarget by remember { mutableStateOf<RexWindow?>(null) }
    var destroyOpen by remember { mutableStateOf(false) }
    var portsOpen by remember { mutableStateOf(false) }

    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current

    val windows = view.windows
    val window = windows.firstOrNull { it.windowId == windowId }
        ?: view.activeWindow
        ?: windows.firstOrNull()
    val blocks = window?.blocks ?: emptyList()
    val block = blocks.firstOrNull { it.blockId == blockId }
        ?: window?.focusedBlockId?.let { id -> blocks.firstOrNull { it.blockId == id } }
        ?: blocks.firstOrNull()

    if (window == null || block == null) {
        EmptyState(
            icon = Icons.Default.Terminal,
            title = stringResource(R.string.no_sessions),
            message = stringResource(R.string.no_sessions_hint),
        )
        return
    }

    val runtime = ui.blocks[block.blockId]
    // One terminal per block for the lifetime of this screen. Switching panes
    // must not tear down the SSH channel: opening the next channel while the
    // previous one is closing made the OpenSSH/frp endpoint drop the whole
    // transport.
    val generation = ui.connectionGeneration
    val terminals = remember(sessionId, generation) {
        mutableMapOf<String, TerminalSession>()
    }
    DisposableEffect(sessionId, generation) {
        onDispose {
            for (terminal in terminals.values) runCatching { terminal.close() }
            terminals.clear()
        }
    }
    val session = remember(block.blockId, sessionId, generation) {
        terminals[block.blockId] ?: viewModel
            .createTerminalSession(sessionId, block.blockId)
            ?.also { terminals[block.blockId] = it }
    }
    LaunchedEffect(session) {
        session?.start()
    }
    val fallbackState = remember {
        MutableStateFlow(TerminalUiState(status = TerminalSessionStatus.Error))
    }
    val terminalState by (session?.state ?: fallbackState).collectAsStateWithLifecycle()
    val modeFlow = remember(session) { session?.modes ?: MutableStateFlow(TerminalModes()) }
    val terminalModes by modeFlow.collectAsStateWithLifecycle()
    var prompt by rememberSaveable(block.blockId) { mutableStateOf("") }

    // Returning from another client (or from the background) leaves the local
    // emulator holding bytes formatted for the other client's width, so
    // rebuild the screen from Rex's authoritative snapshot.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        session?.refreshScreen()
    }

    fun sendPrompt() {
        if (prompt.isBlank()) return
        session?.sendPrompt(prompt)
        prompt = ""
    }

    val terminalTypeface = remember(context) {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: android.graphics.Typeface.MONOSPACE
    }
    val quickKeys = remember(ui.quickKeyOrder) {
        QuickKey.ordered(ui.quickKeyOrder)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .background(RexColors.background),
    ) {
        TerminalTitleBar(
            title = "${
                view.label.ifBlank { sessionId }
            } › ${block.label.ifBlank { shortId(block.blockId) }}",
            subtitle = runtime?.pwd?.takeIf { it.isNotBlank() }
                ?: stringResource(statusLabel(viewModel.blockStatus(runtime))),
            status = viewModel.blockStatus(runtime),
            onBack = onBack,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .tuiSwipe(
                    enabled = session != null && terminalModes.alternateScreen,
                    onScroll = { up -> session?.sendScroll(up) },
                ),
        ) {
            if (session == null) {
                EmptyState(
                    icon = Icons.Default.Terminal,
                    title = stringResource(R.string.connection_lost),
                    message = stringResource(R.string.reconnect_prompt),
                    action = {
                        OutlinedButton(onClick = viewModel::reconnectLast) {
                            Text(stringResource(R.string.retry))
                        }
                    },
                )
            } else {
                TerminalView(
                    terminalEmulator = session.emulator,
                    modifier = Modifier.fillMaxSize(),
                    typeface = terminalTypeface,
                    backgroundColor = RexColors.terminalBackground,
                    foregroundColor = RexColors.terminalForeground,
                    initialFontSize = 12.5.sp,
                    minFontSize = 7.sp,
                    maxFontSize = 28.sp,
                    keyboardEnabled = true,
                    showSoftKeyboard = false,
                    onHyperlinkClick = { url ->
                        runCatching { uriHandler.openUri(url) }
                    },
                )
                when (terminalState.status) {
                    TerminalSessionStatus.Restoring -> {
                        OverlayNotice(stringResource(R.string.terminal_loading), RexColors.accent)
                    }
                    TerminalSessionStatus.Reconnecting -> {
                        OverlayNotice(
                            stringResource(R.string.reconnecting),
                            RexColors.amber,
                            top = true,
                        )
                    }
                    TerminalSessionStatus.Error -> {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(20.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = RexColors.surfaceHigh,
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    stringResource(R.string.terminal_error),
                                    color = RexColors.red,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    terminalState.error ?: "",
                                    color = RexColors.textMuted,
                                    fontSize = 11.sp,
                                )
                                OutlinedButton(onClick = { session.retry() }) {
                                    Text(stringResource(R.string.retry))
                                }
                            }
                        }
                    }
                    else -> Unit
                }
                if (terminalState.fallbackUsed) {
                    OverlayNotice(
                        stringResource(R.string.terminal_fallback),
                        RexColors.textMuted,
                        top = true,
                        alignEnd = true,
                    )
                }
                terminalState.exitCode?.let {
                    OverlayNotice(
                        stringResource(R.string.exit_code) + " $it",
                        if (it == 0) RexColors.green else RexColors.red,
                        top = true,
                    )
                }
            }

            if (session != null && terminalModes.alternateScreen) {
                TerminalScrollRail(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(top = 64.dp, bottom = 64.dp, end = 2.dp),
                    onScroll = { up -> session.sendScroll(up) },
                )
            }
        }

        HorizontalDivider(color = RexColors.border)
        QuickKeys(
            keys = quickKeys,
            onSend = { bytes -> session?.sendBytes(bytes) },
            onOpenHierarchy = { hierarchyOpen = true },
        )
        PromptBar(
            value = prompt,
            onValueChange = { prompt = it },
            onSend = ::sendPrompt,
            onRefresh = { session?.refreshScreen() },
        )
    }

    if (hierarchyOpen) {
        ModalBottomSheet(
            onDismissRequest = { hierarchyOpen = false },
            containerColor = RexColors.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            view.label.ifBlank { sessionId },
                            color = RexColors.text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        MonoText(shortId(sessionId), fontSize = 10f)
                    }
                    val sessionStatus = viewModel.sessionStatus(sessionId)
                    StatusPill(
                        sessionStatus,
                        stringResource(statusLabel(sessionStatus)),
                    )
                    ui.rttMs?.let {
                        Spacer(Modifier.width(8.dp))
                        MonoText(stringResource(R.string.latency, it), fontSize = 9.5f)
                    }
                }

                SectionLabel(stringResource(R.string.windows))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    windows.forEach { w ->
                        FilterChip(
                            selected = w.windowId == window.windowId,
                            onClick = {
                                windowId = w.windowId
                                blockId = null
                            },
                            label = {
                                Text(
                                    w.label.ifBlank { shortId(w.windowId) },
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                    AssistChip(
                        onClick = { viewModel.newWindow(sessionId) },
                        label = { Text(stringResource(R.string.new_window), fontSize = 11.sp) },
                    )
                }

                SectionLabel(stringResource(R.string.panes))
                blocks.forEach { b ->
                    val bStatus = viewModel.blockStatus(ui.blocks[b.blockId])
                    val selected = b.blockId == block.blockId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) RexColors.accent.copy(alpha = 0.10f)
                                else Color.Transparent,
                            )
                            .clickable { blockId = b.blockId }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .background(statusColor(bStatus), CircleShape),
                        )
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                b.label.ifBlank { shortId(b.blockId) },
                                color = RexColors.text,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                stringResource(statusLabel(bStatus)),
                                color = RexColors.textFaint,
                                fontSize = 9.5.sp,
                            )
                        }
                        if (selected) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                tint = RexColors.accent,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }

                SectionLabel(stringResource(R.string.program))
                BlockStatusHeader(
                    runtime = runtime,
                    block = block,
                    status = viewModel.blockStatus(runtime),
                    rttMs = null,
                    onPorts = {
                        portsOpen = true
                        hierarchyOpen = false
                    },
                )

                HorizontalDivider(color = RexColors.border)

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(
                        onClick = {
                            hierarchyOpen = false
                            viewModel.newSplit(sessionId, block.blockId, "horizontal")
                        },
                        label = { Text("↔ " + stringResource(R.string.new_split), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = {
                            hierarchyOpen = false
                            viewModel.newSplit(sessionId, block.blockId, "vertical")
                        },
                        label = { Text("↕ " + stringResource(R.string.new_split), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = { session?.refreshScreen() },
                        label = { Text(stringResource(R.string.refresh_screen), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = {
                            val next = OrientationHelper.next(ui.orientation)
                            viewModel.setOrientation(next)
                            context.findActivity()?.requestedOrientation =
                                OrientationHelper.requestedOrientation(next)
                        },
                        label = { Text(stringResource(R.string.rotate_screen), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = {
                            hierarchyOpen = false
                            renameSessionOpen = true
                        },
                        label = { Text(stringResource(R.string.rename_session), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = {
                            hierarchyOpen = false
                            renameWindowOpen = true
                        },
                        label = { Text(stringResource(R.string.rename_window), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = { onLogs() },
                        label = { Text(stringResource(R.string.logs), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = { onSettings() },
                        label = { Text(stringResource(R.string.settings), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = {
                            hierarchyOpen = false
                            closePaneTarget = block
                        },
                        label = { Text(stringResource(R.string.close_pane), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = {
                            hierarchyOpen = false
                            closeWindowTarget = window
                        },
                        label = { Text(stringResource(R.string.close_window), fontSize = 11.sp) },
                    )
                    AssistChip(
                        onClick = {
                            hierarchyOpen = false
                            destroyOpen = true
                        },
                        label = {
                            Text(
                                stringResource(R.string.destroy_session),
                                color = RexColors.red,
                                fontSize = 11.sp,
                            )
                        },
                    )
                }
            }
        }
    }

    if (renameSessionOpen) {
        RexLabelDialog(
            title = stringResource(R.string.rename_session),
            initial = view.label,
            confirmLabel = stringResource(R.string.save),
            onDismiss = { renameSessionOpen = false },
            onConfirm = { label ->
                renameSessionOpen = false
                viewModel.renameSession(sessionId, label)
            },
        )
    }
    if (renameWindowOpen) {
        RexLabelDialog(
            title = stringResource(R.string.rename_window),
            initial = window.label,
            confirmLabel = stringResource(R.string.save),
            onDismiss = { renameWindowOpen = false },
            onConfirm = { label ->
                renameWindowOpen = false
                viewModel.renameWindow(sessionId, window.windowId, label)
            },
        )
    }
    closePaneTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { closePaneTarget = null },
            title = { Text(stringResource(R.string.close_pane)) },
            text = { Text(stringResource(R.string.close_pane_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        closePaneTarget = null
                        viewModel.closeBlock(sessionId, target.blockId)
                    },
                ) { Text(stringResource(R.string.delete), color = RexColors.red) }
            },
            dismissButton = {
                TextButton(onClick = { closePaneTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            containerColor = RexColors.surface,
        )
    }
    closeWindowTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { closeWindowTarget = null },
            title = { Text(stringResource(R.string.close_window)) },
            text = { Text(stringResource(R.string.close_window_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        closeWindowTarget = null
                        viewModel.closeWindow(sessionId, target.windowId)
                    },
                ) { Text(stringResource(R.string.delete), color = RexColors.red) }
            },
            dismissButton = {
                TextButton(onClick = { closeWindowTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            containerColor = RexColors.surface,
        )
    }
    if (destroyOpen) {
        AlertDialog(
            onDismissRequest = { destroyOpen = false },
            title = { Text(stringResource(R.string.destroy_session)) },
            text = { Text(stringResource(R.string.destroy_session_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        destroyOpen = false
                        viewModel.destroySession(sessionId)
                        onBack()
                    },
                ) { Text(stringResource(R.string.delete), color = RexColors.red) }
            },
            dismissButton = {
                TextButton(onClick = { destroyOpen = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
            containerColor = RexColors.surface,
        )
    }
    if (portsOpen) {
        ModalBottomSheet(
            onDismissRequest = { portsOpen = false },
            containerColor = RexColors.surface,
        ) {
            PortsSheet(
                viewModel = viewModel,
                sessionId = sessionId,
                blockId = block.blockId,
                initialPorts = runtime?.ports ?: emptyList(),
                onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
            )
        }
    }
}

@Composable
private fun MissingSession(ui: UiState, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(RexColors.background), contentAlignment = Alignment.Center) {
        if (ui.connectionStatus == AppConnectionStatus.Connecting ||
            ui.connectionStatus == AppConnectionStatus.Reconnecting
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(color = RexColors.accent)
                Text(stringResource(R.string.connecting), color = RexColors.textMuted, fontSize = 12.sp)
            }
        } else {
            EmptyState(
                icon = Icons.Default.Terminal,
                title = stringResource(R.string.session_not_found),
                message = stringResource(R.string.reconnect_prompt),
                action = {
                    OutlinedButton(onClick = onBack) {
                        Text(stringResource(R.string.back))
                    }
                },
            )
        }
    }
}

@Composable
private fun BlockStatusHeader(
    runtime: BlockRuntime?,
    block: RexBlock,
    status: AppSessionStatus,
    rttMs: Int?,
    onPorts: () -> Unit,
) {
    val record = runtime?.primaryRecord
    val ports = runtime?.ports ?: emptyList()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(status, stringResource(statusLabel(status)))
            Spacer(Modifier.width(8.dp))
            Text(
                record?.displayName ?: block.label.ifBlank { shortId(block.blockId) },
                color = RexColors.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            rttMs?.let {
                MonoText(stringResource(R.string.latency, it), fontSize = 9.5f)
                Spacer(Modifier.width(6.dp))
            }
            if (ports.isNotEmpty()) {
                TextButton(onClick = onPorts, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(
                        stringResource(R.string.ports) + " ${ports.size}",
                        color = RexColors.green,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            runtime?.exitCode?.let {
                MonoText(
                    stringResource(R.string.exit_code) + " $it",
                    color = if (it == 0) RexColors.green else RexColors.red,
                    fontSize = 9.5f,
                )
            }
        }
        val detail = buildString {
            runtime?.title?.takeIf { it.isNotBlank() }?.let { append(it) }
            record?.msg?.takeIf { it.isNotBlank() }?.let {
                if (isNotEmpty()) append("  ·  ")
                append(it)
            }
            runtime?.pwd?.takeIf { it.isNotBlank() }?.let {
                if (isNotEmpty()) append("  ·  ")
                append(it)
            }
        }
        if (detail.isNotBlank()) {
            MonoText(detail, color = RexColors.textMuted, fontSize = 10f)
        }
    }
}

@Composable
private fun TerminalTitleBar(
    title: String,
    subtitle: String,
    status: AppSessionStatus,
    onBack: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(RexColors.surface)
                .padding(start = 2.dp, end = 12.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = RexColors.textMuted,
                    modifier = Modifier.size(19.dp),
                )
            }
            Box(
                Modifier
                    .size(7.dp)
                    .background(statusColor(status), CircleShape),
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = RexColors.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MonoText(subtitle, color = RexColors.textFaint, fontSize = 10f)
            }
        }
        HorizontalDivider(color = RexColors.border)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickKeys(
    keys: List<QuickKey>,
    onSend: (ByteArray) -> Unit,
    onOpenHierarchy: () -> Unit,
) {
    if (keys.isEmpty()) return
    val labels = keys.map { stringResource(it.labelRes) }
    val textMeasurer = rememberTextMeasurer()
    val keyTextStyle = LocalTextStyle.current.copy(fontSize = 10.sp)
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
    ) {
        val rows = remember(keys, labels, maxWidth, keyTextStyle, density) {
            chunkQuickKeys(
                keys,
                labels,
                (maxWidth - 58.dp).coerceAtLeast(120.dp),
            ) { label ->
                val width = textMeasurer.measure(
                    text = AnnotatedString(label),
                    style = keyTextStyle,
                    maxLines = 1,
                    softWrap = false,
                ).size.width
                with(density) { width.toDp() }
            }.chunked(2)
        }
        val pagerState = rememberPagerState(pageCount = { rows.size })
        Row(verticalAlignment = Alignment.CenterVertically) {
            VerticalPager(
                state = pagerState,
                modifier = Modifier.weight(1f).height(80.dp),
                pageSpacing = 6.dp,
            ) { page ->
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    rows.getOrElse(page) { emptyList() }.forEach { rowKeys ->
                        QuickKeyRow(rowKeys, onSend)
                    }
                }
            }
            if (rows.size > 1) {
                Column(
                    modifier = Modifier.padding(horizontal = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    repeat(rows.size) { index ->
                        val selected = index == pagerState.currentPage
                        Box(
                            Modifier
                                .size(if (selected) 6.dp else 4.dp)
                                .background(
                                    if (selected) RexColors.accent else RexColors.textFaint,
                                    CircleShape,
                                ),
                        )
                    }
                }
            }
            IconButton(onClick = onOpenHierarchy, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Default.AccountTree,
                    contentDescription = stringResource(R.string.session_menu),
                    tint = RexColors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun QuickKeyRow(keys: List<QuickKey>, onSend: (ByteArray) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        keys.forEach { key ->
            Surface(
                onClick = { onSend(key.bytes) },
                shape = RoundedCornerShape(9.dp),
                color = RexColors.surfaceAlt,
                border = androidx.compose.foundation.BorderStroke(1.dp, RexColors.border),
            ) {
                Text(
                    stringResource(key.labelRes),
                    color = RexColors.textMuted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                )
            }
        }
    }
}

private fun chunkQuickKeys(
    keys: List<QuickKey>,
    labels: List<String>,
    maxWidth: Dp,
    measure: (String) -> Dp,
): List<List<QuickKey>> {
    if (keys.isEmpty()) return emptyList()
    val rows = ArrayList<MutableList<QuickKey>>()
    var row = ArrayList<QuickKey>()
    var width = 0.dp
    keys.forEachIndexed { index, key ->
        // 22.dp of horizontal text padding plus the 5.dp gap between keys.
        // Material's clickable Surface enforces a 48.dp minimum width.
        val estimated = (measure(labels.getOrElse(index) { "" }) + 27.dp)
            .coerceAtLeast(53.dp)
        if (row.isNotEmpty() && width + estimated > maxWidth) {
            rows.add(row)
            row = ArrayList()
            width = 0.dp
        }
        row.add(key)
        width += estimated
    }
    if (row.isNotEmpty()) rows.add(row)
    return rows
}

@Composable
private fun Modifier.tuiSwipe(
    enabled: Boolean,
    onScroll: (Boolean) -> Unit,
): Modifier {
    if (!enabled) return this
    val callback by rememberUpdatedState(onScroll)
    return pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop
        // One wheel step per 12.dp of finger travel: twice as fast as before.
        val step = 12.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var lastY = down.position.y
            var distance = 0f
            var dragging = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                // The terminal consumes move events, so positionChange() is
                // zero here; use absolute positions instead.
                distance += change.position.y - lastY
                lastY = change.position.y
                if (!dragging && abs(distance) > slop) dragging = true
                if (dragging) {
                    while (abs(distance) >= step) {
                        // Dragging down reveals older output: wheel up.
                        val up = distance > 0f
                        callback(up)
                        distance -= if (up) step else -step
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalScrollRail(
    modifier: Modifier,
    onScroll: (Boolean) -> Unit,
) {
    val callback by rememberUpdatedState(onScroll)
    var fraction by remember { mutableFloatStateOf(1f) }
    BoxWithConstraints(modifier = modifier.width(24.dp)) {
        val thumbHeight = (maxHeight * 0.12f).coerceIn(28.dp, 72.dp)
        val travel = (maxHeight - thumbHeight).coerceAtLeast(0.dp)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(travel) {
                    // 6.dp of thumb travel = one wheel/page step, so dragging
                    // the rail moves through long agent logs quickly.
                    val stepPx = 6.dp.toPx()
                    val travelPx = travel.toPx()
                    var carry = 0f
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        if (travelPx > 0f) {
                            fraction = (fraction + dragAmount / travelPx).coerceIn(0f, 1f)
                        }
                        carry += dragAmount
                        var guard = 0
                        while (abs(carry) >= stepPx && guard++ < 12) {
                            val up = carry < 0f
                            callback(up)
                            carry -= if (up) -stepPx else stepPx
                        }
                        carry = carry.coerceIn(-stepPx * 12f, stepPx * 12f)
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(4.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(RexColors.textFaint.copy(alpha = 0.25f)),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset {
                        IntOffset(0, (travel.toPx() * fraction).roundToInt())
                    }
                    .width(14.dp)
                    .height(thumbHeight)
                    .clip(RoundedCornerShape(7.dp))
                    .background(RexColors.accent.copy(alpha = 0.85f)),
            )
        }
    }
}

@Composable
private fun PromptBar(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onRefresh: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val interactionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = onRefresh, modifier = Modifier.size(36.dp)) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = stringResource(R.string.refresh_screen),
                tint = RexColors.textMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f).focusRequester(focusRequester),
            singleLine = true,
            textStyle = TextStyle(color = RexColors.text, fontSize = 13.sp),
            cursorBrush = SolidColor(RexColors.accent),
            keyboardOptions = KeyboardOptions(
                imeAction = ImeAction.Send,
                keyboardType = KeyboardType.Text,
            ),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(RexColors.surface)
                        .border(1.dp, RexColors.border, RoundedCornerShape(18.dp))
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                        ) {
                            focusRequester.requestFocus()
                            keyboard?.show()
                        }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            stringResource(R.string.prompt_hint),
                            color = RexColors.textFaint,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        IconButton(
            onClick = onSend,
            enabled = value.isNotBlank(),
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                Icons.Default.Send,
                contentDescription = stringResource(R.string.send_prompt),
                tint = if (value.isNotBlank()) RexColors.accent else RexColors.textFaint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun OverlayNotice(
    text: String,
    color: Color,
    top: Boolean = false,
    alignEnd: Boolean = false,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(10.dp),
        contentAlignment = when {
            !top && !alignEnd -> Alignment.Center
            top && alignEnd -> Alignment.TopEnd
            top -> Alignment.TopStart
            else -> Alignment.Center
        },
    ) {
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = RexColors.surfaceHigh.copy(alpha = 0.92f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!top) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.5.dp,
                        color = color,
                    )
                }
                Text(text, color = color, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
