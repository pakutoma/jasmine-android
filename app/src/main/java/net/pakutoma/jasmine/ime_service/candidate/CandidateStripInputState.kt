package net.pakutoma.jasmine.ime_service.candidate

import net.pakutoma.jasmine.converter.candidate.Candidate

data class CandidateStripInputState(
    val candidates: List<Candidate>,
    val inputStringEmpty: Boolean,
    val tailEmpty: Boolean,
    val candidatesShown: Boolean,
    val symbolKeyboardShown: Boolean,
    val incognitoVisible: Boolean,
)
