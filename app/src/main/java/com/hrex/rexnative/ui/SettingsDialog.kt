package com.hrex.rexnative.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrex.rexnative.LocaleHelper
import com.hrex.rexnative.OrientationHelper
import com.hrex.rexnative.R
import com.hrex.rexnative.state.UiState

@Composable
fun SettingsDialog(
    ui: UiState,
    onModeChange: (String) -> Unit,
    onLanguageChange: (String) -> Unit,
    onOrientationChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.settings)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SectionLabel(stringResource(R.string.control_mode))
                ModeRow(
                    label = stringResource(R.string.control_mode_take),
                    selected = ui.ownBlockMode == "take",
                    onSelect = { onModeChange("take") },
                )
                ModeRow(
                    label = stringResource(R.string.control_mode_request),
                    selected = ui.ownBlockMode == "request",
                    onSelect = { onModeChange("request") },
                )

                SectionLabel(
                    stringResource(R.string.language),
                    Modifier.padding(top = 10.dp),
                )
                ModeRow(
                    label = stringResource(R.string.language_system),
                    selected = ui.language == LocaleHelper.SYSTEM,
                    onSelect = { onLanguageChange(LocaleHelper.SYSTEM) },
                )
                ModeRow(
                    label = stringResource(R.string.language_chinese),
                    selected = ui.language == LocaleHelper.CHINESE,
                    onSelect = { onLanguageChange(LocaleHelper.CHINESE) },
                )
                ModeRow(
                    label = stringResource(R.string.language_english),
                    selected = ui.language == LocaleHelper.ENGLISH,
                    onSelect = { onLanguageChange(LocaleHelper.ENGLISH) },
                )

                SectionLabel(
                    stringResource(R.string.orientation),
                    Modifier.padding(top = 10.dp),
                )
                ModeRow(
                    label = stringResource(R.string.orientation_system),
                    selected = ui.orientation == OrientationHelper.SYSTEM,
                    onSelect = { onOrientationChange(OrientationHelper.SYSTEM) },
                )
                ModeRow(
                    label = stringResource(R.string.orientation_portrait),
                    selected = ui.orientation == OrientationHelper.PORTRAIT,
                    onSelect = { onOrientationChange(OrientationHelper.PORTRAIT) },
                )
                ModeRow(
                    label = stringResource(R.string.orientation_landscape),
                    selected = ui.orientation == OrientationHelper.LANDSCAPE,
                    onSelect = { onOrientationChange(OrientationHelper.LANDSCAPE) },
                )

                Spacer(Modifier.padding(top = 6.dp))
                Text(
                    "Rex Native · Kotlin/Compose + termlib",
                    color = RexColors.textFaint,
                    fontSize = 11.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                )
                Text(
                    stringResource(R.string.settings_footer),
                    color = RexColors.textFaint,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.close))
            }
        },
        containerColor = RexColors.surface,
    )
}

@Composable
private fun ModeRow(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            color = if (selected) RexColors.text else RexColors.textMuted,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}
