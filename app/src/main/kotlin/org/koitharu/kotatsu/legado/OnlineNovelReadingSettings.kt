package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.remember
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
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.ui.dialog.LibrarySectionHeader
import kotlin.math.roundToInt

/** App mode inherits the active application theme; fixed modes override coherent semantic pairs. */
internal fun readerColorScheme(theme: OnlineNovelReaderPreferences.Theme, appScheme: ColorScheme): ColorScheme {
    val roles = when (theme) {
        OnlineNovelReaderPreferences.Theme.APP -> return appScheme
        OnlineNovelReaderPreferences.Theme.PAPER -> OnlineReaderColorRoles.paper
        OnlineNovelReaderPreferences.Theme.DARK -> OnlineReaderColorRoles.dark
        OnlineNovelReaderPreferences.Theme.OLED -> OnlineReaderColorRoles.oled
        OnlineNovelReaderPreferences.Theme.GREEN -> OnlineReaderColorRoles.green
    }
    val base = if (roles.dark) darkColorScheme() else lightColorScheme()
    val background = Color(roles.background)
    val foreground = Color(roles.foreground)
    val muted = Color(roles.muted)
    val accent = Color(roles.accent)
    val onAccent = Color(roles.onAccent)
    val container = Color(roles.container)
    val outline = Color(roles.outline)
    return base.copy(
        primary = accent, onPrimary = onAccent,
        primaryContainer = container, onPrimaryContainer = foreground,
        secondary = accent, onSecondary = onAccent,
        secondaryContainer = container, onSecondaryContainer = foreground,
        tertiary = accent, onTertiary = onAccent,
        tertiaryContainer = container, onTertiaryContainer = foreground,
        background = background, onBackground = foreground,
        surface = background, onSurface = foreground,
        surfaceVariant = container, onSurfaceVariant = muted,
        surfaceTint = accent, outline = outline, outlineVariant = outline,
        surfaceDim = background, surfaceBright = container,
        surfaceContainerLowest = background, surfaceContainerLow = background,
        surfaceContainer = container, surfaceContainerHigh = container, surfaceContainerHighest = container,
        inverseSurface = foreground, inverseOnSurface = background, inversePrimary = background,
        error = Color(roles.error), onError = Color(roles.onError),
        errorContainer = Color(roles.errorContainer), onErrorContainer = foreground,
    )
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
    appScheme: ColorScheme,
    themeHour: Int,
    wallpaper: Bitmap?,
    wallpaperBusy: Boolean,
    wallpaperFailed: Boolean,
    onChooseWallpaper: () -> Unit,
    onClearWallpaper: () -> Unit,
    bookWallpaperActive: Boolean,
    onChooseBookWallpaper: () -> Unit,
    onClearBookWallpaper: () -> Unit,
    bookProfileActive: Boolean,
    bookProfileFailed: Boolean,
    onBookProfileChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val fontLabels = listOf(R.string.tsubaki_online_font_default, R.string.tsubaki_online_font_serif,
        R.string.tsubaki_online_font_sans, R.string.tsubaki_online_font_mono)
    val themeLabels = listOf(R.string.tsubaki_online_theme_app, R.string.tsubaki_online_theme_paper,
        R.string.tsubaki_online_theme_dark, R.string.tsubaki_online_theme_oled, R.string.tsubaki_online_theme_green)
    val presetLabels = listOf(R.string.tsubaki_online_preset_compact, R.string.tsubaki_online_preset_balanced,
        R.string.tsubaki_online_preset_large)
    val palette = readerColorScheme(value.effectiveTheme(themeHour), appScheme)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tsubaki_online_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LibrarySectionHeader(stringResource(R.string.rc25_profile_title))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.rc25_profile_switch), Modifier.weight(1f))
                    Switch(bookProfileActive, onCheckedChange = onBookProfileChange)
                }
                Text(stringResource(if (bookProfileActive) R.string.rc25_profile_local else R.string.rc25_profile_global),
                    style = MaterialTheme.typography.bodySmall)
                if (bookProfileFailed) Text(stringResource(R.string.rc25_profile_limit), color = MaterialTheme.colorScheme.error)
                LibrarySectionHeader(stringResource(R.string.tsubaki_online_preview_title))
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                    color = palette.background, contentColor = palette.onBackground) {
                    Box {
                    OnlineReaderWallpaper(wallpaper, value.wallpaperPercent, Modifier.matchParentSize())
                    PaperTextureLayer(value.paperTexture, palette.background, Modifier.matchParentSize())
                    Column(
                        Modifier.align(Alignment.TopCenter)
                            .padding(horizontal = value.margin.dp)
                            .readingColumnWidth(value.columnWidth)
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(value.spacing.dp),
                    ) {
                        listOf(R.string.tsubaki_online_preview_text, R.string.tsubaki_ui_preview_paragraph).forEach { sample ->
                            Text(visuallyIndented(stringResource(sample), value.paragraphIndent),
                                fontSize = value.fontSize.sp,
                                lineHeight = (value.fontSize * value.linePercent / 100f).sp,
                                fontFamily = readerFont(value.font),
                                letterSpacing = (value.letterSpacingTenths / 10f).sp,
                                textAlign = if (value.justify) TextAlign.Justify else TextAlign.Start,
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
                }
                LibrarySectionHeader(stringResource(R.string.rc21_wallpaper_title))
                Text(stringResource(R.string.rc21_wallpaper_hint), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(if (bookWallpaperActive) R.string.rc25_book_wallpaper_active
                    else R.string.rc25_book_wallpaper_inherit), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(enabled = !wallpaperBusy, onClick = onChooseBookWallpaper) { Text(stringResource(R.string.rc25_book_wallpaper_choose)) }
                    TextButton(enabled = !wallpaperBusy && (bookWallpaperActive || wallpaperFailed), onClick = onClearBookWallpaper) {
                        Text(stringResource(R.string.rc25_book_wallpaper_clear))
                    }
                }
                Text(stringResource(R.string.rc25_global_wallpaper), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(enabled = !wallpaperBusy && !bookWallpaperActive, onClick = onChooseWallpaper) { Text(stringResource(R.string.rc21_wallpaper_choose)) }
                    TextButton(enabled = !wallpaperBusy && !bookWallpaperActive && (wallpaper != null || wallpaperFailed), onClick = onClearWallpaper) { Text(stringResource(R.string.rc21_wallpaper_clear)) }
                }
                Text(stringResource(R.string.rc25_book_wallpaper_hint), style = MaterialTheme.typography.bodySmall)
                if (wallpaperBusy) Text(stringResource(R.string.tsubaki_legado_loading))
                if (wallpaperFailed) Text(stringResource(R.string.rc21_wallpaper_error), color = MaterialTheme.colorScheme.error)
                if (wallpaper != null) ReaderSlider(stringResource(R.string.rc21_wallpaper_opacity, value.wallpaperPercent), value.wallpaperPercent, 0..15) {
                    onChange(value.copy(wallpaperPercent = it))
                }
                LibrarySectionHeader(stringResource(R.string.rc23_texture_title))
                PaperTextureChoices(value.paperTexture) { onChange(value.copy(paperTexture = it)) }
                LibrarySectionHeader(stringResource(R.string.tsubaki_online_theme))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.rc25_auto_theme), Modifier.weight(1f))
                    Switch(value.automaticTheme, onCheckedChange = { onChange(value.copy(automaticTheme = it)) })
                }
                Text(stringResource(R.string.rc25_auto_theme_hint), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OnlineNovelReaderPreferences.Theme.entries.forEachIndexed { index, theme ->
                        val swatch = readerColorScheme(theme, appScheme)
                        FilterChip(selected = !value.automaticTheme && value.theme == theme, onClick = { onChange(value.copy(theme = theme, automaticTheme = false)) },
                            label = { Text(stringResource(themeLabels[index])) },
                            leadingIcon = {
                                Surface(
                                    modifier = Modifier.size(24.dp).border(1.dp, swatch.outline, CircleShape)
                                        .clearAndSetSemantics { },
                                    shape = CircleShape,
                                    color = swatch.background,
                                    contentColor = swatch.onBackground,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text("A", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            })
                    }
                }
                LibrarySectionHeader(stringResource(R.string.tsubaki_online_presets))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OnlineNovelReaderPreferences.Preset.entries.forEachIndexed { index, preset ->
                        FilterChip(selected = value.applyPreset(preset) == value,
                            onClick = { onChange(value.applyPreset(preset)) },
                            label = { Text(stringResource(presetLabels[index])) })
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
                ReaderSlider(stringResource(R.string.rc23_indent_value, value.paragraphIndent), value.paragraphIndent, 0..2) {
                    onChange(value.copy(paragraphIndent = it))
                }
                Text(stringResource(R.string.rc23_column_width))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReadingParagraphs.columnWidths.forEach { width ->
                        FilterChip(selected = value.columnWidth == width, onClick = { onChange(value.copy(columnWidth = width)) },
                            label = { Text(if (width == 0) stringResource(R.string.rc23_width_full) else "$width dp") })
                    }
                }
                ReaderSlider(stringResource(R.string.tsubaki_online_margin, value.margin), value.margin, 8..40) {
                    onChange(value.copy(margin = it))
                }
                LibrarySectionHeader(stringResource(R.string.tsubaki_online_font_family))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OnlineNovelReaderPreferences.Font.entries.forEachIndexed { index, font ->
                        FilterChip(selected = value.font == font, onClick = { onChange(value.copy(font = font)) },
                            label = { Text(stringResource(fontLabels[index])) })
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
                LibrarySectionHeader(stringResource(R.string.rc25_break_title))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ReadingBreakTimer.choices.forEach { minutes ->
                        FilterChip(selected = value.breakMinutes == minutes,
                            onClick = { onChange(value.copy(breakMinutes = minutes)) },
                            label = { Text(if (minutes == 0) stringResource(R.string.rc25_break_off)
                                else stringResource(R.string.rc25_break_minutes, minutes)) })
                    }
                }
                Text(stringResource(R.string.rc25_break_hint), style = MaterialTheme.typography.bodySmall)
                LibrarySectionHeader(stringResource(R.string.rc23_auto_scroll))
                ReaderSlider(stringResource(R.string.rc23_auto_speed, value.autoScrollSpeed), value.autoScrollSpeed,
                    OnlineAutoScroll.MIN_SPEED..OnlineAutoScroll.MAX_SPEED) {
                    onChange(value.copy(autoScrollSpeed = it))
                }
                Text(stringResource(R.string.rc23_auto_hint), style = MaterialTheme.typography.bodySmall)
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

/** Draw only a restrained, fixed local backdrop, leaving text and controls independent. */
@Composable
internal fun OnlineReaderWallpaper(
    bitmap: Bitmap?, percent: Int, modifier: Modifier,
    scope: OnlineReaderWallpaperStore.Scope = OnlineReaderWallpaperStore.Scope.ONLINE,
) {
    if (bitmap == null || percent <= 0) return
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val placement = rememberWallpaperPlacement(scope)
    val enhancedAllowed = scope == OnlineReaderWallpaperStore.Scope.SHELF || scope == OnlineReaderWallpaperStore.Scope.ONLINE_SHELF
    val alpha = placement.effectiveOpacity(percent, enhancedAllowed)
    val filter = remember(placement.effect) {
        if (placement.effect == WallpaperEffect.ORIGINAL) null
        else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(placement.effect.saturation) })
    }
    Canvas(modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val rect = placement.destination(image.width, image.height, size.width, size.height)
        clipRect {
            drawImage(image, dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                dstSize = IntSize(rect.width.roundToInt(), rect.height.roundToInt()),
                alpha = alpha, colorFilter = filter)
        }
    }
}

/** Short live-edit panel; the same bounded preferences drive the actual reader. */
@Composable
internal fun OnlineQuickLayoutDialog(
    value: OnlineNovelReaderPreferences,
    onChange: (OnlineNovelReaderPreferences) -> Unit,
    wallpaperAvailable: Boolean,
    bookProfileActive: Boolean,
    onDismiss: () -> Unit,
    onFullSettings: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rc25_quick_layout)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (bookProfileActive) R.string.rc25_profile_local else R.string.rc25_profile_global),
                    style = MaterialTheme.typography.bodySmall)
                ReaderSlider(stringResource(R.string.tsubaki_online_font_size, value.fontSize), value.fontSize, 12..36) {
                    onChange(value.copy(fontSize = it))
                }
                ReaderSlider(stringResource(R.string.tsubaki_online_line_height, value.linePercent), value.linePercent, 120..220) {
                    onChange(value.copy(linePercent = it))
                }
                if (wallpaperAvailable) {
                    ReaderSlider(stringResource(R.string.rc21_wallpaper_opacity, value.wallpaperPercent), value.wallpaperPercent, 0..15) {
                        onChange(value.copy(wallpaperPercent = it))
                    }
                }
                Text(stringResource(R.string.rc25_quick_layout_hint), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
        dismissButton = { TextButton(onClick = onFullSettings) { Text(stringResource(R.string.tsubaki_online_settings)) } },
    )
}
