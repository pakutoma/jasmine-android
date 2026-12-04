package net.pakutoma.jasmine.ime_service

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.ContextThemeWrapper
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.tabs.TabLayout
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.symbol_keyboard.CustomSymbolKeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SymbolKeyboardThemeAndLayoutTest {

    private fun themedContext(): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return ContextThemeWrapper(base, R.style.Theme_MarkdownKeyboard)
    }

    @Test
    fun symbolKeyboardAppliesFlatLightAndDarkPalettes() {
        val context = themedContext()
        val view = CustomSymbolKeyboardView(context)
        val recycler = view.findViewById<RecyclerView>(
            net.pakutoma.jasmine.symbol_keyboard.R.id.symbol_candidate_recycler_view
        )
        val returnButton = view.findViewById<TextView>(
            net.pakutoma.jasmine.symbol_keyboard.R.id.return_jp_keyboard_button
        )
        val deleteButton = view.findViewById<ShapeableImageView>(
            net.pakutoma.jasmine.symbol_keyboard.R.id.symbol_keyboard_delete_key
        )
        val modeTab = view.findViewById<TabLayout>(
            net.pakutoma.jasmine.symbol_keyboard.R.id.mode_tab_layout
        )

        assertEquals("あA", returnButton.text.toString())

        view.setSymbolLists(
            emojiList = emptyList(),
            emoticons = emptyList(),
            symbols = emptyList(),
            symbolsHistory = emptyList(),
        )
        assertEquals(3, modeTab.tabCount)
        val emoticonTabText = modeTab.getTabAt(1)?.customView as? TextView
        assertEquals("^_^", emoticonTabText?.text?.toString())

        view.applyPalette(JasmineThemePalettePolicy.LIGHT)
        assertEquals(
            JasmineThemePalettePolicy.LIGHT.specialKeyTextColor,
            returnButton.currentTextColor
        )
        assertEquals(
            JasmineThemePalettePolicy.LIGHT.keyboardBackgroundColor,
            (view.background as ColorDrawable).color
        )
        assertEquals(
            JasmineThemePalettePolicy.LIGHT.normalKeyColor,
            (recycler.background as ColorDrawable).color
        )
        assertFlatStateListDrawable(returnButton.background)
        assertFlatStateListDrawable(deleteButton.background)

        view.applyPalette(JasmineThemePalettePolicy.DARK)
        assertEquals(
            JasmineThemePalettePolicy.DARK.keyboardBackgroundColor,
            (view.background as ColorDrawable).color
        )
        assertEquals(
            JasmineThemePalettePolicy.DARK.normalKeyColor,
            (recycler.background as ColorDrawable).color
        )
    }

    private fun assertFlatStateListDrawable(drawable: android.graphics.drawable.Drawable?) {
        assertTrue("Expected StateListDrawable for flat button", drawable is StateListDrawable)
        val current = (drawable as StateListDrawable).current
        assertTrue("Expected flat GradientDrawable without neumorphism layers", current is GradientDrawable)
        assertEquals(0f, (current as GradientDrawable).cornerRadius, 0.01f)
    }
}
