package net.pakutoma.jasmine.ime_service

import net.pakutoma.jasmine.ime_service.candidate.CandidateStripContent

object CandidateStripLayoutPolicy {

    /**
     * Always reserve the candidate strip area while the main keyboard is shown so that
     * the IME window height stays constant between idle and composing states.
     */
    @Suppress("UNUSED_PARAMETER")
    fun shouldReserveSuggestionStripHeight(content: CandidateStripContent): Boolean = true
}
