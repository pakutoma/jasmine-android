package net.pakutoma.jasmine.tenkey.number_panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberSymbolPanelSpecTest {

    @Test
    fun bothPagesHaveFourRowsSummingToTenWeight() {
        NumberSymbolPanelSpec.Page.entries.forEach { page ->
            val rows = NumberSymbolPanelSpec.rowsFor(page)
            assertEquals("Expected 4 rows for $page", 4, rows.size)
            rows.forEachIndexed { rowIndex, row ->
                val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
                assertEquals(
                    "Row $rowIndex of $page must sum to ${NumberSymbolPanelSpec.ROW_WEIGHT_SUM}",
                    NumberSymbolPanelSpec.ROW_WEIGHT_SUM,
                    totalWeight,
                    0.001f,
                )
            }
        }
    }

    @Test
    fun pageOneAndPageTwoContainExpectedDigitsAndSymbols() {
        val page1Rows = NumberSymbolPanelSpec.rowsFor(NumberSymbolPanelSpec.Page.Number)
        val page1Chars = page1Rows
            .flatten()
            .filterIsInstance<NumberSymbolPanelSpec.KeySpec.CharKey>()
            .map { it.char }
        assertEquals(29, page1Chars.size)
        assertEquals(listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '0'), page1Chars.take(10))
        assertTrue(page1Chars.containsAll(listOf('@', '#', '%', '&', '(', ')', '!', '?', ',', '.')))
        assertTrue(page1Rows[2].first() is NumberSymbolPanelSpec.KeySpec.ReturnToTenKey)
        assertEquals(
            NumberSymbolPanelSpec.KeySpec.PageToggleKey("~^¥", 2f),
            page1Rows[3].first(),
        )

        val page2Rows = NumberSymbolPanelSpec.rowsFor(NumberSymbolPanelSpec.Page.Symbol)
        val page2Chars = page2Rows
            .flatten()
            .filterIsInstance<NumberSymbolPanelSpec.KeySpec.CharKey>()
            .map { it.char }
        assertEquals(29, page2Chars.size)
        assertEquals(listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '0'), page2Chars.take(10))
        assertTrue(page2Chars.containsAll(listOf('~', '^', '¥', '$', '<', '>', ',', '.', '!', '?')))
        assertTrue(page2Rows[2].first() is NumberSymbolPanelSpec.KeySpec.ReturnToTenKey)
        assertEquals(
            NumberSymbolPanelSpec.KeySpec.PageToggleKey("@#%", 2f),
            page2Rows[3].first(),
        )
    }
}
