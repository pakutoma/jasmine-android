package net.pakutoma.jasmine.ime_service.input_behavior


internal data class RuntimeInputBehaviorSafetyState(
    val inputStringEmpty: Boolean,
    val tailEmpty: Boolean,
    val henkanActive: Boolean,
    val candidateHighlightActive: Boolean,
)

internal object RuntimeInputBehaviorPolicy {
    fun effective(
        baseline: ResolvedInputBehavior,
        shortcutOverride: ResolvedInputBehavior?,
        forceDirectCommit: Boolean = false,
    ): ResolvedInputBehavior {
        if (forceDirectCommit) return ResolvedInputBehavior.DIRECT_COMMIT
        return shortcutOverride ?: baseline
    }

    fun toggledOverride(current: ResolvedInputBehavior): ResolvedInputBehavior {
        return when (current) {
            ResolvedInputBehavior.DIRECT_COMMIT -> ResolvedInputBehavior.COMPOSING_TEXT
            ResolvedInputBehavior.COMPOSING_TEXT -> ResolvedInputBehavior.DIRECT_COMMIT
        }
    }

    fun canToggle(state: RuntimeInputBehaviorSafetyState): Boolean {
        return state.inputStringEmpty &&
                state.tailEmpty &&
                !state.henkanActive &&
                !state.candidateHighlightActive
    }
}
