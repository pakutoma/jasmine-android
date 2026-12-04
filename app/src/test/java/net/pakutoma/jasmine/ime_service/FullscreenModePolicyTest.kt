package net.pakutoma.jasmine.ime_service

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FullscreenModePolicyTest {

    @Test
    fun usesFullscreenWhenFrameworkRequestsIt() {
        assertTrue(
            FullscreenModePolicy.shouldUseFullscreenMode(
                frameworkRequestsFullscreen = true,
                imeOptions = 0,
            )
        )
    }

    @Test
    fun rejectsFullscreenWhenFrameworkDoesNotRequestIt() {
        assertFalse(
            FullscreenModePolicy.shouldUseFullscreenMode(
                frameworkRequestsFullscreen = false,
                imeOptions = 0,
            )
        )
    }

    @Test
    fun rejectsFullscreenWhenEditorDisablesExtractUi() {
        assertFalse(
            FullscreenModePolicy.shouldUseFullscreenMode(
                frameworkRequestsFullscreen = true,
                imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI,
            )
        )
    }

    @Test
    fun rejectsFullscreenWhenEditorDisablesFullscreen() {
        assertFalse(
            FullscreenModePolicy.shouldUseFullscreenMode(
                frameworkRequestsFullscreen = true,
                imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN,
            )
        )
    }
}
