package org.koitharu.kotatsu.core.prefs

import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import com.google.android.material.color.DynamicColors
import org.koitharu.kotatsu.R

@Keep
enum class ColorScheme(
	@StyleRes val styleResId: Int,
	@StringRes val titleResId: Int,
	@StyleRes val splashThemeResId: Int,
) {

	DEFAULT(R.style.ThemeOverlay_Kotatsu_Totoro, R.string.theme_name_totoro, R.style.Theme_Kotatsu_Splash_Totoro),
	EXPRESSIVE(R.style.ThemeOverlay_Kotatsu_Expressive, R.string.theme_name_expressive, R.style.Theme_Kotatsu_Splash_Expressive),
	MIKU(R.style.ThemeOverlay_Kotatsu_Miku, R.string.theme_name_miku, R.style.Theme_Kotatsu_Splash_Miku),
	RENA(R.style.ThemeOverlay_Kotatsu_Asuka, R.string.theme_name_asuka, R.style.Theme_Kotatsu_Splash_Asuka),
	FROG(R.style.ThemeOverlay_Kotatsu_Mion, R.string.theme_name_mion, R.style.Theme_Kotatsu_Splash_Mion),
	BLUEBERRY(R.style.ThemeOverlay_Kotatsu_Rikka, R.string.theme_name_rikka, R.style.Theme_Kotatsu_Splash_Rikka),
	SAKURA(R.style.ThemeOverlay_Kotatsu_Sakura, R.string.theme_name_sakura, R.style.Theme_Kotatsu_Splash_Sakura),
	MAMIMI(R.style.ThemeOverlay_Kotatsu_Mamimi, R.string.theme_name_mamimi, R.style.Theme_Kotatsu_Splash_Mamimi),
	KANADE(R.style.ThemeOverlay_Kotatsu_Kanade, R.string.theme_name_kanade, R.style.Theme_Kotatsu_Splash_Kanade),
	ITSUKA(R.style.ThemeOverlay_Kotatsu_Itsuka, R.string.theme_name_itsuka, R.style.Theme_Kotatsu_Splash_Itsuka),
	SHANA(R.style.ThemeOverlay_Kotatsu_Shana, R.string.theme_name_shana, R.style.Theme_Kotatsu_Splash_Shana),
	LIME(R.style.ThemeOverlay_Kotatsu_Lime, R.string.theme_name_lime, R.style.Theme_Kotatsu_Splash_Lime),
	AMBER(R.style.ThemeOverlay_Kotatsu_Amber, R.string.theme_name_amber, R.style.Theme_Kotatsu_Splash_Amber),
	SKY(R.style.ThemeOverlay_Kotatsu_Sky, R.string.theme_name_sky, R.style.Theme_Kotatsu_Splash_Sky),
	ERZA(R.style.ThemeOverlay_Kotatsu_Erza, R.string.theme_name_erza, R.style.Theme_Kotatsu_Splash_Erza),
	RC21_WASHI(R.style.ThemeOverlay_Kotatsu_Rc21Washi, R.string.rc21_theme_washi, R.style.Theme_Kotatsu_Splash_Amber),
	RC21_MATCHA(R.style.ThemeOverlay_Kotatsu_Rc21Matcha, R.string.rc21_theme_matcha, R.style.Theme_Kotatsu_Splash_Mion),
	RC21_INK(R.style.ThemeOverlay_Kotatsu_Rc21Ink, R.string.rc21_theme_ink, R.style.Theme_Kotatsu_Splash_Rikka),

	RC22_HUE_000(R.style.ThemeOverlay_Kotatsu_Rc22Hue000, R.string.rc22_hue_000, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_015(R.style.ThemeOverlay_Kotatsu_Rc22Hue015, R.string.rc22_hue_015, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_030(R.style.ThemeOverlay_Kotatsu_Rc22Hue030, R.string.rc22_hue_030, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_045(R.style.ThemeOverlay_Kotatsu_Rc22Hue045, R.string.rc22_hue_045, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_060(R.style.ThemeOverlay_Kotatsu_Rc22Hue060, R.string.rc22_hue_060, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_075(R.style.ThemeOverlay_Kotatsu_Rc22Hue075, R.string.rc22_hue_075, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_090(R.style.ThemeOverlay_Kotatsu_Rc22Hue090, R.string.rc22_hue_090, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_105(R.style.ThemeOverlay_Kotatsu_Rc22Hue105, R.string.rc22_hue_105, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_120(R.style.ThemeOverlay_Kotatsu_Rc22Hue120, R.string.rc22_hue_120, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_135(R.style.ThemeOverlay_Kotatsu_Rc22Hue135, R.string.rc22_hue_135, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_150(R.style.ThemeOverlay_Kotatsu_Rc22Hue150, R.string.rc22_hue_150, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_165(R.style.ThemeOverlay_Kotatsu_Rc22Hue165, R.string.rc22_hue_165, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_180(R.style.ThemeOverlay_Kotatsu_Rc22Hue180, R.string.rc22_hue_180, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_195(R.style.ThemeOverlay_Kotatsu_Rc22Hue195, R.string.rc22_hue_195, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_210(R.style.ThemeOverlay_Kotatsu_Rc22Hue210, R.string.rc22_hue_210, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_225(R.style.ThemeOverlay_Kotatsu_Rc22Hue225, R.string.rc22_hue_225, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_240(R.style.ThemeOverlay_Kotatsu_Rc22Hue240, R.string.rc22_hue_240, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_255(R.style.ThemeOverlay_Kotatsu_Rc22Hue255, R.string.rc22_hue_255, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_270(R.style.ThemeOverlay_Kotatsu_Rc22Hue270, R.string.rc22_hue_270, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_285(R.style.ThemeOverlay_Kotatsu_Rc22Hue285, R.string.rc22_hue_285, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_300(R.style.ThemeOverlay_Kotatsu_Rc22Hue300, R.string.rc22_hue_300, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_315(R.style.ThemeOverlay_Kotatsu_Rc22Hue315, R.string.rc22_hue_315, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_330(R.style.ThemeOverlay_Kotatsu_Rc22Hue330, R.string.rc22_hue_330, R.style.Theme_Kotatsu_Splash_Totoro),
	RC22_HUE_345(R.style.ThemeOverlay_Kotatsu_Rc22Hue345, R.string.rc22_hue_345, R.style.Theme_Kotatsu_Splash_Totoro),
	;

	val customHue: Int?
		get() = if (name.startsWith("RC22_HUE_")) name.removePrefix("RC22_HUE_").toIntOrNull() else null

	companion object {

		val default: ColorScheme
			get() = if (DynamicColors.isDynamicColorAvailable()) {
				EXPRESSIVE
			} else {
				DEFAULT
			}

		fun forCustomHue(hue: Int): ColorScheme {
			val normalized = ((hue % 360) + 360) % 360
			val snapped = ((normalized + 7) / 15 * 15) % 360
			return entries.first { it.customHue == snapped }
		}

		fun getAvailableList(): List<ColorScheme> {
			val list = ColorScheme.entries.toMutableList()
			if (!DynamicColors.isDynamicColorAvailable()) {
				list.remove(EXPRESSIVE)
			}
			return list
		}
	}
}
