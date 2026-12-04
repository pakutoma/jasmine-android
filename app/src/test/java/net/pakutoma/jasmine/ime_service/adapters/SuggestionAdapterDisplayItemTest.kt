package net.pakutoma.jasmine.ime_service.adapters

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.ime_service.candidate.CandidateStripContent
import net.pakutoma.jasmine.ime_service.candidate.QuickActionsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SuggestionAdapterDisplayItemTest {

    @Test
    fun quickActionsShowLeftAligned() {
        val adapter = SuggestionAdapter()
        adapter.submitContent(emptyActions(incognitoVisible = true))

        assertEquals(
            listOf(SuggestionAdapter.SuggestionDisplayItemKind.QuickActionsItem),
            adapter.buildDisplayItemKindsForTesting()
        )
        adapter.release()
    }

    @Test
    fun incognitoQuickActionChangesStartAnchorSignature() {
        val adapter = SuggestionAdapter()
        adapter.submitContent(
            emptyActions(incognitoVisible = true)
        )

        assertEquals(
            SuggestionAdapter.StartAnchorSignature(
                role = SuggestionAdapter.StartAnchorRole.QuickActions,
                quickActions = SuggestionAdapter.QuickActionsVisibilitySignature(
                    incognitoVisible = false,
                )
            ),
            adapter.buildStartAnchorSignatureForTesting()
        )

        adapter.setIncognitoIcon(ColorDrawable(Color.BLACK))

        assertEquals(
            SuggestionAdapter.StartAnchorSignature(
                role = SuggestionAdapter.StartAnchorRole.QuickActions,
                quickActions = SuggestionAdapter.QuickActionsVisibilitySignature(
                    incognitoVisible = true,
                )
            ),
            adapter.buildStartAnchorSignatureForTesting()
        )
        assertTrue(adapter.isStartAnchoredContentExpected())
        adapter.release()
    }

    @Test
    fun normalCandidatesBuildCandidateItemsOnly() {
        val adapter = SuggestionAdapter()
        adapter.submitContent(
            CandidateStripContent.Candidates(
                candidates = listOf(candidate("候補1"), candidate("候補2"))
            )
        )

        assertEquals(
            listOf(
                SuggestionAdapter.SuggestionDisplayItemKind.CandidateItem,
                SuggestionAdapter.SuggestionDisplayItemKind.CandidateItem,
            ),
            adapter.buildDisplayItemKindsForTesting()
        )
        assertFalse(adapter.isStartAnchoredContentExpected())
        adapter.release()
    }

    private fun emptyActions(
        incognitoVisible: Boolean = false,
    ): CandidateStripContent.EmptyState =
        CandidateStripContent.EmptyState(
            quickActions = QuickActionsState(
                incognitoVisible = incognitoVisible,
            ),
        )

    private fun candidate(
        string: String,
        type: Byte = 1.toByte()
    ): Candidate {
        return Candidate(
            string = string,
            type = type,
            length = string.length.toUByte(),
            score = 0,
            yomi = string
        )
    }
}
