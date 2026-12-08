package com.hrex.rexnative.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrex.rexnative.R
import com.hrex.rexnative.model.Host
import com.hrex.rexnative.state.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostsScreen(
    ui: UiState,
    storedPassword: (Host) -> String?,
    onAdd: () -> Unit,
    onEdit: (Host) -> Unit,
    onConnect: (Host, String) -> Unit,
    onDelete: (Host) -> Unit,
    onLogs: () -> Unit,
    onSettings: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(R.string.app_name),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 17.sp,
                        )
                        Text(
                            stringResource(R.string.app_subtitle),
                            color = RexColors.textMuted,
                            fontSize = 11.sp,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onLogs) {
                        Icon(Icons.Default.ReceiptLong, contentDescription = stringResource(R.string.logs))
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = RexColors.background,
                    titleContentColor = RexColors.text,
                    actionIconContentColor = RexColors.textMuted,
                ),
            )
        },
        floatingActionButton = {
            if (ui.hosts.isNotEmpty()) {
                FloatingActionButton(
                    onClick = onAdd,
                    containerColor = RexColors.accent,
                    contentColor = RexColors.background,
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_host))
                }
            }
        },
        containerColor = RexColors.background,
    ) { padding ->
        if (ui.hosts.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                EmptyState(
                    icon = Icons.Default.Dns,
                    title = stringResource(R.string.no_hosts),
                    message = stringResource(R.string.no_hosts_hint),
                    action = {
                        Button(onClick = onAdd) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.add_host))
                        }
                    },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ui.hosts, key = { it.id }) { host ->
                    HostCard(
                        host = host,
                        storedPassword = storedPassword,
                        onEdit = { onEdit(host) },
                        onConnect = { password -> onConnect(host, password) },
                        onDelete = { onDelete(host) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostCard(
    host: Host,
    storedPassword: (Host) -> String?,
    onEdit: () -> Unit,
    onConnect: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        onClick = onEdit,
        colors = CardDefaults.cardColors(containerColor = RexColors.surface),
        border = BorderStroke(1.dp, RexColors.border),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(RexColors.accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Dns, contentDescription = null, tint = RexColors.accent)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    host.displayName,
                    color = RexColors.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(2.dp))
                MonoText("${host.username}@${host.endpoint}", fontSize = 11f)
                if (host.useTailscale) {
                    Spacer(Modifier.size(3.dp))
                    Text(
                        stringResource(R.string.method_tailscale),
                        color = RexColors.cyan,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(RexColors.cyan.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (!host.knownHostKey.isNullOrBlank()) {
                    Spacer(Modifier.size(2.dp))
                    MonoText(stringResource(R.string.stage_handshake) + " · pinned", color = RexColors.textFaint, fontSize = 10f)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Button(
                    onClick = {
                        val password = storedPassword(host)
                        if (password.isNullOrEmpty()) onEdit() else onConnect(password)
                    },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(stringResource(R.string.connect), fontSize = 12.sp)
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.host_menu))
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = RexColors.surfaceHigh,
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.edit)) },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.remove_host), color = RexColors.red) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}
