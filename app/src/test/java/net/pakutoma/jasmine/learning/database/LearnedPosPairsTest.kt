package net.pakutoma.jasmine.learning.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedPosPairsTest {

    @Test
    fun mergeDeduplicatesAndPreservesFallbackPosPairs() {
        val merged = LearnedPosPairs.merge(
            existingPosPairs = null,
            existingLeftId = 10,
            existingRightId = 11,
            incomingPosPairs = null,
            incomingLeftId = 20,
            incomingRightId = 21,
        )
        assertEquals("10:11,20:21", merged)

        val mergedAgain = LearnedPosPairs.merge(
            existingPosPairs = merged,
            existingLeftId = 20,
            existingRightId = 21,
            incomingPosPairs = "10:11,30:31",
            incomingLeftId = 30,
            incomingRightId = 31,
        )
        assertEquals("10:11,20:21,30:31", mergedAgain)
        assertEquals(
            setOf(10.toShort() to 11.toShort(), 20.toShort() to 21.toShort(), 30.toShort() to 31.toShort()),
            LearnedPosPairs.parse(mergedAgain),
        )
    }

    @Test
    fun matchesChecksSerializedPairsAndFallbackWithoutAllocating() {
        assertTrue(LearnedPosPairs.matches("10:11,20:21", null, null, 10, 11))
        assertTrue(LearnedPosPairs.matches("10:11,20:21", null, null, 20, 21))
        assertFalse(LearnedPosPairs.matches("10:11,20:21", null, null, 10, 21))
        assertFalse(LearnedPosPairs.matches("10:11,20:21", null, null, 30, 30))

        // 旧行 (posPairs == null) でも leftId / rightId にフォールバックして一致する
        assertTrue(LearnedPosPairs.matches(null, 15, 16, 15, 16))
        assertFalse(LearnedPosPairs.matches(null, 15, 16, 15, 17))
        assertFalse(LearnedPosPairs.matches(null, null, null, 15, 16))
    }

    @Test
    fun ignoresMalformedTokensAndHandlesEmptyState() {
        assertNull(LearnedPosPairs.normalizeForInsert(null, null, null))
        assertFalse(LearnedPosPairs.hasAny("invalid,:,99999:1", null, null))
        assertTrue(LearnedPosPairs.hasAny("invalid,12:34,bad", null, null))
        assertTrue(LearnedPosPairs.matches("invalid,12:34,bad", null, null, 12, 34))
    }
}
