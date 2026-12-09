package com.hrex.rexnative.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.hrex.rexnative.model.AppConnectionStatus
import com.hrex.rexnative.model.AppSessionStatus

object RexColors {
    val background = Color(0xFFF2F5FA)
    val surface = Color(0xFFFFFFFF)
    val surfaceAlt = Color(0xFFF5F8FC)
    val surfaceHigh = Color(0xFFE9EFF7)
    val border = Color(0xFFDCE4F0)
    val borderStrong = Color(0xFFC2CFE2)
    val text = Color(0xFF16202E)
    val textMuted = Color(0xFF5B6B82)
    val textFaint = Color(0xFF8A99AE)
    val accent = Color(0xFF1A73E8)
    val accentDim = Color(0xFFDCE9FF)
    val amber = Color(0xFFB45309)
    val green = Color(0xFF07875A)
    val red = Color(0xFFD92D20)
    val purple = Color(0xFF7C3AED)
    val cyan = Color(0xFF0891B2)

    // The terminal keeps the dark palette so ANSI/output colors do not change.
    val terminalBackground = Color(0xFF0B0D10)
    val terminalForeground = Color(0xFFD7DEE8)
}

private val RexScheme = lightColorScheme(
    primary = RexColors.accent,
    onPrimary = Color.White,
    primaryContainer = RexColors.accentDim,
    onPrimaryContainer = RexColors.text,
    secondary = RexColors.amber,
    onSecondary = Color.White,
    secondaryContainer = RexColors.accentDim,
    onSecondaryContainer = RexColors.text,
    background = RexColors.background,
    onBackground = RexColors.text,
    surface = RexColors.surface,
    onSurface = RexColors.text,
    surfaceVariant = RexColors.surfaceAlt,
    onSurfaceVariant = RexColors.textMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = RexColors.surfaceAlt,
    surfaceContainer = RexColors.surfaceAlt,
    surfaceContainerHigh = RexColors.surfaceHigh,
    surfaceContainerHighest = RexColors.surfaceHigh,
    outline = RexColors.border,
    outlineVariant = RexColors.borderStrong,
    error = RexColors.red,
    onError = Color.White,
    tertiary = RexColors.green,
    onTertiary = Color.White,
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
