package net.pakutoma.jasmine.ime_service.flick_preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposingTextArbiterTest {
    @Test
    fun canonicalWritesAreHeldWhilePreviewIsVisibleAndCancelRestoresLatest() {
        val writes = mutableListOf<String>()
        val arbiter = arbiter(writes)
        arbiter.setCanonical("か", 1)
        arbiter.showPreview("かあ", 1)

        assertTrue(arbiter.setCanonical("最新", 1))
        assertEquals(listOf("text:か:1", "text:かあ:1"), writes)

        arbiter.cancelPreviewAndRestore()
        assertEquals("text:最新:1", writes.last())
    }

    @Test
    fun suspendedPreviewRestoresCanonicalAndCanResume() {
        val writes = mutableListOf<String>()
        val arbiter = arbiter(writes)
        arbiter.setCanonical("か", 1)
        arbiter.showPreview("かあ", 1)
        arbiter.suspendPreviewAndRestore()
        arbiter.showPreview("かう", 1)

        assertEquals(
            listOf("text:か:1", "text:かあ:1", "text:か:1", "text:かう:1"),
            writes,
        )
    }

    @Test
    fun releaseKeepsPreviewDisplayed() {
        val writes = mutableListOf<String>()
        val arbiter = arbiter(writes)
        arbiter.setCanonical("か", 1)
        arbiter.showPreview("かあ", 1)

        arbiter.releasePreview(leaveDisplayedText = true)

        assertEquals("text:かあ:1", writes.last())
        assertEquals(2, writes.size)
    }

    @Test
    fun cancelFromNoCanonicalCompositionRemovesPreviewInsteadOfFinishingIt() {
        val writes = mutableListOf<String>()
        val arbiter = arbiter(writes)
        arbiter.showPreview("あ", 1)

        arbiter.cancelPreviewAndRestore()

        assertEquals(listOf("text:あ:1", "text::0"), writes)
        assertEquals(0, arbiter.displayedComposingLengthBeforeCursor())
    }

    @Test
    fun tracksDisplayedComposingLengthBeforeCursorAcrossCanonicalPreviewAndFinish() {
        val writes = mutableListOf<String>()
        val arbiter = arbiter(writes)

        assertEquals(0, arbiter.displayedComposingLengthBeforeCursor())

        arbiter.setCanonical("と", 1)
        assertEquals(1, arbiter.displayedComposingLengthBeforeCursor())

        // stringInTail を含む未確定テキスト長もそのまま反映される
        arbiter.setCanonical("きょうの", 1)
        assertEquals(4, arbiter.displayedComposingLengthBeforeCursor())

        // プレビュー表示中はプレビュー側の表示長を維持する
        arbiter.showPreview("きょうのか", 1)
        assertEquals(5, arbiter.displayedComposingLengthBeforeCursor())
        arbiter.setCanonical("今日", 1)
        assertEquals(5, arbiter.displayedComposingLengthBeforeCursor())

        // キャンセル復元で最新の canonical 長に戻る
        arbiter.cancelPreviewAndRestore()
        assertEquals(2, arbiter.displayedComposingLengthBeforeCursor())

        // プレビューを残したまま解放した場合は、その表示長を維持し次の canonical 書込で更新される
        arbiter.showPreview("今日と", 1)
        arbiter.releasePreview(leaveDisplayedText = true)
        assertEquals(3, arbiter.displayedComposingLengthBeforeCursor())
        arbiter.setCanonical("京都", 1)
        assertEquals(2, arbiter.displayedComposingLengthBeforeCursor())

        // cursorPosition <= 0 の場合はカーソル前に未確定テキストがない
        arbiter.setCanonical("と", 0)
        assertEquals(0, arbiter.displayedComposingLengthBeforeCursor())

        arbiter.setCanonical("と", 1)
        arbiter.finishCanonical()
        assertEquals(0, arbiter.displayedComposingLengthBeforeCursor())

        arbiter.setCanonical("と", 1)
        arbiter.markCanonicalFinished()
        assertEquals(0, arbiter.displayedComposingLengthBeforeCursor())

        arbiter.setCanonical("と", 1)
        arbiter.resetForEditorSession()
        assertEquals(0, arbiter.displayedComposingLengthBeforeCursor())
    }

    @Test
    fun resetForEditorSessionFollowedByFinishCanonicalClosesLeftoverEditorComposingSpan() {
        val editor = FakeRestartingEditor()
        val arbiter = ComposingTextArbiter(
            writeComposingText = editor::setComposingText,
            finishComposingText = editor::finishComposingText,
        )

        arbiter.setCanonical("ま", 1)
        assertEquals("ま", editor.text)
        assertEquals(0..1, editor.composingRange)

        // Editor calls restartInput() without clearing its composing span (e.g. Chromium WebView).
        arbiter.resetForEditorSession()
        assertTrue(arbiter.finishCanonical())
        assertEquals(null, editor.composingRange)

        arbiter.setCanonical("あ", 1)
        assertEquals("まあ", editor.text)
        assertEquals(1..2, editor.composingRange)
    }

    @Test
    fun sameFieldRestartRestoresCanonicalBeforeResetAndFinishCanonical() {
        val editor = FakeRestartingEditor()
        val arbiter = ComposingTextArbiter(
            writeComposingText = editor::setComposingText,
            finishComposingText = editor::finishComposingText,
        )
        arbiter.setCanonical("ま", 1)
        arbiter.showPreview("まあ", 1)
        assertEquals("まあ", editor.text)

        // Same-field restart (restarting == true): restore preview to canonical before resetting
        // session state and closing the editor's composing span.
        assertTrue(arbiter.cancelPreviewAndRestore())
        arbiter.resetForEditorSession()
        assertTrue(arbiter.finishCanonical())

        assertEquals("ま", editor.text)
        assertEquals(null, editor.composingRange)
    }

    @Test
    fun switchingFieldsResetsPreviewFlagWithoutWritingPreviousCanonicalToNewEditor() {
        val oldEditorWrites = mutableListOf<String>()
        val newEditorWrites = mutableListOf<String>()
        var activeWrites = oldEditorWrites
        val arbiter = ComposingTextArbiter(
            writeComposingText = { text, cursor ->
                activeWrites += "text:$text:$cursor"
                true
            },
            finishComposingText = {
                activeWrites += "finish"
                true
            },
        )
        arbiter.setCanonical("ま", 1)
        arbiter.showPreview("まあ", 1)

        // Focus moved to a different field (restarting == false): do not write the previous
        // field's canonical text into the new editor, only clear session state and finish.
        activeWrites = newEditorWrites
        arbiter.resetForEditorSession()
        assertTrue(arbiter.finishCanonical())

        assertEquals(listOf("text:ま:1", "text:まあ:1"), oldEditorWrites)
        assertEquals(listOf("finish"), newEditorWrites)
    }

    private class FakeRestartingEditor {
        private val buffer = StringBuilder()
        var composingRange: IntRange? = null
            private set

        val text: String
            get() = buffer.toString()

        fun setComposingText(text: CharSequence?, cursorPosition: Int): Boolean {
            val replacement = text?.toString().orEmpty()
            val range = composingRange
            val start = if (range != null) {
                buffer.replace(range.first, range.last, replacement)
                range.first
            } else {
                val pos = buffer.length
                buffer.append(replacement)
                pos
            }
            composingRange = if (replacement.isEmpty()) null else start..(start + replacement.length)
            return true
        }

        fun finishComposingText(): Boolean {
            composingRange = null
            return true
        }
    }

    private fun arbiter(writes: MutableList<String>) = ComposingTextArbiter(
        writeComposingText = { text, cursor ->
            writes += "text:$text:$cursor"
            true
        },
        finishComposingText = {
            writes += "finish"
            true
        },
    )
}
