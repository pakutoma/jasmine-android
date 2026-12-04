package net.pakutoma.jasmine.core.domain.theme

import android.content.res.Configuration

/**
 * Jasmine の統一テーマパレット解決ポリシー。
 *
 * 12 キー (`:tenkey`)、123 数字・記号パネル (`:tenkey`)、記号キーボード
 * (`:symbol_keyboard`)、および候補バー (`:app`) で同一のライト/ダークパレットを共有する。
 */
data class JasmineThemePalette(
    val isDark: Boolean,
    val keyboardBackgroundColor: Int,
    val normalKeyColor: Int,
    val normalKeyPressedColor: Int,
    val specialKeyColor: Int,
    val specialKeyPressedColor: Int,
    val normalKeyTextColor: Int,
    val specialKeyTextColor: Int,
    val borderColor: Int,
    val candidateStripBackgroundColor: Int,
    val candidateTextColor: Int,
    val candidateItemBackgroundColor: Int,
    val candidateItemPressedBackgroundColor: Int,
    val symbolSelectedIconColor: Int,
)

object JasmineThemePalettePolicy {
    const val MODE_SYSTEM = "default"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"

    const val COLOR_SCHEME_JASMINE = "jasmine"
    const val COLOR_SCHEME_MONOCHROME = "monochrome"

    /**
     * Jasmine アプリアイコンのリーフグリーン (`#2D6A4F`) と白い花びら (`#FFFFFF`) に基づく
     * デフォルトのダークパレット。
     */
    val JASMINE_DARK = JasmineThemePalette(
        isDark = true,
        keyboardBackgroundColor = 0xFF0F1A15.toInt(),
        normalKeyColor = 0xFF23372E.toInt(),
        normalKeyPressedColor = 0xFF2F4A3E.toInt(),
        specialKeyColor = 0xFF182922.toInt(),
        specialKeyPressedColor = 0xFF253D32.toInt(),
        normalKeyTextColor = 0xFFFFFFFF.toInt(),
        specialKeyTextColor = 0xFFFFFFFF.toInt(),
        borderColor = 0xFF0F1A15.toInt(),
        candidateStripBackgroundColor = 0xFF14221C.toInt(),
        candidateTextColor = 0xFFFFFFFF.toInt(),
        candidateItemBackgroundColor = 0xFF1B2E26.toInt(),
        candidateItemPressedBackgroundColor = 0xFF2D6A4F.toInt(),
        symbolSelectedIconColor = 0xFF93B8A6.toInt(),
    )

    /**
     * Jasmine アプリアイコンの白い花びら (`#FFFFFF`)、花びらの陰影 (`#DCE8DA` / `#EAF2E8`)、
     * およびリーフグリーン (`#2D6A4F`) に基づくデフォルトのライトパレット。
     */
    val JASMINE_LIGHT = JasmineThemePalette(
        isDark = false,
        keyboardBackgroundColor = 0xFFD5E3D8.toInt(),
        normalKeyColor = 0xFFFFFFFF.toInt(),
        normalKeyPressedColor = 0xFFDCE8DA.toInt(),
        specialKeyColor = 0xFFEAF2E8.toInt(),
        specialKeyPressedColor = 0xFFC9DCCB.toInt(),
        normalKeyTextColor = 0xFF163326.toInt(),
        specialKeyTextColor = 0xFF163326.toInt(),
        borderColor = 0xFFD5E3D8.toInt(),
        candidateStripBackgroundColor = 0xFFF2F7F3.toInt(),
        candidateTextColor = 0xFF163326.toInt(),
        candidateItemBackgroundColor = 0xFFFFFFFF.toInt(),
        candidateItemPressedBackgroundColor = 0xFFDCE8DA.toInt(),
        symbolSelectedIconColor = 0xFF2D6A4F.toInt(),
    )

    /**
     * Material Design 3 ニュートラル（純粋無彩色・白黒）トーン階層に基づくダークパレット。
     */
    val MONOCHROME_DARK = JasmineThemePalette(
        isDark = true,
        keyboardBackgroundColor = 0xFF141414.toInt(),
        normalKeyColor = 0xFF2B2B2B.toInt(),
        normalKeyPressedColor = 0xFF3D3D3D.toInt(),
        specialKeyColor = 0xFF1F1F1F.toInt(),
        specialKeyPressedColor = 0xFF303030.toInt(),
        normalKeyTextColor = 0xFFFFFFFF.toInt(),
        specialKeyTextColor = 0xFFFFFFFF.toInt(),
        borderColor = 0xFF141414.toInt(),
        candidateStripBackgroundColor = 0xFF1B1B1B.toInt(),
        candidateTextColor = 0xFFFFFFFF.toInt(),
        candidateItemBackgroundColor = 0xFF222222.toInt(),
        candidateItemPressedBackgroundColor = 0xFF363636.toInt(),
        symbolSelectedIconColor = 0xFFA3A3A3.toInt(),
    )

    /**
     * Material Design 3 ニュートラル（純粋無彩色・白黒）トーン階層に基づくライトパレット。
     */
    val MONOCHROME_LIGHT = JasmineThemePalette(
        isDark = false,
        keyboardBackgroundColor = 0xFFDCDCDC.toInt(),
        normalKeyColor = 0xFFFFFFFF.toInt(),
        normalKeyPressedColor = 0xFFE5E5E5.toInt(),
        specialKeyColor = 0xFFEAEAEA.toInt(),
        specialKeyPressedColor = 0xFFD6D6D6.toInt(),
        normalKeyTextColor = 0xFF141414.toInt(),
        specialKeyTextColor = 0xFF141414.toInt(),
        borderColor = 0xFFDCDCDC.toInt(),
        candidateStripBackgroundColor = 0xFFF5F5F5.toInt(),
        candidateTextColor = 0xFF141414.toInt(),
        candidateItemBackgroundColor = 0xFFFFFFFF.toInt(),
        candidateItemPressedBackgroundColor = 0xFFE5E5E5.toInt(),
        symbolSelectedIconColor = 0xFF666666.toInt(),
    )

    /** デフォルト（Jasmine カラー）のダークパレット。 */
    val DARK: JasmineThemePalette = JASMINE_DARK

    /** デフォルト（Jasmine カラー）のライトパレット。 */
    val LIGHT: JasmineThemePalette = JASMINE_LIGHT

    fun normalizeMode(mode: String?): String = when (mode) {
        MODE_LIGHT -> MODE_LIGHT
        MODE_DARK -> MODE_DARK
        else -> MODE_SYSTEM
    }

    fun normalizeColorScheme(colorScheme: String?): String = when (colorScheme) {
        COLOR_SCHEME_MONOCHROME -> COLOR_SCHEME_MONOCHROME
        else -> COLOR_SCHEME_JASMINE
    }

    fun isDarkMode(themeMode: String?, currentNightMode: Int): Boolean {
        val isSystemDark =
            (currentNightMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return isDarkMode(themeMode = themeMode, isSystemDark = isSystemDark)
    }

    fun isDarkMode(themeMode: String?, isSystemDark: Boolean): Boolean = when (normalizeMode(themeMode)) {
        MODE_LIGHT -> false
        MODE_DARK -> true
        else -> isSystemDark
    }

    fun resolve(
        themeMode: String?,
        currentNightMode: Int,
        colorScheme: String? = COLOR_SCHEME_JASMINE,
    ): JasmineThemePalette = resolve(
        themeMode = themeMode,
        isSystemDark = (currentNightMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES,
        colorScheme = colorScheme,
    )

    fun resolve(
        themeMode: String?,
        isSystemDark: Boolean,
        colorScheme: String? = COLOR_SCHEME_JASMINE,
    ): JasmineThemePalette {
        val dark = isDarkMode(themeMode, isSystemDark)
        return when (normalizeColorScheme(colorScheme)) {
            COLOR_SCHEME_MONOCHROME -> if (dark) MONOCHROME_DARK else MONOCHROME_LIGHT
            else -> if (dark) JASMINE_DARK else JASMINE_LIGHT
        }
    }
}
