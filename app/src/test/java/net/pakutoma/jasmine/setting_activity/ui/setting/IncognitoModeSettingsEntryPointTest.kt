package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.ime_service.ImePreferencesSnapshot
import net.pakutoma.jasmine.setting_activity.AppPreference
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
class IncognitoModeSettingsEntryPointTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        AppPreference.init(context)
    }

    @Test
    fun privacySettingsAreFixedEnabledInImeSnapshot() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        preferences.edit()
            .putBoolean("hide_candidate_password_preference", false)
            .putBoolean("incognito_mode_detection_preference", false)
            .putBoolean("show_learned_candidates_in_incognito_preference", false)
            .commit()

        val snapshot = ImePreferencesSnapshot.from(AppPreference)

        assertTrue(snapshot.showCandidateInPasswordPreference)
        assertTrue(snapshot.incognitoModeDetectionPreference)
        assertTrue(snapshot.showLearnedCandidatesInIncognitoPreference)
    }

    @Test
    fun privacySettingsAreRemovedFromConversionXml() {
        val conversionKeys = preferenceKeys(R.xml.pref_conversion)

        removedPrivacySettingKeys.forEach { key ->
            assertFalse("Removed $key should not be in conversion settings XML", key in conversionKeys)
        }
    }

    @Test
    fun privacySettingsAreNotSearchable() {
        val searchableKeys = SettingSearchIndex.searchable(context)
            .map { it.key }
            .toSet()

        removedPrivacySettingKeys.forEach { key ->
            assertFalse("Removed $key should not be in settings search", key in searchableKeys)
        }
    }

    private companion object {
        val removedPrivacySettingKeys = setOf(
            "hide_candidate_password_preference",
            "incognito_mode_detection_preference",
            "show_learned_candidates_in_incognito_preference",
        )
    }

    private fun preferenceKeys(xmlRes: Int): Set<String> {
        val androidNamespace = "http://schemas.android.com/apk/res/android"
        val parser = context.resources.getXml(xmlRes)
        return parser.use {
            buildSet {
                while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == XmlPullParser.START_TAG) {
                        parser.getAttributeValue(androidNamespace, "key")?.let(::add)
                    }
                    parser.next()
                }
            }
        }
    }
}
