package com.hrex.rexnative.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.hrex.rexnative.model.AppConnectionStatus
import com.hrex.rexnative.model.AppSessionStatus

object RexColors {
    val background = Color(0xFF0B0D10)
    val surface = Color(0xFF11151A)
    val surfaceAlt = Color(0xFF171C23)
    val surfaceHigh = Color(0xFF1D242D)
    val border = Color(0xFF252C36)
    val borderStrong = Color(0xFF33404F)
    val text = Color(0xFFD7DEE8)
    val textMuted = Color(0xFF8B98A9)
    val textFaint = Color(0xFF5D6A7A)
    val accent = Color(0xFF7AA2F7)
    val accentDim = Color(0xFF3D5A8A)
    val amber = Color(0xFFE0AF68)
    val green = Color(0xFF9ECE6A)
    val red = Color(0xFFF7768E)
    val purple = Color(0xFFBB9AF7)
    val cyan = Color(0xFF7DCFFF)
}

private val RexScheme = darkColorScheme(
    primary = RexColors.accent,
    onPrimary = RexColors.background,
    primaryContainer = RexColors.accentDim,
    onPrimaryContainer = RexColors.text,
    secondary = RexColors.amber,
    onSecondary = RexColors.background,
    background = RexColors.background,
    onBackground = RexColors.text,
    surface = RexColors.surface,
    onSurface = RexColors.text,
    surfaceVariant = RexColors.surfaceAlt,
    onSurfaceVariant = RexColors.textMuted,
    outline = RexColors.border,
    outlineVariant = RexColors.borderStrong,
    error = RexColors.red,
    onError = RexColors.background,
    tertiary = RexColors.green,
    onTertiary = RexColors.background,
)

val MonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    color = RexColors.textMuted,
)

val SectionLabelStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 10.sp,
    letterSpacing = 1.sp,
    fontWeight = FontWeight.SemiBold,
    color = RexColors.textFaint,
)

@Composable
fun RexTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RexScheme,
        typography = Typography(),
        content = content,
    )
}

fun statusColor(status: AppSessionStatus): Color = when (status) {
    AppSessionStatus.Working -> RexColors.accent
    AppSessionStatus.Waiting -> RexColors.amber
    AppSessionStatus.Failed -> RexColors.red
    AppSessionStatus.Finished -> RexColors.green
    AppSessionStatus.Idle -> RexColors.textFaint
}

fun connectionColor(status: AppConnectionStatus): Color = when (status) {
    AppConnectionStatus.Connected -> RexColors.green
    AppConnectionStatus.Connecting -> RexColors.amber
    AppConnectionStatus.Reconnecting -> RexColors.amber
    AppConnectionStatus.Error -> RexColors.red
    AppConnectionStatus.Disconnected -> RexColors.textFaint
    AppConnectionStatus.Idle -> RexColors.textFaint
}
