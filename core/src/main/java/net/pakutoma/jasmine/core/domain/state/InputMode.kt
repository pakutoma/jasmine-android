package net.pakutoma.jasmine.core.domain.state

import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.key.KeyInfo
import net.pakutoma.jasmine.core.domain.key.KeyMap

sealed class InputMode {
    data object ModeJapanese : InputMode()
    data object ModeEnglish : InputMode()
    data object ModeNumber : InputMode()

    fun InputMode.next(keyMap: KeyMap, key: Key): KeyInfo {
        return when (this) {
            ModeJapanese -> keyMap.getKeyInfoJapanese(key)
            ModeEnglish -> keyMap.getKeyInfoEnglish(key)
            ModeNumber -> keyMap.getKeyInfoNumber(key)
        }
    }
}