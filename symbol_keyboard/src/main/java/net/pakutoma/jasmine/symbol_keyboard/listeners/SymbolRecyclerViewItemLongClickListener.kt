package net.pakutoma.jasmine.symbol_keyboard.listeners

import net.pakutoma.jasmine.symbol_keyboard.data.clicked_symbol.ClickedSymbol

interface SymbolRecyclerViewItemLongClickListener {
    fun onLongClick(symbol: ClickedSymbol, position: Int)
}
