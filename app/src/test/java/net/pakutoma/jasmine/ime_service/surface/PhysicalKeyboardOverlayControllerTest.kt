package net.pakutoma.jasmine.ime_service.surface

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhysicalKeyboardOverlayControllerTest {

    private fun themedContext(): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return ContextThemeWrapper(base, R.style.Theme_MarkdownKeyboard)
    }

    @Test
    fun popupWindowGuardsRejectInactiveOrDetachedAnchors() {
        val context = themedContext()
        val controller = PhysicalKeyboardOverlayController(pageSize = 9)
        controller.initViews(
            themedContext = context,
            onDockClick = {},
            onIconClick = {},
        )
        controller.ensurePopupWindows(
            layoutInflater = LayoutInflater.from(context),
            context = context,
        )

        assertTrue(controller.isCandidateWindowCreated())
        val detachedAnchor = View(context)
        assertFalse(controller.canShowPopupWindow(detachedAnchor, isInputViewActive = false))
        assertFalse(controller.canShowPopupWindow(detachedAnchor, isInputViewActive = true))
        assertFalse(controller.canShowPopupWindow(null, isInputViewActive = true))

        assertFalse(
            controller.showDockIfNeeded(
                anchorView = detachedAnchor,
                isInputViewActive = true,
            )
        )
        assertFalse(
            controller.showModeSwitchBubble(
                anchorView = detachedAnchor,
                text = "A",
                x = 10,
                y = 20,
                isInputViewActive = true,
            )
        )

        controller.release()
        assertFalse(controller.isCandidateWindowCreated())
    }
}
