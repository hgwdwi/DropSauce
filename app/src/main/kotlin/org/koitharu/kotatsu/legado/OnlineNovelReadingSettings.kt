package org.koitharu.kotatsu.legado

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.Surface
import androidx.compose.material3.FilterChip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.koitharu.kotatsu.R
import kotlin.math.roundToInt

internal data class OnlineNovelPalette(val background: Color, val foreground: Color)

@Composable
internal fun readerPalette(theme: OnlineNovelReaderPreferences.Theme): OnlineNovelPalette = when (theme) {
    OnlineNovelReaderPreferences.Theme.APP -> OnlineNovelPalette(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.onBackground)
    OnlineNovelReaderPreferences.Theme.PAPER -> OnlineNovelPalette(Color(0xFFF5EEDD), Color(0xFF302B23))
    OnlineNovelReaderPreferences.Theme.DARK -> OnlineNovelPalette(Color(0xFF22252A), Color(0xFFE5E7EB))
    OnlineNovelReaderPreferences.Theme.OLED -> OnlineNovelPalette(Color.Black, Color(0xFFD8D8D8))
    OnlineNovelReaderPreferences.Theme.GREEN -> OnlineNovelPalette(Color(0xFFE5EFDC), Color(0xFF26362B))
}

internal fun readerFont(font: OnlineNovelReaderPreferences.Font): FontFamily = when (font) {
    OnlineNovelReaderPreferences.Font.DEFAULT -> FontFamily.Default
    OnlineNovelReaderPreferences.Font.SERIF -> FontFamily.Serif
    OnlineNovelReaderPreferences.Font.SANS -> FontFamily.SansSerif
    OnlineNovelReaderPreferences.Font.MONOSPACE -> FontFamily.Monospace
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OnlineNovelSettingsDialog(
    value: OnlineNovelReaderPreferences,
    onChange: (OnlineNovelReaderPreferences) -> Unit,
    onDismiss: () -> Unit,
) {
    val fontLabels = listOf(R.string.tsubaki_online_font_default, R.string.tsubaki_online_font_serif,
        R.string.tsubaki_online_font_sans, R.string.tsubaki_online_font_mono)
    val themeLabels = listOf(R.string.tsubaki_online_theme_app, R.string.tsubaki_online_theme_paper,
        R.string.tsubaki_online_theme_dark, R.string.tsubaki_online_theme_oled, R.string.tsubaki_online_theme_green)
    val presetLabels = listOf(R.string.tsubaki_online_preset_compact, R.string.tsubaki_online_preset_balanced,
        R.string.tsubaki_online_preset_large)
    val palette = readerPalette(value.theme)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tsubaki_online_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.tsubaki_online_preview_title), style = MaterialTheme.typography.titleSmall)
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                    color = palette.background, contentColor = palette.foreground) {
                    Text(stringResource(R.string.tsubaki_online_preview_text),
                        fontSize = value.fontSize.sp,
                        lineHeight = (value.fontSize * value.linePercent / 100f).sp,
                        fontFamily = readerFont(value.font),
                        letterSpacing = (value.letterSpacingTenths / 10f).sp,
                        textAlign = if (value.justify) TextAlign.Justify else TextAlign.Start,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = value.margin.dp, vertical = 12.dp))
                }
                Text(stringResource(R.string.tsubaki_online_presets), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OnlineNovelReaderPreferences.Preset.entries.forEachIndexed { index, preset ->
                        TextButton(onClick = { onChange(value.applyPreset(preset)) }) {
                            Text(stringResource(presetLabels[index]))
                        }
                    }
                }
                ReaderSlider(stringResource(R.string.tsubaki_online_font_size, value.fontSize), value.fontSize, 12..36) {
                    onChange(value.copy(fontSize = it))
                }
                ReaderSlider(stringResource(R.string.tsubaki_online_line_height, value.linePercent), value.linePercent, 120..220) {
                    onChange(value.copy(linePercent = it))
                }
                ReaderSlider(stringResource(R.string.tsubaki_online_spacing, value.spacing), value.spacing, 0..24) {
                    onChange(value.copy(spacing = it))
                }
                ReaderSlider(stringResource(R.string.tsubaki_online_margin, value.margin), value.margin, 8..40) {
                    onChange(value.copy(margin = it))
                }
                Text(stringResource(R.string.tsubaki_online_font_family), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OnlineNovelReaderPreferences.Font.entries.forEachIndexed { index, font ->
                        FilterChip(selected = value.font == font, onClick = { onChange(value.copy(font = font)) },
                            label = { Text(stringResource(fontLabels[index])) })
                    }
                }
                Text(stringResource(R.string.tsubaki_online_theme), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OnlineNovelReaderPreferences.Theme.entries.forEachIndexed { index, theme ->
                        FilterChip(selected = value.theme == theme, onClick = { onChange(value.copy(theme = theme)) },
                            label = { Text(stringResource(themeLabels[index])) })
                    }
                }
                ReaderSlider(stringResource(R.string.tsubaki_online_letter_spacing, value.letterSpacingTenths),
                    value.letterSpacingTenths, 0..10) {
                    onChange(value.copy(letterSpacingTenths = it))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.tsubaki_online_justify), Modifier.weight(1f))
                    Switch(value.justify, onCheckedChange = { onChange(value.copy(justify = it)) })
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.tsubaki_online_immersive), Modifier.weight(1f))
                    Switch(value.immersive, onCheckedChange = { onChange(value.copy(immersive = it)) })
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = {
            TextButton(onClick = { onChange(OnlineNovelReaderPreferences()) }) {
                Text(stringResource(R.string.tsubaki_online_reset))
            }
        },
    )
}

@Composable
private fun ReaderSlider(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Text(label)
    Slider(value.toFloat(), onValueChange = { onChange(it.roundToInt()) },
        valueRange = range.first.toFloat()..range.last.toFloat(), modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp))
}
