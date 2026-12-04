package net.pakutoma.jasmine.tenkey

import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.key.KeyInfo
import net.pakutoma.jasmine.core.domain.key.KeyMap
import net.pakutoma.jasmine.core.domain.state.GestureType
import net.pakutoma.jasmine.core.domain.state.InputMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberOnlyModePolicyTest {

    @Test
    fun numberOnlyLockBlocksPanelSwitchAndEmojiKeysOnlyInNumberMode() {
        val blocked = listOf(
            Key.SideKeySymbol,
            Key.SideKeyNumberMode,
            Key.SideKeyInputMode,
        )
        blocked.forEach { key ->
            assertTrue(
                "Expected $key to be blocked in locked ModeNumber",
                NumberOnlyModePolicy.isSpecialKeyBlocked(key, InputMode.ModeNumber, isNumberOnlyLocked = true),
            )
            assertFalse(
                "Expected $key not to be blocked when unlocked",
                NumberOnlyModePolicy.isSpecialKeyBlocked(key, InputMode.ModeNumber, isNumberOnlyLocked = false),
            )
            assertFalse(
                "Expected $key not to be blocked in ModeJapanese",
                NumberOnlyModePolicy.isSpecialKeyBlocked(key, InputMode.ModeJapanese, isNumberOnlyLocked = true),
            )
            assertFalse(
                "Expected $key not to be blocked in ModeEnglish",
                NumberOnlyModePolicy.isSpecialKeyBlocked(key, InputMode.ModeEnglish, isNumberOnlyLocked = true),
            )
        }
    }

    @Test
    fun numberOnlyLockKeepsDigitsAndEditingKeysUnblocked() {
        val allowedKeys = listOf(
            Key.KeyA, Key.KeyKA, Key.KeySA,
            Key.KeyTA, Key.KeyNA, Key.KeyHA,
            Key.KeyMA, Key.KeyYA, Key.KeyRA,
            Key.KeyDakutenSmall, Key.KeyWA, Key.KeyKutouten,
            Key.SideKeyCursorLeft, Key.SideKeyCursorRight,
            Key.SideKeyDelete, Key.SideKeySpace, Key.SideKeyEnter,
        )
        allowedKeys.forEach { key ->
            assertFalse(
                "Expected $key to stay enabled in locked ModeNumber",
                NumberOnlyModePolicy.isSpecialKeyBlocked(key, InputMode.ModeNumber, isNumberOnlyLocked = true),
            )
            assertTrue(
                "Expected tap to be allowed for $key in locked ModeNumber",
                NumberOnlyModePolicy.isGestureAllowed(key, GestureType.Tap, InputMode.ModeNumber, isNumberOnlyLocked = true),
            )
            listOf(
                GestureType.FlickLeft,
                GestureType.FlickTop,
                GestureType.FlickRight,
                GestureType.FlickBottom,
            ).forEach { flick ->
                assertFalse(
                    "Expected $flick to be disallowed for $key in locked ModeNumber",
                    NumberOnlyModePolicy.isGestureAllowed(key, flick, InputMode.ModeNumber, isNumberOnlyLocked = true),
                )
            }
        }
    }

    @Test
    fun allNumberKeyInfosHaveTapCharAndNoFlickSymbols() {
        val keyMap = KeyMap()
        keyMap.keysNumber.forEach { key ->
            val info = keyMap.getKeyInfoNumber(key) as KeyInfo.KeyTapFlickInfo
            assertNotNull("Expected tap char for $key", info.tap)
            assertNull("Expected no flickLeft symbol for $key", info.flickLeft)
            assertNull("Expected no flickTop symbol for $key", info.flickTop)
            assertNull("Expected no flickRight symbol for $key", info.flickRight)
            assertNull("Expected no flickBottom symbol for $key", info.flickBottom)
        }
    }
}
