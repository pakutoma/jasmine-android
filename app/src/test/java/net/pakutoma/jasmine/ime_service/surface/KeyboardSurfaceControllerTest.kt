package net.pakutoma.jasmine.ime_service.surface

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.databinding.MainLayoutBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeyboardSurfaceControllerTest {

    private fun themedContext(): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return ContextThemeWrapper(base, R.style.Theme_MarkdownKeyboard)
    }

    @Test
    fun keyboardWindowHeightRemainsConstantAcrossIdleExpandedAndSymbolStates() {
        val context = themedContext()
        val binding = MainLayoutBinding.inflate(LayoutInflater.from(context))
        binding.root.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
        )
        val controller = KeyboardSurfaceController(
            context = context,
            onCollapseExpandedCandidates = {},
        )

        val palette = JasmineThemePalettePolicy.DARK
        val bottomInset = 48

        controller.updateKeyboardLayout(
            mainView = binding,
            palette = palette,
            isSymbol = false,
            candidateListExpanded = false,
            candidateHeightDp = 46,
            systemBottomInsetPx = bottomInset,
            orientation = Configuration.ORIENTATION_PORTRAIT,
            arrowDropUpDrawable = null,
        )
        val idleHeight = binding.root.layoutParams.height
        assertTrue(binding.suggestionViewParent.isVisible)
        assertEquals(bottomInset, binding.root.paddingBottom)

        controller.updateKeyboardLayout(
            mainView = binding,
            palette = palette,
            isSymbol = false,
            candidateListExpanded = true,
            candidateHeightDp = 46,
            systemBottomInsetPx = bottomInset,
            orientation = Configuration.ORIENTATION_PORTRAIT,
            arrowDropUpDrawable = null,
        )
        val expandedHeight = binding.root.layoutParams.height
        assertFalse(binding.suggestionViewParent.isVisible)
        assertEquals(idleHeight, expandedHeight)

        controller.updateKeyboardLayout(
            mainView = binding,
            palette = palette,
            isSymbol = true,
            candidateListExpanded = false,
            candidateHeightDp = 46,
            systemBottomInsetPx = bottomInset,
            orientation = Configuration.ORIENTATION_PORTRAIT,
            arrowDropUpDrawable = null,
        )
        val symbolHeight = binding.root.layoutParams.height
        assertFalse(binding.suggestionViewParent.isVisible)
        assertEquals(idleHeight, symbolHeight)
        assertEquals(idleHeight - bottomInset, binding.keyboardSymbolView.layoutParams.height)

        controller.release()
    }

    @Test
    fun applyPalettePropagatesPaletteToAllSurfaces() {
        val context = themedContext()
        val binding = MainLayoutBinding.inflate(LayoutInflater.from(context))
        val controller = KeyboardSurfaceController(
            context = context,
            onCollapseExpandedCandidates = {},
        )

        controller.applyPalette(binding, JasmineThemePalettePolicy.LIGHT)
        assertEquals(
            JasmineThemePalettePolicy.LIGHT.keyboardBackgroundColor,
            (binding.keyboardView.background as ColorDrawable).color,
        )
        assertEquals(
            JasmineThemePalettePolicy.LIGHT.keyboardBackgroundColor,
            (binding.numberSymbolPanel.background as ColorDrawable).color,
        )
        assertEquals(
            JasmineThemePalettePolicy.LIGHT.keyboardBackgroundColor,
            (binding.keyboardSymbolView.background as ColorDrawable).color,
        )
        assertEquals(
            JasmineThemePalettePolicy.LIGHT.candidateStripBackgroundColor,
            (binding.suggestionViewParent.background as ColorDrawable).color,
        )

        controller.applyPalette(binding, JasmineThemePalettePolicy.DARK)
        assertEquals(
            JasmineThemePalettePolicy.DARK.keyboardBackgroundColor,
            (binding.keyboardView.background as ColorDrawable).color,
        )
        assertEquals(
            JasmineThemePalettePolicy.DARK.keyboardBackgroundColor,
            (binding.numberSymbolPanel.background as ColorDrawable).color,
        )
        assertEquals(
            JasmineThemePalettePolicy.DARK.keyboardBackgroundColor,
            (binding.keyboardSymbolView.background as ColorDrawable).color,
        )
        assertEquals(
            JasmineThemePalettePolicy.DARK.candidateStripBackgroundColor,
            (binding.suggestionViewParent.background as ColorDrawable).color,
        )

        controller.hideAllKeyboards(binding)
        assertFalse(binding.keyboardView.isVisible)
        assertFalse(binding.numberSymbolPanel.isVisible)
        assertFalse(binding.keyboardSymbolView.isVisible)
        assertFalse(binding.candidatesRowView.isVisible)

        controller.release()
    }
}
