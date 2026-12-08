package com.hrex.rexnative.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hrex.rexnative.R
import com.hrex.rexnative.TailscaleHelper
import com.hrex.rexnative.model.ConnectionTestResult
import com.hrex.rexnative.model.Host
import com.hrex.rexnative.model.SshStage
import com.hrex.rexnative.state.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostEditScreen(
    host: Host?,
    ui: UiState,
    storedPassword: (Host) -> String?,
    onClose: () -> Unit,
    onSave: (Host, String?) -> Unit,
    onConnect: (Host, String) -> Unit,
    onTest: (Host, String) -> Unit,
) {
    val context = LocalContext.current
    val newHost = remember { Host() }
    val base = host ?: newHost

    var name by remember(host?.id) { mutableStateOf(host?.name ?: "") }
    var hostText by remember(host?.id) { mutableStateOf(host?.host ?: "") }
    var portText by remember(host?.id) { mutableStateOf((host?.port ?: 22).toString()) }
    var username by remember(host?.id) { mutableStateOf(host?.username ?: "") }
    var password by remember(host?.id) { mutableStateOf("") }
    var rexCommand by remember(host?.id) { mutableStateOf(host?.rexCommand ?: "") }
    var rexServer by remember(host?.id) { mutableStateOf(host?.rexServer ?: "") }
    var useTailscale by remember(host?.id) { mutableStateOf(host?.useTailscale ?: false) }
    var vpnActive by remember(host?.id) {
        mutableStateOf(TailscaleHelper.isVpnActive(context))
    }
    var showPassword by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vpnActive = TailscaleHelper.isVpnActive(context)
    }

    LaunchedEffect(host?.id) {
        if (host != null) {
            val stored = storedPassword(host)
            if (!stored.isNullOrEmpty() && password.isEmpty()) password = stored
        }
    }

    fun buildHost(): Host {
        val existing = ui.hosts.firstOrNull { it.id == host?.id }
        return base.copy(
            name = name.trim(),
            host = hostText.trim(),
            port = portText.toIntOrNull() ?: 22,
            username = username.trim(),
            rexCommand = rexCommand.trim(),
            rexServer = rexServer.trim(),
            knownHostKey = existing?.knownHostKey ?: host?.knownHostKey,
            useTailscale = useTailscale,
        )
    }

    fun validate(requirePassword: Boolean): Host? {
        val built = buildHost()
        formError = when {
            built.host.isBlank() -> context.getString(R.string.host_required)
            built.port !in 1..65535 -> context.getString(R.string.invalid_port)
            built.username.isBlank() -> context.getString(R.string.username_required)
            requirePassword && password.isEmpty() -> context.getString(R.string.password_required)
            else -> null
        }
        return if (formError == null) built else null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(if (host == null) R.string.add_host else R.string.edit_host),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RexColors.background,
                    titleContentColor = RexColors.text,
                    navigationIconContentColor = RexColors.textMuted,
                ),
            )
        },
        bottomBar = {
            Surface(color = RexColors.background, tonalElevation = 0.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            val built = validate(requirePassword = true) ?: return@OutlinedButton
                            onTest(built, password)
                        },
                        enabled = !ui.testing && !ui.connecting,
                    ) {
                        Text(
                            stringResource(
                                if (ui.testing) R.string.testing else R.string.test_connection,
                            ),
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(
                        onClick = {
                            val built = validate(requirePassword = false) ?: return@OutlinedButton
                            onSave(built, password)
                            onClose()
                        },
                        enabled = !ui.connecting,
                    ) {
                        Text(stringResource(R.string.save), fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            val built = validate(requirePassword = true) ?: return@Button
                            onSave(built, password)
                            onConnect(built, password)
                            onClose()
                        },
                        enabled = !ui.testing && !ui.connecting,
                    ) {
                        Text(
                            stringResource(
                                if (ui.connecting) R.string.connecting else R.string.connect,
                            ),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        },
        containerColor = RexColors.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionLabel(stringResource(R.string.connection_section))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !useTailscale,
                    onClick = { useTailscale = false },
                    label = {
                        Text(stringResource(R.string.method_direct), fontSize = 12.sp)
                    },
                )
                FilterChip(
                    selected = useTailscale,
                    onClick = {
                        useTailscale = true
                        vpnActive = TailscaleHelper.isVpnActive(context)
                    },
                    label = {
                        Text(stringResource(R.string.method_tailscale), fontSize = 12.sp)
                    },
                )
            }
            if (useTailscale) {
                TailscaleCard(
                    vpnActive = vpnActive,
                    onOpenTailscale = {
                        if (!TailscaleHelper.open(context)) {
                            formError = context.getString(R.string.tailscale_open_failed)
                        }
                    },
                )
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.host_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = hostText,
                    onValueChange = { hostText = it },
                    label = { Text(stringResource(R.string.host_address)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.port)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(110.dp),
                )
            }
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(R.string.username)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.password)) },
                singleLine = true,
                visualTransformation = if (showPassword) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = null,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.size(2.dp))
            SectionLabel(stringResource(R.string.rex_section))
            OutlinedTextField(
                value = rexCommand,
                onValueChange = { rexCommand = it },
                label = { Text(stringResource(R.string.rex_command)) },
                placeholder = {
                    Text(
                        stringResource(R.string.rex_command_hint),
                        fontSize = 11.sp,
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = rexServer,
                onValueChange = { rexServer = it },
                label = { Text(stringResource(R.string.rex_server)) },
                placeholder = {
                    Text(stringResource(R.string.rex_server_hint), fontSize = 11.sp)
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (formError != null) {
                Text(
                    text = formError ?: "",
                    color = RexColors.red,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(RexColors.red.copy(alpha = 0.08f))
                        .padding(10.dp),
                )
            }

            ui.testResult?.let { result ->
                Spacer(Modifier.size(4.dp))
                TestResultCard(result)
            }
            Spacer(Modifier.size(16.dp))
        }
    }
}

@Composable
private fun TailscaleCard(
    vpnActive: Boolean,
    onOpenTailscale: () -> Unit,
) {
    val color = if (vpnActive) RexColors.green else RexColors.amber
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(RexColors.surfaceAlt)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(
                    if (vpnActive) R.string.tailscale_connected else R.string.tailscale_disconnected,
                ),
                color = color,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Text(
            stringResource(R.string.tailscale_hint),
            color = RexColors.textMuted,
            fontSize = 11.sp,
            lineHeight = 16.sp,
        )
        OutlinedButton(
            onClick = onOpenTailscale,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(stringResource(R.string.open_tailscale), fontSize = 11.sp)
        }
    }
}

@Composable
private fun TestResultCard(result: ConnectionTestResult) {
    val color = if (result.success) RexColors.green else RexColors.red
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(color.copy(alpha = 0.07f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (result.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(
                    if (result.success) R.string.stage_ready else R.string.connection_failed,
                ),
                color = color,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.weight(1f))
            result.rttMs?.let {
                MonoText(stringResource(R.string.latency, it), color = RexColors.textMuted)
            }
            result.revision?.let {
                Spacer(Modifier.width(8.dp))
                MonoText(stringResource(R.string.server_revision, it))
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (stage in SshStage.values()) {
                val elapsed = result.timings[stage]
                val state = when {
                    !result.success && result.stage == stage -> StageState.Failed
                    elapsed != null || result.success -> StageState.Done
                    else -> StageState.Pending
                }
                StageChip(stage, elapsed, state)
            }
        }
        if (!result.success) {
            Text(
                result.message,
                color = RexColors.textMuted,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
    }
}
