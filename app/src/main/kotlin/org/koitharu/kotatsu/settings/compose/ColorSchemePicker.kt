package org.koitharu.kotatsu.settings.compose

import android.content.Context
import android.content.res.TypedArray
import androidx.appcompat.R as appcompatR
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import org.koitharu.kotatsu.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.koitharu.kotatsu.core.prefs.ColorScheme
import org.koitharu.kotatsu.core.util.ext.HapticEffect
import org.koitharu.kotatsu.core.util.ext.rememberHapticEffect
import com.google.android.material.R as materialR

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue

/**
 * Inline horizontal color-scheme picker that mirrors the legacy ThemeChooserPreference:
 * each entry is a small themed preview card (with a tiny "Abc" + primary/secondary swatches),
 * tap-to-select, check mark on the active one.
 *
 * Lives inline within the AppearanceScreen (not a dialog) — matching the legacy widget's
 * placement on the page.
 */
@Composable
fun ColorSchemePickerRow(
	title: String,
	selectedValue: String,
	onValueChange: (String) -> Unit,
	shape: Shape = MaterialTheme.shapes.medium,
	enabled: Boolean = true,
) {
	val context = LocalContext.current
	val haptic = rememberHapticEffect()
	val schemes = remember(selectedValue) { ColorScheme.getAvailableList().filter { it.customHue == null || it.name == selectedValue } }
	val configuration = LocalConfiguration.current
	val previews = remember(context, configuration, schemes) {
		schemes.map { it to resolveSchemeColors(context, it.styleResId) }
	}
	val listState = rememberLazyListState()
	val active = previews.firstOrNull { it.first.name == selectedValue }
	LaunchedEffect(selectedValue, previews) {
		val index = previews.indexOfFirst { it.first.name == selectedValue }
		if (index >= 0) listState.scrollToItem(index)
	}

	Surface(
		modifier = Modifier.fillMaxWidth(),
		shape = shape,
		color = MaterialTheme.colorScheme.surfaceContainer,
	) {
		Column(
			modifier = Modifier.padding(vertical = 12.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp),
		) {
			Text(
				text = title,
				style = MaterialTheme.typography.titleMedium,
				modifier = Modifier.padding(horizontal = 16.dp),
			)
			active?.let { (scheme, colors) ->
				Surface(
					modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
					shape = RoundedCornerShape(16.dp),
					color = colors.surface,
					contentColor = colors.onSurface,
				) {
					Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
						Text(stringResource(R.string.rc21_theme_selected), style = MaterialTheme.typography.labelSmall)
						Text(stringResource(scheme.titleResId), style = MaterialTheme.typography.titleMedium)
						Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
							listOf(colors.primary, colors.secondary, colors.tertiary, colors.surfaceHigh).forEach { swatch ->
								Box(Modifier.weight(1f).height(16.dp).background(swatch, RoundedCornerShape(6.dp)))
							}
						}
					}
				}
			}
			LazyRow(
				state = listState,
				contentPadding = PaddingValues(horizontal = 12.dp),
				horizontalArrangement = Arrangement.spacedBy(8.dp),
			) {
				items(previews, key = { it.first.name }) { (scheme, colors) ->
					ColorSchemeCard(
						scheme = scheme,
						colors = colors,
						selected = scheme.name == selectedValue,
						enabled = enabled,
						onClick = {
							haptic(HapticEffect.CONFIRM)
							onValueChange(scheme.name)
						},
					)
				}
			}
		}
	}
}

/** Choose a resource-backed hue instead of injecting arbitrary runtime theme attributes. */
@Composable
fun CustomHuePicker(selectedValue: String, onApply: (String) -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val activeHue = ColorScheme.entries.firstOrNull { it.name == selectedValue }?.customHue
    var hue by remember(selectedValue) { mutableIntStateOf(activeHue ?: 210) }
    val scheme = ColorScheme.forCustomHue(hue)
    val colors = remember(context, configuration, scheme) { resolveSchemeColors(context, scheme.styleResId) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.rc22_custom_hue_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.rc22_custom_hue_hint), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.rc22_custom_hue_value, hue))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (index in 0 until 24) {
                    val swatch = Color.hsl(index * 15f, 0.55f, 0.5f)
                    Box(Modifier.weight(1f).height(10.dp).background(swatch, RoundedCornerShape(2.dp)))
                }
            }
            Slider(value = hue.toFloat(), onValueChange = { hue = (it / 15f).roundToInt().coerceIn(0, 23) * 15 },
                valueRange = 0f..345f, steps = 22)
            Surface(shape = RoundedCornerShape(12.dp), color = colors.surface, contentColor = colors.onSurface) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(scheme.titleResId), style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(colors.primary, colors.secondary, colors.tertiary, colors.surfaceHigh).forEach {
                            Box(Modifier.weight(1f).height(20.dp).background(it, RoundedCornerShape(6.dp)))
                        }
                    }
                }
            }
            TextButton(enabled = selectedValue != scheme.name, onClick = { onApply(scheme.name) }) {
                Text(stringResource(R.string.rc22_custom_hue_apply))
            }
        }
    }
}

@Composable
private fun ColorSchemeCard(
	scheme: ColorScheme,
	colors: SchemePreviewColors,
	selected: Boolean,
	enabled: Boolean,
	onClick: () -> Unit,
) {
	val cardShape = RoundedCornerShape(16.dp)
	val borderColor by animateColorAsState(
		targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
		label = "cardBorderColor",
	)
	val border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor)

	Column(
		modifier = Modifier
			.width(96.dp)
			.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		Surface(
			modifier = Modifier.size(width = 88.dp, height = 110.dp),
			shape = cardShape,
			color = colors.surface,
			border = border,
		) {
			Box(modifier = Modifier.padding(8.dp)) {
				Text(
					text = stringResource(R.string.rc21_theme_preview),
					color = colors.onSurface,
					style = MaterialTheme.typography.titleSmall,
					modifier = Modifier.align(Alignment.TopStart),
				)
				Column(
					modifier = Modifier.align(Alignment.BottomStart),
					verticalArrangement = Arrangement.spacedBy(4.dp),
				) {
					Box(
						modifier = Modifier
							.fillMaxWidth(0.4f)
							.height(6.dp)
							.background(colors.secondary, RoundedCornerShape(4.dp)),
					)
					Box(
						modifier = Modifier
							.fillMaxWidth(0.7f)
							.height(6.dp)
							.background(colors.secondary, RoundedCornerShape(4.dp)),
					)
				}
				Box(
					modifier = Modifier
						.align(Alignment.BottomEnd)
						.size(16.dp)
						.background(colors.primary, RoundedCornerShape(6.dp)),
				)
			}
		}
		Spacer(Modifier.height(6.dp))
		Text(
			text = stringResource(scheme.titleResId),
			style = MaterialTheme.typography.labelSmall,
			fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
			maxLines = 1,
			color = if (enabled) MaterialTheme.colorScheme.onSurface
			else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
		)
	}
}

@Immutable
private data class SchemePreviewColors(
	val primary: Color,
	val secondary: Color,
	val surface: Color,
	val onSurface: Color,
	val tertiary: Color,
	val surfaceHigh: Color,
)

/** Resolve a ColorScheme's primary/secondary/surface colors by inflating its theme overlay. */
@android.annotation.SuppressLint("ResourceType")
private fun resolveSchemeColors(context: Context, styleResId: Int): SchemePreviewColors {
	val themed = ContextThemeWrapper(context, styleResId)
	val attrs = intArrayOf(
		appcompatR.attr.colorPrimary,
		materialR.attr.colorSecondary,
		materialR.attr.colorSurfaceContainer,
		materialR.attr.colorOnSurface,
		materialR.attr.colorTertiary,
		materialR.attr.colorSurfaceContainerHigh,
	)
	val ta: TypedArray = themed.obtainStyledAttributes(attrs)
	try {
		val primary = ta.getColor(0, 0xFF000000.toInt())
		val secondary = ta.getColor(1, primary)
		val surface = ta.getColor(2, 0xFFFFFFFF.toInt())
		val onSurface = ta.getColor(3, 0xFF000000.toInt())
		return SchemePreviewColors(
			primary = Color(primary),
			secondary = Color(secondary),
			surface = Color(surface),
			onSurface = Color(onSurface),
			tertiary = Color(ta.getColor(4, secondary)),
			surfaceHigh = Color(ta.getColor(5, surface)),
		)
	} finally {
		ta.recycle()
	}
}
