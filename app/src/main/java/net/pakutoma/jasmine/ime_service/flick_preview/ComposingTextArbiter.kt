package net.pakutoma.jasmine.ime_service.flick_preview

internal sealed interface CanonicalComposingState {
    data class Text(
        val value: CharSequence,
        val cursorPosition: Int,
    ) : CanonicalComposingState

    data object Finished : CanonicalComposingState
}

/** Keeps transient flick previews separate from the IME's canonical composing state. */
internal class ComposingTextArbiter(
    private val writeComposingText: (CharSequence?, Int) -> Boolean,
    private val finishComposingText: () -> Boolean,
    private val copyText: (CharSequence) -> CharSequence = { it.toString() },
) {
    private var canonicalState: CanonicalComposingState = CanonicalComposingState.Finished
    private var previewVisible = false
    private var displayedComposingLength = 0

    fun setCanonical(text: CharSequence?, cursorPosition: Int): Boolean {
        val copied = copyText(text ?: "")
        canonicalState = CanonicalComposingState.Text(copied, cursorPosition)
        if (previewVisible) return true
        val written = writeComposingText(copied, cursorPosition)
        if (written) {
            displayedComposingLength = composingLengthBeforeCursor(copied, cursorPosition)
        }
        return written
    }

    fun showPreview(text: CharSequence, cursorPosition: Int): Boolean {
        val copied = copyText(text)
        val written = writeComposingText(copied, cursorPosition)
        previewVisible = written
        if (written) {
            displayedComposingLength = composingLengthBeforeCursor(copied, cursorPosition)
        }
        return written
    }

    fun suspendPreviewAndRestore(): Boolean {
        if (!previewVisible) return true
        previewVisible = false
        return restoreCanonical()
    }

    fun releasePreview(leaveDisplayedText: Boolean) {
        if (!previewVisible) return
        previewVisible = false
        if (!leaveDisplayedText) restoreCanonical()
    }

    fun cancelPreviewAndRestore(): Boolean {
        if (!previewVisible) return true
        previewVisible = false
        return restoreCanonical()
    }

    fun restoreCanonical(): Boolean {
        return when (val state = canonicalState) {
            is CanonicalComposingState.Text -> writeComposingText(
                state.value,
                state.cursorPosition,
            ).also { written ->
                if (written) {
                    displayedComposingLength =
                        composingLengthBeforeCursor(state.value, state.cursorPosition)
                }
            }

            // finishComposingText() would commit the currently displayed preview. Replacing the
            // composing region with an empty value removes it and restores the no-composition
            // state without inserting preview text into the editor.
            CanonicalComposingState.Finished -> writeComposingText("", 0).also { written ->
                if (written) {
                    displayedComposingLength = 0
                }
            }
        }
    }

    fun finishCanonical(): Boolean {
        canonicalState = CanonicalComposingState.Finished
        if (previewVisible) return true
        val finished = finishComposingText()
        if (finished) {
            displayedComposingLength = 0
        }
        return finished
    }

    fun markCanonicalFinished() {
        canonicalState = CanonicalComposingState.Finished
        if (!previewVisible) {
            displayedComposingLength = 0
        }
    }

    fun resetForEditorSession() {
        previewVisible = false
        canonicalState = CanonicalComposingState.Finished
        displayedComposingLength = 0
    }

    fun isPreviewVisible(): Boolean = previewVisible

    fun displayedComposingLengthBeforeCursor(): Int = displayedComposingLength

    private fun composingLengthBeforeCursor(text: CharSequence, cursorPosition: Int): Int {
        return if (cursorPosition > 0) text.length else 0
    }
}
