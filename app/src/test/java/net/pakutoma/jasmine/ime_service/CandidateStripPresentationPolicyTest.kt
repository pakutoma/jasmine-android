package net.pakutoma.jasmine.ime_service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateStripPresentationPolicyTest {

    @Test
    fun candidateStripIsInactiveWhenInputIsEmpty() {
        assertFalse(
            isCandidateStripActive(
                candidatesShown = true,
                inputStringEmpty = true
            )
        )
        assertTrue(
            isCandidateStripActive(
                candidatesShown = true,
                inputStringEmpty = false
            )
        )
    }

    @Test
    fun candidateStripHeightIsFixedRegardlessOfState() {
        assertEquals(46, resolveCandidateStripHeightDp(candidateHeightDp = 46))
        assertEquals(30, resolveCandidateStripHeightDp(candidateHeightDp = 30))
        assertEquals(0, resolveCandidateStripHeightDp(candidateHeightDp = -10))
    }

    @Test
    fun normalKeyboardWindowReservesSystemBottomInsetOutsideContent() {
        assertEquals(
            798,
            resolveKeyboardWindowHeightPx(
                contentHeightPx = 654,
                systemBottomInsetPx = 144
            )
        )
    }
}
