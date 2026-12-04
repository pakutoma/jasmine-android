package net.pakutoma.jasmine.physical_keyboard.shortcut

import androidx.recyclerview.widget.RecyclerView

data class FloatingCandidateConversionState(
    val inputString: String,
    val isHenkan: Boolean,
    val stringInTail: String,
    val currentHighlightIndex: Int,
    val hasConversionSuggestions: Boolean
)

object FloatingCandidateConversionCancelReducer {
    fun cancel(
        state: FloatingCandidateConversionState,
        insertString: String
    ): FloatingCandidateConversionState {
        return state.copy(
            inputString = insertString,
            isHenkan = false,
            stringInTail = "",
            currentHighlightIndex = RecyclerView.NO_POSITION,
            hasConversionSuggestions = false
        )
    }
}
