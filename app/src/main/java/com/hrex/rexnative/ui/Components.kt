package com.hrex.rexnative.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrex.rexnative.R
import com.hrex.rexnative.model.AppConnectionStatus
import com.hrex.rexnative.model.AppSessionStatus
import com.hrex.rexnative.model.SshStage

@Composable
fun StatusPill(status: AppSessionStatus, label: String) {
    val color = statusColor(status)
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.12f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(5.dp).background(color, CircleShape))
        Text(
            text = label,
            color = color,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        style = SectionLabelStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun MonoText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = RexColors.textMuted,
    fontSize: Float = 11f,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontFamily = FontFamily.Monospace,
        fontSize = fontSize.sp,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun ConnectionBanner(
    status: AppConnectionStatus,
    label: String,
    message: String,
    onReconnect: (() -> Unit)?,
    reconnectLabel: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val color = connectionColor(status)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(9.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(7.dp).background(color, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text(message, color = RexColors.textMuted, fontSize = 11.sp)
        }
        if (actionLabel != null && onAction != null) {
            OutlinedButton(onClick = onAction) {
                Text(actionLabel, fontSize = 11.sp)
            }
        }
        if (onReconnect != null) {
            OutlinedButton(onClick = onReconnect) {
                Text(reconnectLabel, fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun EmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        androidx.compose.material3.Icon(
            imageVector = icon,
            contentDescription = null,
            tint = RexColors.textFaint,
            modifier = Modifier.size(34.dp),
        )
        Text(title, color = RexColors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
            message,
            color = RexColors.textMuted,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.size(2.dp))
            action()
        }
    }
}

@Composable
fun StageChip(stage: SshStage, elapsedMs: Long?, state: StageState) {
    val color = when (state) {
        StageState.Done -> RexColors.green
        StageState.Failed -> RexColors.red
        StageState.Pending -> RexColors.textFaint
    }
    val label = stageLabel(stage) + if (elapsedMs != null) " ${elapsedMs}ms" else ""
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.09f))
            .border(1.dp, color.copy(alpha = 0.3f), RoundedCornerShape(5.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp),
    ) {
        Text(label, color = color, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }
}

enum class StageState { Done, Failed, Pending }

@Composable
fun stageLabelRes(stage: SshStage): String = when (stage) {
    SshStage.TCP -> androidx.compose.ui.res.stringResource(R.string.stage_tcp)
    SshStage.HANDSHAKE -> androidx.compose.ui.res.stringResource(R.string.stage_handshake)
    SshStage.AUTH -> androidx.compose.ui.res.stringResource(R.string.stage_auth)
    SshStage.REX -> androidx.compose.ui.res.stringResource(R.string.stage_rex)
    SshStage.DIAL_STDIO -> androidx.compose.ui.res.stringResource(R.string.stage_dial_stdio)
    SshStage.WELCOME -> androidx.compose.ui.res.stringResource(R.string.stage_welcome)
    SshStage.READY -> androidx.compose.ui.res.stringResource(R.string.stage_ready)
}

private fun stageLabel(stage: SshStage): String = when (stage) {
    SshStage.TCP -> "TCP"
    SshStage.HANDSHAKE -> "SSH"
    SshStage.AUTH -> "AUTH"
    SshStage.REX -> "REX"
    SshStage.DIAL_STDIO -> "STDIO"
    SshStage.WELCOME -> "WELCOME"
    SshStage.READY -> "READY"
}

fun statusLabel(status: AppSessionStatus): Int = when (status) {
    AppSessionStatus.Working -> R.string.status_working
    AppSessionStatus.Waiting -> R.string.status_waiting
    AppSessionStatus.Failed -> R.string.status_failed
    AppSessionStatus.Finished -> R.string.status_finished
    AppSessionStatus.Idle -> R.string.status_idle
}

fun connectionLabel(status: AppConnectionStatus): Int = when (status) {
    AppConnectionStatus.Connected -> R.string.session_connected
    AppConnectionStatus.Connecting -> R.string.connecting
    AppConnectionStatus.Reconnecting -> R.string.reconnecting
    AppConnectionStatus.Error -> R.string.connection_failed
    AppConnectionStatus.Disconnected -> R.string.disconnected
    AppConnectionStatus.Idle -> R.string.stage_ready
}

fun shortId(id: String, length: Int = 6): String =
    if (id.length <= length) id else id.takeLast(length)

@Composable
fun RexLabelDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.session_label)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.trim()) }) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
        containerColor = RexColors.surface,
    )
}
