package net.pakutoma.jasmine.ime_service

import net.pakutoma.jasmine.ime_service.candidate.CandidateStripContent
import net.pakutoma.jasmine.ime_service.candidate.QuickActionsState
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateStripLayoutPolicyTest {

    @Test
    fun emptyStateWithQuickActionsReservesStripHeight() {
        assertTrue(
            CandidateStripLayoutPolicy.shouldReserveSuggestionStripHeight(
                CandidateStripContent.EmptyState(
                    quickActions = QuickActionsState(
                        incognitoVisible = true,
                    ),
                )
            )
        )
    }

    @Test
    fun emptyContentStillReservesStripHeightForFixedImeHeight() {
        assertTrue(
            CandidateStripLayoutPolicy.shouldReserveSuggestionStripHeight(
                CandidateStripContent.Empty
            )
        )
    }
}
