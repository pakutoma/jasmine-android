package net.pakutoma.jasmine.ime_service.candidate

import net.pakutoma.jasmine.converter.candidate.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateStripContentResolverTest {

    @Test
    fun emptyStateShowsIncognitoQuickAction_whenInputEmptyAndIncognitoVisible() {
        val state = baseState(
            inputStringEmpty = true,
            tailEmpty = true,
            incognitoVisible = true,
        )
        val emptyState = CandidateStripContentResolver.resolve(state).asEmptyState()

        assertTrue(emptyState.quickActions.incognitoVisible)
    }

    @Test
    fun emptyContentReturned_whenInputEmptyAndNoQuickActions() {
        val state = baseState(
            inputStringEmpty = true,
            tailEmpty = true,
            incognitoVisible = false,
        )
        assertEquals(CandidateStripContent.Empty, CandidateStripContentResolver.resolve(state))
    }

    @Test
    fun candidatesWinOverEmptyState() {
        val state = baseState(
            candidates = listOf(candidate("候補")),
            inputStringEmpty = true,
            tailEmpty = true,
            incognitoVisible = true,
        )
        val content = CandidateStripContentResolver.resolve(state)

        assertTrue(content is CandidateStripContent.Candidates)
    }

    @Test
    fun emptyContentReturned_whenSymbolKeyboardShown() {
        val state = baseState(
            inputStringEmpty = true,
            tailEmpty = true,
            symbolKeyboardShown = true,
            incognitoVisible = true,
        )
        assertEquals(CandidateStripContent.Empty, CandidateStripContentResolver.resolve(state))
    }

    private fun baseState(
        candidates: List<Candidate> = emptyList(),
        inputStringEmpty: Boolean = false,
        tailEmpty: Boolean = true,
        candidatesShown: Boolean = false,
        symbolKeyboardShown: Boolean = false,
        incognitoVisible: Boolean = false,
    ): CandidateStripInputState =
        CandidateStripInputState(
            candidates = candidates,
            inputStringEmpty = inputStringEmpty,
            tailEmpty = tailEmpty,
            candidatesShown = candidatesShown,
            symbolKeyboardShown = symbolKeyboardShown,
            incognitoVisible = incognitoVisible,
        )

    private fun candidate(text: String): Candidate =
        Candidate(
            string = text,
            type = 1.toByte(),
            length = text.length.toUByte(),
            score = 0,
            yomi = text
        )

    private fun CandidateStripContent.asEmptyState(): CandidateStripContent.EmptyState =
        this as? CandidateStripContent.EmptyState
            ?: throw AssertionError("Expected EmptyState but was $this")
}
