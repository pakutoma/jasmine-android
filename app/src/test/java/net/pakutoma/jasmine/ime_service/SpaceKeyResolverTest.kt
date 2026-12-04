package net.pakutoma.jasmine.ime_service

import net.pakutoma.jasmine.core.domain.state.InputMode
import org.junit.Assert.assertEquals
import org.junit.Test

class SpaceKeyResolverTest {

    @Test
    fun japaneseFlickUsesHalfWidthSpace() {
        val space = resolveEmptySpaceForCurrentMode(
            isFlick = true,
            currentInputMode = InputMode.ModeJapanese
        )

        assertEquals(" ", space)
    }

    @Test
    fun japaneseTapUsesFullWidthSpace() {
        val space = resolveEmptySpaceForCurrentMode(
            isFlick = false,
            currentInputMode = InputMode.ModeJapanese
        )

        assertEquals("　", space)
    }

    @Test
    fun englishAndNumberUseHalfWidthSpace() {
        listOf(InputMode.ModeEnglish, InputMode.ModeNumber).forEach { inputMode ->
            val space = resolveEmptySpaceForCurrentMode(
                isFlick = false,
                currentInputMode = inputMode
            )

            assertEquals(" ", space)
        }
    }
}
