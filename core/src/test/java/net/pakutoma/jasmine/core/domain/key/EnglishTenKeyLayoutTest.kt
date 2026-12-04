package net.pakutoma.jasmine.core.domain.key

import org.junit.Assert.assertEquals
import org.junit.Test

class EnglishTenKeyLayoutTest {

    @Test
    fun punctuationUsesCommaTapAndPeriodLeftFlick() {
        assertEquals(',', KeyInfo.KeyKigouEnglish.tap)
        assertEquals('.', KeyInfo.KeyKigouEnglish.flickLeft)
        assertEquals('?', KeyInfo.KeyKigouEnglish.flickTop)
        assertEquals('!', KeyInfo.KeyKigouEnglish.flickRight)
        assertEquals('-', KeyInfo.KeyKigouEnglish.flickBottom)
    }

    @Test
    fun apostropheKeyUsesZeroOnTopAndColonOnBottom() {
        assertEquals('\'', KeyInfo.Key0English.tap)
        assertEquals('0', KeyInfo.Key0English.flickTop)
        assertEquals(':', KeyInfo.Key0English.flickBottom)
    }

    @Test
    fun numberOneThroughNineKeysKeepTheirExistingBottomDigits() {
        val keys = listOf(
            KeyInfo.Key1English,
            KeyInfo.Key2English,
            KeyInfo.Key3English,
            KeyInfo.Key4English,
            KeyInfo.Key5English,
            KeyInfo.Key6English,
            KeyInfo.Key7English,
            KeyInfo.Key8English,
            KeyInfo.Key9English,
        )

        assertEquals(('1'..'9').toList(), keys.map { it.flickBottom })
    }
}
