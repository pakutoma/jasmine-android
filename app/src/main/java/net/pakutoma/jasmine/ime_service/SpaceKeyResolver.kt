package net.pakutoma.jasmine.ime_service

import net.pakutoma.jasmine.core.domain.state.InputMode

fun resolveEmptySpaceForCurrentMode(
    isFlick: Boolean,
    currentInputMode: InputMode
): String {
    return if (currentInputMode == InputMode.ModeJapanese) {
        if (isFlick) " " else "　"
    } else {
        " "
    }
}
