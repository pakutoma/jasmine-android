package net.pakutoma.jasmine.ime_service

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.imageview.ShapeableImageView
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.symbol_keyboard.CustomSymbolKeyboardView
import net.pakutoma.jasmine.symbol_keyboard.listeners.DeleteButtonSymbolViewClickListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class KeyRepeatLongPressTest {

    private fun themedContext(): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return ContextThemeWrapper(base, R.style.Theme_MarkdownKeyboard)
    }

    @Test
    fun symbolKeyboardDeleteButtonSupportsSingleTapAndLongPressRepeat() {
        val context = themedContext()
        val view = CustomSymbolKeyboardView(context)
        val deleteButton = view.findViewById<ShapeableImageView>(
            net.pakutoma.jasmine.symbol_keyboard.R.id.symbol_keyboard_delete_key
        )
        deleteButton.layout(0, 0, 100, 100)

        var deleteCount = 0
        view.setOnDeleteButtonSymbolViewClickListener(object : DeleteButtonSymbolViewClickListener {
            override fun onClick() {
                deleteCount += 1
            }
        })

        // 1. Short tap triggers exactly once on ACTION_UP
        val downTime1 = SystemClock.uptimeMillis()
        deleteButton.dispatchTouchEvent(
            MotionEvent.obtain(downTime1, downTime1, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        )
        deleteButton.dispatchTouchEvent(
            MotionEvent.obtain(downTime1, downTime1 + 50L, MotionEvent.ACTION_UP, 50f, 50f, 0)
        )
        assertEquals(1, deleteCount)

        // 2. Long press triggers first + repeat deletes, and ACTION_UP does not fire an extra tap
        val downTime2 = SystemClock.uptimeMillis()
        deleteButton.dispatchTouchEvent(
            MotionEvent.obtain(downTime2, downTime2, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        )
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        shadowOf(Looper.getMainLooper()).idleFor(longPressTimeout + 150L, TimeUnit.MILLISECONDS)
        val countBeforeUp = deleteCount
        assertTrue("Expected repeated delete events during long press, got $countBeforeUp", countBeforeUp >= 4)

        deleteButton.dispatchTouchEvent(
            MotionEvent.obtain(
                downTime2,
                downTime2 + longPressTimeout + 160L,
                MotionEvent.ACTION_UP,
                50f,
                50f,
                0
            )
        )
        assertEquals(countBeforeUp, deleteCount)

        // 3. No further repeats after release
        shadowOf(Looper.getMainLooper()).idleFor(300L, TimeUnit.MILLISECONDS)
        assertEquals(countBeforeUp, deleteCount)

        view.release()
    }
}
