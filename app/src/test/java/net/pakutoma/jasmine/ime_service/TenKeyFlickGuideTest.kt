package net.pakutoma.jasmine.ime_service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.core.domain.state.InputMode
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.databinding.MainLayoutBinding
import net.pakutoma.jasmine.tenkey.view.FlickGuideKeyButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TenKeyFlickGuideTest {

    private fun themedContext(): Context {
        val base = ApplicationProvider.getApplicationContext<Context>()
        return ContextThemeWrapper(base, R.style.Theme_MarkdownKeyboard)
    }

    @Test
    fun japaneseFlickGuideKeepsMainTextSizeEqualToGuideOff() {
        val context = themedContext()
        val binding = MainLayoutBinding.inflate(LayoutInflater.from(context))
        val tenKey = binding.keyboardView
        tenKey.applyPalette(JasmineThemePalettePolicy.DARK)

        val key1 = tenKey.findViewById<FlickGuideKeyButton>(net.pakutoma.jasmine.tenkey.R.id.key_1)
        assertNotNull(key1)

        tenKey.setFlickGuideEnabled(
            japaneseEnabled = false,
            englishEnabled = false,
            numberEnabled = false,
        )
        val sizeOffPx = key1.textSize
        assertFalse(key1.isFlickGuideActive)

        tenKey.setFlickGuideEnabled(
            japaneseEnabled = true,
            englishEnabled = false,
            numberEnabled = false,
        )
        val sizeOnPx = key1.textSize
        assertTrue(key1.isFlickGuideActive)
        assertEquals(sizeOffPx, sizeOnPx, 0.01f)
        assertEquals("あ", key1.flickGuideModel?.center)
        assertEquals("い", key1.flickGuideModel?.left)
        assertEquals("う", key1.flickGuideModel?.top)
        assertEquals("え", key1.flickGuideModel?.right)
        assertEquals("お", key1.flickGuideModel?.bottom)

        // Verify custom onDraw executes cleanly without exceptions
        key1.layout(0, 0, 200, 160)
        val bitmap = Bitmap.createBitmap(200, 160, Bitmap.Config.ARGB_8888)
        key1.draw(Canvas(bitmap))
        bitmap.recycle()
    }

    @Test
    fun englishFlickGuideUppercasesGuideAndPreservesMainTextSizeOnShift() {
        val context = themedContext()
        val binding = MainLayoutBinding.inflate(LayoutInflater.from(context))
        val tenKey = binding.keyboardView
        tenKey.applyPalette(JasmineThemePalettePolicy.LIGHT)
        tenKey.setCurrentMode(InputMode.ModeEnglish)
        tenKey.setFlickGuideEnabled(
            japaneseEnabled = false,
            englishEnabled = true,
            numberEnabled = false,
        )

        val key2 = tenKey.findViewById<FlickGuideKeyButton>(net.pakutoma.jasmine.tenkey.R.id.key_2)
        val lowerSizePx = key2.textSize
        assertTrue(key2.isFlickGuideActive)
        assertEquals("a", key2.flickGuideModel?.center)
        assertEquals("b", key2.flickGuideModel?.left)
        assertEquals("c", key2.flickGuideModel?.top)

        // Shift ON
        tenKey.toggleEnglishShift()
        assertTrue(key2.isFlickGuideActive)
        assertEquals(lowerSizePx, key2.textSize, 0.01f)
        assertEquals("A", key2.flickGuideModel?.center)
        assertEquals("B", key2.flickGuideModel?.left)
        assertEquals("C", key2.flickGuideModel?.top)

        // CapsLock ON
        tenKey.toggleEnglishShift()
        assertTrue(key2.isFlickGuideActive)
        assertEquals(lowerSizePx, key2.textSize, 0.01f)
        assertEquals("A", key2.flickGuideModel?.center)

        // Back to lowercase
        tenKey.toggleEnglishShift()
        assertEquals("a", key2.flickGuideModel?.center)
        assertEquals("b", key2.flickGuideModel?.left)
    }

    @Test
    fun switchingFromGuideOnModeToGuideOffModeDoesNotLeaveStaleContentDescription() {
        val context = themedContext()
        val binding = MainLayoutBinding.inflate(LayoutInflater.from(context))
        val tenKey = binding.keyboardView
        tenKey.applyPalette(JasmineThemePalettePolicy.DARK)

        tenKey.setCurrentMode(InputMode.ModeJapanese)
        tenKey.setFlickGuideEnabled(
            japaneseEnabled = true,
            englishEnabled = false,
            numberEnabled = false,
        )
        val key2 = tenKey.findViewById<FlickGuideKeyButton>(net.pakutoma.jasmine.tenkey.R.id.key_2)
        assertTrue(key2.isFlickGuideActive)
        assertEquals("か", key2.text.toString())

        tenKey.setCurrentMode(InputMode.ModeEnglish)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(key2.isFlickGuideActive)
        assertEquals("a", key2.text.toString())
        assertEquals(null, key2.contentDescription)
    }
}
