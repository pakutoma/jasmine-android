package net.pakutoma.jasmine.tenkey.number_panel

/**
 * 123 数字・記号パネルの 2 ページ × 4 段レイアウト仕様（純粋データ定義）。
 */
object NumberSymbolPanelSpec {

    enum class Page {
        Number,
        Symbol,
    }

    sealed class KeySpec {
        abstract val weight: Float

        data class CharKey(
            val char: Char,
            override val weight: Float = 1f,
        ) : KeySpec()

        data class PageToggleKey(
            val label: String,
            override val weight: Float = 2f,
        ) : KeySpec()

        data class DeleteKey(
            override val weight: Float = 1.5f,
        ) : KeySpec()

        data class ReturnToTenKey(
            val label: String = "あA",
            override val weight: Float = 1.5f,
        ) : KeySpec()

        data class SpaceKey(
            override val weight: Float = 4f,
        ) : KeySpec()

        data class EnterKey(
            override val weight: Float = 2f,
        ) : KeySpec()
    }

    val ROW_1_DIGITS: List<Char> = listOf('1', '2', '3', '4', '5', '6', '7', '8', '9', '0')

    val PAGE_1_ROW_2_SYMBOLS: List<Char> = listOf('@', '#', '%', '&', '*', '+', '-', '=', '[', ']')
    val PAGE_1_ROW_3_SYMBOLS: List<Char> = listOf('/', '(', ')', ':', ';', '!', '?')

    val PAGE_2_ROW_2_SYMBOLS: List<Char> = listOf('~', '^', '¥', '$', '"', '+', '-', '_', '\\', '{')
    val PAGE_2_ROW_3_SYMBOLS: List<Char> = listOf('}', '|', '<', '>', '\'', ',', '.')

    const val ROW_WEIGHT_SUM: Float = 10f

    fun rowsFor(page: Page): List<List<KeySpec>> {
        val row1 = ROW_1_DIGITS.map { KeySpec.CharKey(it) }
        val row2 = when (page) {
            Page.Number -> PAGE_1_ROW_2_SYMBOLS
            Page.Symbol -> PAGE_2_ROW_2_SYMBOLS
        }.map { KeySpec.CharKey(it) }
        val row3 = buildList {
            add(KeySpec.ReturnToTenKey())
            val symbols = when (page) {
                Page.Number -> PAGE_1_ROW_3_SYMBOLS
                Page.Symbol -> PAGE_2_ROW_3_SYMBOLS
            }
            symbols.forEach { add(KeySpec.CharKey(it)) }
            add(KeySpec.DeleteKey())
        }
        val row4 = listOf(
            KeySpec.PageToggleKey(
                label = if (page == Page.Number) "~^¥" else "@#%",
            ),
            KeySpec.CharKey(
                char = if (page == Page.Number) ',' else '!',
                weight = 1f,
            ),
            KeySpec.SpaceKey(),
            KeySpec.CharKey(
                char = if (page == Page.Number) '.' else '?',
                weight = 1f,
            ),
            KeySpec.EnterKey(),
        )
        return listOf(row1, row2, row3, row4)
    }
}
