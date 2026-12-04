package net.pakutoma.jasmine.ime_service.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.core.data.clipboard.ClipboardItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClipboardUtilTest {

    private lateinit var context: Context
    private lateinit var clipboardManager: ClipboardManager
    private lateinit var clipboardUtil: ClipboardUtil

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardUtil = ClipboardUtil(context)
        clipboardUtil.clearClipboard()
    }

    @Test
    fun getPrimaryClipPreviewContentReturnsTextEvenWhenClipAlsoContainsImageUri() {
        val mixedClip = ClipData(
            "mixed",
            arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN, "image/png"),
            ClipData.Item("preview text", null, Uri.parse("content://example/image.png")),
        )
        clipboardManager.setPrimaryClip(mixedClip)

        val preview = clipboardUtil.getPrimaryClipPreviewContent()

        assertTrue(preview is ClipboardItem.Text)
        assertEquals("preview text", (preview as ClipboardItem.Text).text)
    }

    @Test
    fun clearClipboardClearsPrimaryClipForPreview() {
        clipboardUtil.setClipBoard("secret text", isSensitive = false)
        assertEquals(
            "secret text",
            (clipboardUtil.getPrimaryClipPreviewContent() as ClipboardItem.Text).text,
        )

        clipboardUtil.clearClipboard()

        assertEquals(ClipboardItem.Empty, clipboardUtil.getPrimaryClipPreviewContent())
    }
}
