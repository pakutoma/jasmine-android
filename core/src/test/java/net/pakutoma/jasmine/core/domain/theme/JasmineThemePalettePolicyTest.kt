package net.pakutoma.jasmine.core.domain.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JasmineThemePalettePolicyTest {

    @Test
    fun normalizeModeMapsLegacyCustomAndUnknownToSystemDefault() {
        assertEquals(JasmineThemePalettePolicy.MODE_SYSTEM, JasmineThemePalettePolicy.normalizeMode(null))
        assertEquals(JasmineThemePalettePolicy.MODE_SYSTEM, JasmineThemePalettePolicy.normalizeMode("default"))
        assertEquals(JasmineThemePalettePolicy.MODE_SYSTEM, JasmineThemePalettePolicy.normalizeMode("custom"))
        assertEquals(JasmineThemePalettePolicy.MODE_LIGHT, JasmineThemePalettePolicy.normalizeMode("light"))
        assertEquals(JasmineThemePalettePolicy.MODE_DARK, JasmineThemePalettePolicy.normalizeMode("dark"))
    }

    @Test
    fun normalizeColorSchemeDefaultsToJasmineAndAcceptsMonochrome() {
        assertEquals(
            JasmineThemePalettePolicy.COLOR_SCHEME_JASMINE,
            JasmineThemePalettePolicy.normalizeColorScheme(null),
        )
        assertEquals(
            JasmineThemePalettePolicy.COLOR_SCHEME_JASMINE,
            JasmineThemePalettePolicy.normalizeColorScheme("jasmine"),
        )
        assertEquals(
            JasmineThemePalettePolicy.COLOR_SCHEME_JASMINE,
            JasmineThemePalettePolicy.normalizeColorScheme("unknown"),
        )
        assertEquals(
            JasmineThemePalettePolicy.COLOR_SCHEME_MONOCHROME,
            JasmineThemePalettePolicy.normalizeColorScheme("monochrome"),
        )
    }

    @Test
    fun resolveHonorsExplicitLightDarkSystemFallbackAndColorScheme() {
        assertFalse(JasmineThemePalettePolicy.resolve("light", isSystemDark = true).isDark)
        assertTrue(JasmineThemePalettePolicy.resolve("dark", isSystemDark = false).isDark)
        assertTrue(JasmineThemePalettePolicy.resolve("default", isSystemDark = true).isDark)
        assertFalse(JasmineThemePalettePolicy.resolve("default", isSystemDark = false).isDark)

        // Default color scheme is Jasmine icon-derived light/dark
        assertEquals(
            JasmineThemePalettePolicy.JASMINE_LIGHT,
            JasmineThemePalettePolicy.resolve("light", isSystemDark = true),
        )
        assertEquals(
            JasmineThemePalettePolicy.JASMINE_DARK,
            JasmineThemePalettePolicy.resolve("dark", isSystemDark = false),
        )
        assertEquals(JasmineThemePalettePolicy.JASMINE_LIGHT, JasmineThemePalettePolicy.LIGHT)
        assertEquals(JasmineThemePalettePolicy.JASMINE_DARK, JasmineThemePalettePolicy.DARK)

        // Monochrome color scheme resolves to pure neutral light/dark
        assertEquals(
            JasmineThemePalettePolicy.MONOCHROME_LIGHT,
            JasmineThemePalettePolicy.resolve(
                themeMode = "light",
                isSystemDark = true,
                colorScheme = JasmineThemePalettePolicy.COLOR_SCHEME_MONOCHROME,
            ),
        )
        assertEquals(
            JasmineThemePalettePolicy.MONOCHROME_DARK,
            JasmineThemePalettePolicy.resolve(
                themeMode = "dark",
                isSystemDark = false,
                colorScheme = JasmineThemePalettePolicy.COLOR_SCHEME_MONOCHROME,
            ),
        )
    }

    @Test
    fun jasminePalettesUseGreenLeafIconHue() {
        listOf(
            JasmineThemePalettePolicy.JASMINE_DARK.keyboardBackgroundColor,
            JasmineThemePalettePolicy.JASMINE_DARK.normalKeyColor,
            JasmineThemePalettePolicy.JASMINE_DARK.normalKeyPressedColor,
            JasmineThemePalettePolicy.JASMINE_DARK.specialKeyColor,
            JasmineThemePalettePolicy.JASMINE_DARK.specialKeyPressedColor,
            JasmineThemePalettePolicy.JASMINE_DARK.candidateStripBackgroundColor,
            JasmineThemePalettePolicy.JASMINE_DARK.candidateItemBackgroundColor,
            JasmineThemePalettePolicy.JASMINE_DARK.candidateItemPressedBackgroundColor,
            JasmineThemePalettePolicy.JASMINE_DARK.symbolSelectedIconColor,
            JasmineThemePalettePolicy.JASMINE_LIGHT.keyboardBackgroundColor,
            JasmineThemePalettePolicy.JASMINE_LIGHT.normalKeyPressedColor,
            JasmineThemePalettePolicy.JASMINE_LIGHT.specialKeyColor,
            JasmineThemePalettePolicy.JASMINE_LIGHT.specialKeyPressedColor,
            JasmineThemePalettePolicy.JASMINE_LIGHT.normalKeyTextColor,
            JasmineThemePalettePolicy.JASMINE_LIGHT.candidateStripBackgroundColor,
            JasmineThemePalettePolicy.JASMINE_LIGHT.symbolSelectedIconColor,
        ).forEach { argb ->
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            assertTrue(
                "Expected green-dominant Jasmine icon hue (G > R and G >= B) for 0x${argb.toUInt().toString(16)}",
                g > r && g >= b,
            )
        }
    }

    @Test
    fun monochromePalettesUsePureNeutralMonochromeTones() {
        listOf(
            JasmineThemePalettePolicy.MONOCHROME_LIGHT,
            JasmineThemePalettePolicy.MONOCHROME_DARK,
        ).forEach { palette ->
            listOf(
                palette.keyboardBackgroundColor,
                palette.normalKeyColor,
                palette.normalKeyPressedColor,
                palette.specialKeyColor,
                palette.specialKeyPressedColor,
                palette.normalKeyTextColor,
                palette.specialKeyTextColor,
                palette.borderColor,
                palette.candidateStripBackgroundColor,
                palette.candidateTextColor,
                palette.candidateItemBackgroundColor,
                palette.candidateItemPressedBackgroundColor,
                palette.symbolSelectedIconColor,
            ).forEach { argb ->
                val r = (argb ushr 16) and 0xFF
                val g = (argb ushr 8) and 0xFF
                val b = argb and 0xFF
                assertEquals("Expected neutral gray (R==G) for 0x${argb.toUInt().toString(16)}", r, g)
                assertEquals("Expected neutral gray (G==B) for 0x${argb.toUInt().toString(16)}", g, b)
            }
        }
    }
}
