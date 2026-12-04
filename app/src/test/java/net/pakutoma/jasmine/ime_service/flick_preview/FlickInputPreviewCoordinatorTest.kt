package net.pakutoma.jasmine.ime_service.flick_preview

import net.pakutoma.jasmine.core.domain.flick.FlickTextPreviewEvent
import net.pakutoma.jasmine.core.domain.flick.FlickTextSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FlickInputPreviewCoordinatorTest {
    @Test
    fun downMoveCancelOnlyChangesEditorPreview() {
        val fixture = Fixture()
        fixture.arbiter.setCanonical("か", 1)

        fixture.coordinator.onEvent(started("あ"), fixture.context(baseInput = "か"))
        fixture.coordinator.onEvent(changed("う"), fixture.context(baseInput = "か"))
        fixture.coordinator.onEvent(canceled(), fixture.context(baseInput = "か"))

        assertEquals(
            listOf("text:か:1", "text:かあ:1", "text:かう:1", "text:か:1"),
            fixture.writes,
        )
    }

    @Test
    fun matchingCommitCanConsumeExactPreviewMutation() {
        val fixture = Fixture()
        fixture.arbiter.setCanonical("あ", 1)
        fixture.coordinator.onEvent(started("あ"), fixture.context(baseInput = "あ"))
        fixture.coordinator.onEvent(commit("あ"), fixture.context(baseInput = "あ"))

        val mutation = fixture.coordinator.consumePendingCommit("あ", false)
        fixture.coordinator.onEvent(finished(), fixture.context(baseInput = "あ"))

        assertNotNull(mutation)
        assertEquals("い", mutation?.resultInput)
        assertEquals("text:い:1", fixture.writes.last())
    }

    @Test
    fun unconsumedCommitRestoresCanonicalOnFinished() {
        val fixture = Fixture()
        fixture.arbiter.setCanonical("か", 1)
        fixture.coordinator.onEvent(started("あ"), fixture.context(baseInput = "か"))
        fixture.coordinator.onEvent(commit("あ"), fixture.context(baseInput = "か"))
        fixture.coordinator.onEvent(finished(), fixture.context(baseInput = "か"))

        assertEquals("text:か:1", fixture.writes.last())
    }

    @Test
    fun staleSessionAndMismatchedCommitAreIgnored() {
        val fixture = Fixture()
        fixture.arbiter.setCanonical("か", 1)
        fixture.coordinator.onEvent(started("あ"), fixture.context(baseInput = "か"))
        fixture.coordinator.onEvent(changed("う"), fixture.context(sessionId = 2L))

        assertNull(fixture.coordinator.consumePendingCommit("別", false))
        assertEquals("text:かあ:1", fixture.writes.last())
    }

    @Test
    fun downAndMoveUsePreviewTextFactory() {
        val fixture = Fixture(
            createPreviewText = { text, tail -> "decorated[$text|$tail]" }
        )

        fixture.coordinator.onEvent(started("あ"), fixture.context())
        fixture.coordinator.onEvent(changed("う"), fixture.context())

        assertEquals(
            listOf("text:decorated[あ|]:1", "text:decorated[う|]:1"),
            fixture.writes,
        )
    }

    @Test
    fun tailIsRenderedOnDownAndMoveButExcludedFromCommittedInputMutation() {
        val fixture = Fixture(
            createPreviewText = { text, tail -> "$text$tail" }
        )
        val context = fixture.context(baseInput = "か", composingTail = "な")
        fixture.arbiter.setCanonical("かな", 1)

        fixture.coordinator.onEvent(started("あ"), context)
        fixture.coordinator.onEvent(changed("う"), context)
        fixture.coordinator.onEvent(commit("う", isFlick = true), context)
        val mutation = fixture.coordinator.consumePendingCommit("う", isFlick = true)
        fixture.coordinator.onEvent(finished(), context)

        assertEquals(
            listOf("text:かな:1", "text:かあな:1", "text:かうな:1"),
            fixture.writes,
        )
        assertEquals("かう", mutation?.resultInput)
    }

    @Test
    fun sameFieldRestartDuringPreviewRestoresCanonicalAndSurvivesGestureCancel() {
        val editor = FakeRestartingEditor()
        val arbiter = ComposingTextArbiter(
            writeComposingText = editor::setComposingText,
            finishComposingText = editor::finishComposingText,
        )
        val coordinator = FlickInputPreviewCoordinator(composingTextArbiter = arbiter)
        val session1 = Fixture().context(baseInput = "ま", sessionId = 1L)

        arbiter.setCanonical("ま", 1)
        coordinator.onEvent(started("あ"), session1)
        assertEquals("まあ", editor.text)
        assertEquals(0..2, editor.composingRange)

        // Mirror IMEService.onStartInput(attribute, restarting = true):
        // increment session ID, restore preview, reset session, then finish composing text.
        val session2 = Fixture().context(baseInput = "", sessionId = 2L)
        coordinator.cancel(restore = true)
        coordinator.resetForEditorSession()
        arbiter.finishCanonical()

        // The in-flight gesture cancels after restartInput().
        coordinator.onEvent(canceled(), session2)

        assertEquals("ま", editor.text)
        assertNull(editor.composingRange)
    }

    @Test
    fun sameFieldRestartDuringFirstCharacterPreviewClearsPreviewBeforeFinish() {
        val editor = FakeRestartingEditor()
        val arbiter = ComposingTextArbiter(
            writeComposingText = editor::setComposingText,
            finishComposingText = editor::finishComposingText,
        )
        val coordinator = FlickInputPreviewCoordinator(composingTextArbiter = arbiter)
        val session1 = Fixture().context(baseInput = "", sessionId = 1L)

        coordinator.onEvent(started("あ"), session1)
        assertEquals("あ", editor.text)
        assertEquals(0..1, editor.composingRange)

        val session2 = Fixture().context(baseInput = "", sessionId = 2L)
        coordinator.cancel(restore = true)
        coordinator.resetForEditorSession()
        arbiter.finishCanonical()
        coordinator.onEvent(canceled(), session2)

        assertEquals("", editor.text)
        assertNull(editor.composingRange)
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

    private class Fixture(
        createPreviewText: (String, String) -> CharSequence = { text, _ -> text },
    ) {
        val writes = mutableListOf<String>()
        val arbiter = ComposingTextArbiter(
            writeComposingText = { text, cursor ->
                writes += "text:$text:$cursor"
                true
            },
            finishComposingText = {
                writes += "finish"
                true
            },
        )
        val coordinator = FlickInputPreviewCoordinator(
            composingTextArbiter = arbiter,
            createPreviewText = createPreviewText,
        )

        fun context(
            baseInput: String = "",
            sessionId: Long = 1L,
            composingTail: String = "",
        ) = FlickPreviewContext(
            source = FlickPreviewSource.TENKEY,
            editorSessionId = sessionId,
            settingEnabled = true,
            surfaceEligible = true,
            inputBehaviorUsesComposingText = true,
            safeInputType = true,
            isHenkan = false,
            composingTail = composingTail,
            hasInputConnection = true,
            baseInput = baseInput,
            isFlickOnlyMode = false,
            isContinuousTapInputEnabled = false,
            lastFlickConvertedNextHiragana = false,
        )
    }

    private fun started(text: String) = FlickTextPreviewEvent.Started(
        gestureId = 1L,
        selection = FlickTextSelection(text, false),
    )

    private fun changed(text: String) = FlickTextPreviewEvent.Changed(
        gestureId = 1L,
        selection = FlickTextSelection(text, true),
    )

    private fun commit(
        text: String,
        isFlick: Boolean = false,
    ) = FlickTextPreviewEvent.CommitPending(
        gestureId = 1L,
        selection = FlickTextSelection(text, isFlick),
    )

    private fun finished() = FlickTextPreviewEvent.Finished(gestureId = 1L)
    private fun canceled() = FlickTextPreviewEvent.Canceled(gestureId = 1L)
}
