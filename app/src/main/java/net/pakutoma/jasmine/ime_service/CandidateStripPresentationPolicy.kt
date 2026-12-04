package net.pakutoma.jasmine.ime_service

internal fun resolveCandidateStripHeightDp(
    candidateHeightDp: Int,
): Int = candidateHeightDp.coerceAtLeast(0)

internal fun resolveKeyboardWindowHeightPx(
    contentHeightPx: Int,
    systemBottomInsetPx: Int
): Int = contentHeightPx.coerceAtLeast(0) + systemBottomInsetPx.coerceAtLeast(0)

internal fun isCandidateStripActive(
    candidatesShown: Boolean,
    inputStringEmpty: Boolean
): Boolean = candidatesShown && !inputStringEmpty
