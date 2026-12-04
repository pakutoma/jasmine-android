package net.pakutoma.jasmine.ime_service

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.widget.AppCompatImageButton
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.listener.FlickListener
import net.pakutoma.jasmine.core.domain.state.GestureType
import net.pakutoma.jasmine.core.domain.state.InputMode
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.databinding.MainLayoutBinding
import net.pakutoma.jasmine.tenkey.TenKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import net.pakutoma.jasmine.tenkey.R as TenKeyR

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TenKeyNumberOnlyModeTest {

    private fun inflateAndLayoutTenKey(width: Int = 1080, height: Int = 660): TenKey {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val themed = ContextThemeWrapper(activity, R.style.Theme_MarkdownKeyboard)
        val binding = MainLayoutBinding.inflate(LayoutInflater.from(themed))
        activity.setContentView(binding.root)
        val tenKey = binding.keyboardView
        tenKey.visibility = View.VISIBLE
        tenKey.applyPalette(JasmineThemePalettePolicy.DARK)
        tenKey.setUseThreeStateKeyboard(false)
        tenKey.setUseQwertyNumberWhenThreeStateOff(true)
        layoutTenKey(tenKey, width, height)
        return tenKey
    }

    private fun layoutTenKey(tenKey: TenKey, width: Int = 1080, height: Int = 660) {
        tenKey.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        tenKey.layout(0, 0, width, height)
    }

    private fun boundsOf(view: View): Rect = Rect(view.left, view.top, view.right, view.bottom)

    private fun centerOnScreen(view: View): Pair<Float, Float> {
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        return (loc[0] + view.width / 2f) to (loc[1] + view.height / 2f)
    }

    private fun sendTap(tenKey: TenKey, targetView: View) {
        val (cx, cy) = centerOnScreen(targetView)
        val downTime = SystemClock.uptimeMillis()
        tenKey.onTouch(tenKey, MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, cx, cy, 0))
        tenKey.onTouch(tenKey, MotionEvent.obtain(downTime, downTime + 20L, MotionEvent.ACTION_UP, cx, cy, 0))
    }

    private fun sendFlick(tenKey: TenKey, targetView: View, dx: Float, dy: Float) {
        val (cx, cy) = centerOnScreen(targetView)
        val downTime = SystemClock.uptimeMillis()
        tenKey.onTouch(tenKey, MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, cx, cy, 0))
        tenKey.onTouch(tenKey, MotionEvent.obtain(downTime, downTime + 20L, MotionEvent.ACTION_MOVE, cx + dx, cy + dy, 0))
        tenKey.onTouch(tenKey, MotionEvent.obtain(downTime, downTime + 40L, MotionEvent.ACTION_UP, cx + dx, cy + dy, 0))
    }

    @Test
    fun numberOnlyLockPreservesFullGridSizeAndKeyRatiosWhileHidingSpecialKeys() {
        val tenKey = inflateAndLayoutTenKey()
        val trackedIds = listOf(
            TenKeyR.id.key_return,
            TenKeyR.id.key_soft_left,
            TenKeyR.id.sideKey_symbol_mode_container,
            TenKeyR.id.key_switch_key_mode,
            TenKeyR.id.key_1,
            TenKeyR.id.key_2,
            TenKeyR.id.key_3,
            TenKeyR.id.key_4,
            TenKeyR.id.key_5,
            TenKeyR.id.key_6,
            TenKeyR.id.key_7,
            TenKeyR.id.key_8,
            TenKeyR.id.key_9,
            TenKeyR.id.key_small_letter,
            TenKeyR.id.key_11,
            TenKeyR.id.key_12,
            TenKeyR.id.key_delete,
            TenKeyR.id.key_move_cursor_right,
            TenKeyR.id.key_space,
            TenKeyR.id.key_enter,
        )

        val normalBounds = trackedIds.associateWith { id -> boundsOf(tenKey.findViewById(id)) }

        tenKey.setCurrentMode(InputMode.ModeNumber)
        tenKey.setNumberOnlyLocked(true)
        shadowOf(Looper.getMainLooper()).idle()
        layoutTenKey(tenKey)

        trackedIds.forEach { id ->
            val lockedBounds = boundsOf(tenKey.findViewById(id))
            assertEquals("Key bounds changed for id=$id", normalBounds[id], lockedBounds)
        }

        val keyReturn = tenKey.findViewById<View>(TenKeyR.id.key_return)
        val key123 = tenKey.findViewById<View>(TenKeyR.id.sideKey_symbol_mode_container)
        val keyMode = tenKey.findViewById<View>(TenKeyR.id.key_switch_key_mode)

        listOf(keyReturn, key123, keyMode).forEach { view ->
            assertEquals(View.INVISIBLE, view.visibility)
            assertFalse(view.isEnabled)
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, view.importantForAccessibility)
        }

        // Restoring normal mode makes all three special keys visible and enabled again
        tenKey.setNumberOnlyLocked(false)
        tenKey.setCurrentMode(InputMode.ModeJapanese)
        shadowOf(Looper.getMainLooper()).idle()
        layoutTenKey(tenKey)

        listOf(keyReturn, key123, keyMode).forEach { view ->
            assertEquals(View.VISIBLE, view.visibility)
            assertTrue(view.isEnabled)
        }
    }

    @Test
    fun blockedSpecialKeysIgnoreTapsAndFlicksWithoutLeakingToAdjacentKeys() {
        val tenKey = inflateAndLayoutTenKey()
        tenKey.setCurrentMode(InputMode.ModeNumber)
        tenKey.setNumberOnlyLocked(true)
        shadowOf(Looper.getMainLooper()).idle()
        layoutTenKey(tenKey)

        val events = mutableListOf<Triple<GestureType, Key, Char?>>()
        var modeChangedCount = 0
        var numberPanelRequestedCount = 0

        tenKey.setOnFlickListener(object : FlickListener {
            override fun onFlick(gestureType: GestureType, key: Key, char: Char?) {
                events.add(Triple(gestureType, key, char))
            }
        })
        tenKey.setOnInputModeChangedListener { modeChangedCount++ }
        tenKey.setOnQwertyNumberModeRequestedListener { numberPanelRequestedCount++ }

        val blockedViews = listOf(
            tenKey.findViewById<View>(TenKeyR.id.key_return),
            tenKey.findViewById<View>(TenKeyR.id.sideKey_symbol_mode_container),
            tenKey.findViewById<View>(TenKeyR.id.key_switch_key_mode),
        )

        blockedViews.forEach { view ->
            sendTap(tenKey, view)
            sendFlick(tenKey, view, dx = 180f, dy = 0f)
            sendFlick(tenKey, view, dx = 0f, dy = -180f)
        }

        assertTrue("Expected zero events from blocked special keys, got $events", events.isEmpty())
        assertEquals(0, modeChangedCount)
        assertEquals(0, numberPanelRequestedCount)
        assertEquals(InputMode.ModeNumber, tenKey.currentInputMode.value)

        // Verify adjacent enabled key still works right after blocked-key touches
        sendTap(tenKey, tenKey.findViewById(TenKeyR.id.key_1))
        assertTrue(events.contains(Triple(GestureType.Tap, Key.KeyA, '1')))
    }

    @Test
    fun numberModeIsTapOnlyAndNeverEmitsFlickSymbols() {
        val tenKey = inflateAndLayoutTenKey()
        tenKey.setCurrentMode(InputMode.ModeNumber)
        tenKey.setNumberOnlyLocked(true)
        shadowOf(Looper.getMainLooper()).idle()
        layoutTenKey(tenKey)

        val emitted = mutableListOf<Triple<GestureType, Key, Char?>>()
        tenKey.setOnFlickListener(object : FlickListener {
            override fun onFlick(gestureType: GestureType, key: Key, char: Char?) {
                if (gestureType != GestureType.Down) {
                    emitted.add(Triple(gestureType, key, char))
                }
            }
        })

        val key1 = tenKey.findViewById<View>(TenKeyR.id.key_1)
        val key2 = tenKey.findViewById<View>(TenKeyR.id.key_2)
        val keyStar = tenKey.findViewById<AppCompatImageButton>(TenKeyR.id.key_small_letter)
        val keyHash = tenKey.findViewById<View>(TenKeyR.id.key_12)
        val keyEnter = tenKey.findViewById<View>(TenKeyR.id.key_enter)
        val keySpace = tenKey.findViewById<View>(TenKeyR.id.key_space)

        // Tap emits digits / * / # / side keys
        sendTap(tenKey, key1)
        sendTap(tenKey, key2)
        sendTap(tenKey, keyStar)
        sendTap(tenKey, keyHash)
        sendTap(tenKey, keySpace)
        sendTap(tenKey, keyEnter)

        assertEquals(
            listOf(
                Triple(GestureType.Tap, Key.KeyA, '1'),
                Triple(GestureType.Tap, Key.KeyKA, '2'),
                Triple(GestureType.Tap, Key.KeyDakutenSmall, '*'),
                Triple(GestureType.Tap, Key.KeyKutouten, '#'),
                Triple(GestureType.Tap, Key.SideKeySpace, null),
                Triple(GestureType.Tap, Key.SideKeyEnter, null),
            ),
            emitted,
        )

        emitted.clear()

        // Flicks in all directions emit nothing
        listOf(key1, key2, keyStar, keyHash, keySpace, keyEnter).forEach { view ->
            sendFlick(tenKey, view, dx = -200f, dy = 0f)
            sendFlick(tenKey, view, dx = 0f, dy = -200f)
            sendFlick(tenKey, view, dx = 200f, dy = 0f)
            sendFlick(tenKey, view, dx = 0f, dy = 200f)
        }

        assertTrue("Expected no flick emissions in number-only mode, got $emitted", emitted.isEmpty())
        assertNull("Expected '*' key not to revert to open-bracket drawable", keyStar.drawable)
    }
}
