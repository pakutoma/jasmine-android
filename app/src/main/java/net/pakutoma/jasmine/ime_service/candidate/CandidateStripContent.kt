package net.pakutoma.jasmine.ime_service.candidate

import net.pakutoma.jasmine.converter.candidate.Candidate

sealed interface CandidateStripContent {
    data class Candidates(
        val candidates: List<Candidate>,
    ) : CandidateStripContent

    data class EmptyState(
        val quickActions: QuickActionsState,
    ) : CandidateStripContent

    data object Empty : CandidateStripContent
}

data class QuickActionsState(
    val incognitoVisible: Boolean,
) {
    val hasAnyAction: Boolean
        get() = incognitoVisible
}
