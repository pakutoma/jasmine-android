package net.pakutoma.jasmine.tenkey

import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.state.GestureType
import net.pakutoma.jasmine.core.domain.state.InputMode

/**
 * 数字専用入力欄（OTP・暗証番号・数値・電話など）における 12 キー数字面の制約ポリシー。
 *
 * - 5列×4段のサイズと比率は維持したまま、パネル切替・絵文字パレットへ遷移する特殊キーを塞ぐ。
 * - 数字モードではフリック記号を出さず、タップ入力のみを許可する。
 */
object NumberOnlyModePolicy {

    private val blockedSpecialKeys: Set<Key> = setOf(
        Key.SideKeySymbol,
        Key.SideKeyNumberMode,
        Key.SideKeyInputMode,
    )

    fun isSpecialKeyBlocked(
        key: Key,
        inputMode: InputMode,
        isNumberOnlyLocked: Boolean,
    ): Boolean {
        return isNumberOnlyLocked &&
            inputMode == InputMode.ModeNumber &&
            key in blockedSpecialKeys
    }

    fun isTapOnlyRestricted(
        inputMode: InputMode,
        isNumberOnlyLocked: Boolean,
    ): Boolean {
        return inputMode == InputMode.ModeNumber && isNumberOnlyLocked
    }

    fun isGestureAllowed(
        key: Key,
        gestureType: GestureType,
        inputMode: InputMode,
        isNumberOnlyLocked: Boolean,
    ): Boolean {
        if (isSpecialKeyBlocked(key, inputMode, isNumberOnlyLocked)) {
            return false
        }
        if (inputMode == InputMode.ModeNumber && gestureType != GestureType.Tap) {
            if (isNumberOnlyLocked) {
                return false
            }
            if (key !in NON_CHARACTER_KEYS) {
                return false
            }
        }
        return true
    }

    private val NON_CHARACTER_KEYS: Set<Key> = setOf(
        Key.SideKeySymbol,
        Key.SideKeyNumberMode,
        Key.SideKeyInputMode,
        Key.SideKeyPreviousChar,
        Key.SideKeyCursorLeft,
        Key.SideKeyCursorRight,
        Key.SideKeyDelete,
        Key.SideKeySpace,
        Key.SideKeyEnter,
        Key.NotSelected,
    )
}
