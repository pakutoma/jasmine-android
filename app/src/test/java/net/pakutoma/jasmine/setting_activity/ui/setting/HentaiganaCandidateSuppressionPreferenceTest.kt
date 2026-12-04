package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.ime_service.ImePreferencesSnapshot
import net.pakutoma.jasmine.ime_service.extensions.containsHentaigana
import net.pakutoma.jasmine.setting_activity.AppPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HentaiganaCandidateSuppressionPreferenceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        AppPreference.init(context)
    }

    @Test
    fun hentaiganaCandidateEnableDefaultsToOffAndPersists() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)

        assertFalse(AppPreference.hentaigana_candidate_enable_preference)
        assertTrue(ImePreferencesSnapshot.from(AppPreference).suppressHentaiganaCandidates)

        AppPreference.hentaigana_candidate_enable_preference = true

        assertTrue(
            preferences.getBoolean(HENTAIGANA_CANDIDATE_ENABLE_KEY, false)
        )
        assertTrue(AppPreference.hentaigana_candidate_enable_preference)
        assertFalse(ImePreferencesSnapshot.from(AppPreference).suppressHentaiganaCandidates)
    }

    @Test
    fun switchIsAvailableFromConversionSettingsAndSearch() {
        assertTrue(conversionXmlContainsDefaultOffSwitch())

        val setting = SettingSearchIndex.searchable(context)
            .first { it.key == HENTAIGANA_CANDIDATE_ENABLE_KEY }

        assertEquals(SettingCategory.CONVERSION, setting.category)
        assertTrue(setting.destination is SettingDestinationType.SwitchPreference)
        assertFalse(
            (setting.destination as SettingDestinationType.SwitchPreference).defaultValue
        )
    }

    @Test
    fun hentaiganaUnicodeRangeIsDetected() {
        val hentaigana = String(Character.toChars(0x1B000))

        assertTrue(hentaigana.containsHentaigana())
        assertTrue("候補$hentaigana".containsHentaigana())
        assertFalse("かな候補".containsHentaigana())
    }

    private fun conversionXmlContainsDefaultOffSwitch(): Boolean {
        val androidNamespace = "http://schemas.android.com/apk/res/android"
        val parser = context.resources.getXml(R.xml.pref_conversion)
        return parser.use {
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                if (
                    parser.eventType == XmlPullParser.START_TAG &&
                    parser.getAttributeValue(androidNamespace, "key") ==
                    HENTAIGANA_CANDIDATE_ENABLE_KEY
                ) {
                    return@use parser.name.endsWith("SwitchPreferenceCompat") &&
                        parser.getAttributeBooleanValue(
                            androidNamespace,
                            "defaultValue",
                            true,
                        ).not()
                }
                parser.next()
            }
            false
        }
    }

    private companion object {
        const val HENTAIGANA_CANDIDATE_ENABLE_KEY =
            "hentaigana_candidate_enable_preference"
    }
}
