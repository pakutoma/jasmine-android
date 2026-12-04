package net.pakutoma.jasmine.ime_service.candidate

object CandidateStripContentResolver {

    fun resolve(state: CandidateStripInputState): CandidateStripContent {
        if (state.candidates.isNotEmpty()) {
            return CandidateStripContent.Candidates(
                candidates = state.candidates
            )
        }
        val quickActions = resolveQuickActions(state)
        if (quickActions.hasAnyAction) {
            return CandidateStripContent.EmptyState(
                quickActions = quickActions,
            )
        }
        return CandidateStripContent.Empty
    }

    private fun resolveQuickActions(state: CandidateStripInputState): QuickActionsState {
        val canShowQuickActions =
            !state.symbolKeyboardShown &&
                state.inputStringEmpty &&
                state.tailEmpty &&
                !state.candidatesShown
        return QuickActionsState(
            incognitoVisible = canShowQuickActions && state.incognitoVisible,
        )
    }
}
