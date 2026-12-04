package net.pakutoma.jasmine.setting_activity

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.ime_service.state.KeyboardType
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppPreferenceKeyboardOrderTest {
    private lateinit var context: Context
    private lateinit var preferences: SharedPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        preferences = PreferenceManager.getDefaultSharedPreferences(context)
        preferences.edit().clear().commit()
        AppPreference.init(context)
    }

    @Test
    fun freshInstallDefaultsToTenKeyOnly() {
        assertEquals(
            listOf(KeyboardType.TENKEY),
            AppPreference.keyboard_order
        )
    }

    @Test
    fun removedKeyboardTypesInSavedOrderAreDropped() {
        preferences.edit()
            .putString("keyboard_order_preference", "[\"SUMIRE\",\"TENKEY\",\"QWERTY\"]")
            .commit()

        assertEquals(listOf(KeyboardType.TENKEY), AppPreference.keyboard_order)
    }

    @Test
    fun savedOrderWithOnlyRemovedKeyboardTypesFallsBackToTenKey() {
        preferences.edit()
            .putString("keyboard_order_preference", "[\"CUSTOM\",\"ROMAJI\"]")
            .commit()

        assertEquals(listOf(KeyboardType.TENKEY), AppPreference.keyboard_order)
    }
}
