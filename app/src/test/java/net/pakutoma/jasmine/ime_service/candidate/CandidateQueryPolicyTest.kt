package net.pakutoma.jasmine.ime_service.candidate

import net.pakutoma.jasmine.converter.session.CandidateQueryMode
import net.pakutoma.jasmine.ime_service.state.CandidateTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateQueryPolicyTest {

    private val order = listOf(
        CandidateTab.PREDICTION,
        CandidateTab.CONVERSION,
        CandidateTab.EISUKANA,
    )

    @Test
    fun hiddenTabsAlwaysUseNoTabDefault() {
        order.indices.forEach { position ->
            assertEquals(
                CandidateQueryMode.NO_TAB_DEFAULT,
                CandidateQueryModeResolver.resolve(false, order, position),
            )
        }
    }

    @Test
    fun visibleTabsResolveConfiguredOrder() {
        assertEquals(
            CandidateQueryMode.PREDICTION,
            CandidateQueryModeResolver.resolve(true, order, 0),
        )
        assertEquals(
            CandidateQueryMode.CONVERSION,
            CandidateQueryModeResolver.resolve(true, order, 1),
        )
        assertEquals(
            CandidateQueryMode.EISUKANA,
            CandidateQueryModeResolver.resolve(true, order, 2),
        )
    }

    @Test
    fun missingOrInvalidSelectionFallsBackToPrediction() {
        assertEquals(
            CandidateQueryMode.PREDICTION,
            CandidateQueryModeResolver.resolve(true, order, -1),
        )
        assertEquals(
            CandidateQueryMode.PREDICTION,
            CandidateQueryModeResolver.resolve(true, emptyList(), 0),
        )
        assertEquals(
            CandidateQueryMode.PREDICTION,
            CandidateQueryModeResolver.resolve(true, order, order.size),
        )
    }

    @Test
    fun sameInputFromPreviousTabIsRejected() {
        val tracker = CandidateRequestTracker()
        tracker.restart()

        val prediction = tracker.begin(
            input = "きょう",
            mode = CandidateQueryMode.PREDICTION,
        )
        val conversion = tracker.begin(
            input = "きょう",
            mode = CandidateQueryMode.CONVERSION,
        )

        assertFalse(tracker.isCurrent(prediction))
        assertTrue(tracker.isCurrent(conversion))
    }

    @Test
    fun previousInputSessionIsRejected() {
        val tracker = CandidateRequestTracker()
        tracker.restart()
        val old = tracker.begin(
            input = "かな",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
        )

        tracker.restart()

        assertFalse(tracker.isCurrent(old))
    }
}
