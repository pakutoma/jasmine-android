package net.pakutoma.jasmine.setting_activity.ui.setting

import android.app.Application
import android.content.Context
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PreferenceIconSpaceReservationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun allSubPreferenceScreensHaveNoIconsAndClearIconSpaceReservation() {
        val xmlResources = listOf(
            R.xml.pref_display,
            R.xml.pref_input,
            R.xml.pref_conversion,
            R.xml.pref_backup,
            R.xml.pref_advanced,
            R.xml.pref_about,
        )

        val manager = PreferenceManager(context)
        xmlResources.forEach { xmlRes ->
            val screen = manager.inflateFromResource(context, xmlRes, null)
            val allPreferences = collectAllPreferences(screen)
            assertTrue("Expected non-empty preference screen for $xmlRes", allPreferences.isNotEmpty())

            // Reserve icon space on root and every nested category/item before invoking the helper
            // so any missed recursion level causes the test to fail.
            screen.isIconSpaceReserved = true
            allPreferences.forEach { pref ->
                assertNull("Preference ${pref.key} should not have an icon", pref.icon)
                pref.isIconSpaceReserved = true
            }
            assertTrue(screen.isIconSpaceReserved)
            assertTrue(allPreferences.all { it.isIconSpaceReserved })

            clearPreferenceIconSpaceReservation(screen)

            assertFalse("Root screen iconSpaceReserved should be false", screen.isIconSpaceReserved)
            allPreferences.forEach { pref ->
                assertFalse(
                    "Preference ${pref.key} should not reserve icon space",
                    pref.isIconSpaceReserved,
                )
            }
        }
    }

    private fun collectAllPreferences(group: PreferenceGroup): List<Preference> {
        val result = mutableListOf<Preference>()
        for (i in 0 until group.preferenceCount) {
            val child = group.getPreference(i)
            result += child
            if (child is PreferenceGroup) {
                result += collectAllPreferences(child)
            }
        }
        return result
    }
}
