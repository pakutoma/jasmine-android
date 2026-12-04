package net.pakutoma.jasmine.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LruRankIndexTest {

    @Test
    fun returnsZeroBasedNewestFirstRanksAndUpdatesInLogTimeOnTouch() {
        val index = LruRankIndex.fromNewestFirst(
            listOf(
                "よる" to "夜",
                "ひる" to "昼",
                "あさ" to "朝",
            )
        )

        assertEquals(0, index.rankOf("よる" to "夜"))
        assertEquals(1, index.rankOf("ひる" to "昼"))
        assertEquals(2, index.rankOf("あさ" to "朝"))
        assertNull(index.rankOf("ない" to "無い"))

        assertTrue(index.touch("あさ" to "朝"))
        assertFalse(index.touch("ない" to "無い"))

        assertEquals(0, index.rankOf("あさ" to "朝"))
        assertEquals(1, index.rankOf("よる" to "夜"))
        assertEquals(2, index.rankOf("ひる" to "昼"))
    }

    @Test
    fun preservesExactOrderAcrossCompactionBoundary() {
        val keys = (0 until 5).map { "k$it" to "v$it" }
        // 意図的に小さい初期容量を与え、連続 touch で複数回 compact() を発火させる
        val index = LruRankIndex.fromNewestFirst(keys, initialCapacity = 10)
        val expectedOrder = keys.toMutableList()

        for (step in 0 until 40) {
            val target = expectedOrder.removeAt(expectedOrder.lastIndex)
            expectedOrder.add(0, target)
            assertTrue(index.touch(target))

            expectedOrder.forEachIndexed { expectedRank, key ->
                assertEquals("step=$step key=$key", expectedRank, index.rankOf(key))
            }
        }
    }

    @Test
    fun touchAllPlacesFirstGivenKeyAtRankZero() {
        val index = LruRankIndex.fromNewestFirst(
            listOf("a" to "A", "b" to "B", "c" to "C", "d" to "D")
        )

        assertTrue(index.touchAll(listOf("d" to "D", "c" to "C")))

        assertEquals(0, index.rankOf("d" to "D"))
        assertEquals(1, index.rankOf("c" to "C"))
        assertEquals(2, index.rankOf("a" to "A"))
        assertEquals(3, index.rankOf("b" to "B"))
    }
}
