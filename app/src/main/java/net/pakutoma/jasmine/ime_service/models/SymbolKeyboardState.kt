package net.pakutoma.jasmine.ime_service.models

import net.pakutoma.jasmine.core.data.clicked_symbol.SymbolMode

data class SymbolKeyboardState(
    val isShown: Boolean = false,
    val mode: SymbolMode = SymbolMode.EMOJI,
)
