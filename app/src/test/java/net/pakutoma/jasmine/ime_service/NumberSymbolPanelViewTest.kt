package net.pakutoma.jasmine.ime_service

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.tenkey.number_panel.NumberSymbolPanelSpec
import net.pakutoma.jasmine.tenkey.number_panel.NumberSymbolPanelView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NumberSymbolPanelViewTest {

    private fun themedContext(): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return ContextThemeWrapper(base, R.style.Theme_MarkdownKeyboard)
    }

    @Test
    fun panelDispatchesCharactersTogglesPagesAndSupportsDeleteLongPress() {
        val context = themedContext()
        val panel = NumberSymbolPanelView(context)
        panel.layout(0, 0, 1000, 400)

        val chars = mutableListOf<Char>()
        var deleteTapCount = 0
        val deleteRepeatTriggers = mutableListOf<Boolean>()
        var deleteRepeatEndCount = 0
        var returnCount = 0
        var spaceCount = 0
        var enterCount = 0

        panel.setListener(object : NumberSymbolPanelView.Listener {
            override fun onCharacterInput(char: Char) { chars += char }
            override fun onDelete() { deleteTapCount += 1 }
            override fun onDeleteRepeat(isFirstTrigger: Boolean) { deleteRepeatTriggers += isFirstTrigger }
            override fun onDeleteRepeatEnd() { deleteRepeatEndCount += 1 }
            override fun onSpace() { spaceCount += 1 }
            override fun onEnter() { enterCount += 1 }
            override fun onReturnToTenKey() { returnCount += 1 }
        })

        // Tap '1', '@', and bottom-row ',' on page 1
        tapView(findByContentDescription(panel, "1"))
        tapView(findByContentDescription(panel, "@"))
        tapView(findByContentDescription(panel, ","))
        assertEquals(listOf('1', '@', ','), chars)

        // Toggle to page 2 via bottom-left "~^¥"
        assertEquals(NumberSymbolPanelSpec.Page.Number, panel.page)
        tapView(findByContentDescription(panel, "~^¥"))
        assertEquals(NumberSymbolPanelSpec.Page.Symbol, panel.page)
        tapView(findByContentDescription(panel, "~"))
        tapView(findByContentDescription(panel, "?"))
        assertEquals(listOf('1', '@', ',', '~', '?'), chars)

        // Return / space / enter
        tapView(findByContentDescription(panel, "あA"))
        tapView(findByContentDescription(panel, "space"))
        tapView(findByContentDescription(panel, "enter"))
        assertEquals(1, returnCount)
        assertEquals(1, spaceCount)
        assertEquals(1, enterCount)

        // Delete tap and long-press repeat
        val deleteKey = findByContentDescription(panel, "delete")
        tapView(deleteKey)
        assertEquals(1, deleteTapCount)
        assertTrue(deleteRepeatTriggers.isEmpty())
        assertEquals(0, deleteRepeatEndCount)

        val downTime = SystemClock.uptimeMillis()
        deleteKey.dispatchTouchEvent(
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        )
        val timeout = ViewConfiguration.getLongPressTimeout().toLong()
        shadowOf(Looper.getMainLooper()).idleFor(timeout + 150L, TimeUnit.MILLISECONDS)
        val countBeforeUp = deleteRepeatTriggers.size
        assertTrue("Expected repeated delete calls, got $countBeforeUp", countBeforeUp >= 3)
        assertEquals(true, deleteRepeatTriggers.first())
        assertTrue(deleteRepeatTriggers.drop(1).all { !it })
        assertEquals(0, deleteRepeatEndCount)

        deleteKey.dispatchTouchEvent(
            MotionEvent.obtain(downTime, downTime + timeout + 160L, MotionEvent.ACTION_UP, 10f, 10f, 0)
        )
        assertEquals(1, deleteTapCount)
        assertEquals(countBeforeUp, deleteRepeatTriggers.size)
        assertEquals(1, deleteRepeatEndCount)
    }

    @Test
    fun panelAppliesUnifiedLightAndDarkPalettes() {
        val context = themedContext()
        val panel = NumberSymbolPanelView(context)

        panel.applyPalette(JasmineThemePalettePolicy.LIGHT)
        assertEquals(
            JasmineThemePalettePolicy.LIGHT.keyboardBackgroundColor,
            (panel.background as ColorDrawable).color,
        )

        panel.applyPalette(JasmineThemePalettePolicy.DARK)
        assertEquals(
            JasmineThemePalettePolicy.DARK.keyboardBackgroundColor,
            (panel.background as ColorDrawable).color,
        )
    }

    private fun tapView(view: View) {
        view.layout(0, 0, 100, 100)
        val down = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 50f, 50f, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(down, down + 30L, MotionEvent.ACTION_UP, 50f, 50f, 0))
    }

    private fun findByContentDescription(root: View, description: String): View {
        val found = findRecursive(root, description)
        assertNotNull("Missing view with contentDescription=$description", found)
        return found!!
    }

    private fun findRecursive(view: View, description: String): View? {
        if (view.contentDescription?.toString() == description) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findRecursive(view.getChildAt(i), description)?.let { return it }
            }
        }
        return null
    }
}
