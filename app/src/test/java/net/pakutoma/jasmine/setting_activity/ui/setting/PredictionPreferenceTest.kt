package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.engine.PredictionAggressiveness
import net.pakutoma.jasmine.converter.engine.PredictionConfig
import net.pakutoma.jasmine.ime_service.ImePreferencesSnapshot
import net.pakutoma.jasmine.setting_activity.AppPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PredictionPreferenceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        AppPreference.init(context)
    }

    @Test
    fun defaultsAreSeparatedFromNBestAndMatchTheSettingsScreen() {
        val snapshot = ImePreferencesSnapshot.from(AppPreference)

        assertEquals(
            PredictionConfig(
                japanesePredictionEnabled = false,
                englishPredictionEnabled = false,
            ),
            snapshot.predictionConfig,
        )
        assertFalse(snapshot.enableTypoCorrectionJapaneseFlickKeyboardPreference)
        assertEquals(4, snapshot.nBest)
        assertEquals(20, snapshot.conversionBeamWidth)
    }

    @Test
    fun predictionSettingsArePersistedInTheImeSnapshot() {
        AppPreference.japanese_prediction_enable_preference = true
        AppPreference.english_prediction_enable_preference = true
        AppPreference.enable_typo_correction_japanese_flick_keyboard_preference = true
        AppPreference.symbol_candidate_enable_preference = false
        AppPreference.emoji_candidate_enable_preference = false
        AppPreference.prediction_aggressiveness_preference = "aggressive"

        val snapshot = ImePreferencesSnapshot.from(AppPreference)
        val prediction = snapshot.predictionConfig

        assertFalse(prediction.japanesePredictionEnabled)
        assertFalse(prediction.englishPredictionEnabled)
        assertFalse(snapshot.enableTypoCorrectionJapaneseFlickKeyboardPreference)
        assertTrue(prediction.showSymbolCandidates)
        assertFalse(prediction.showEmojiCandidates)
        assertEquals(PredictionAggressiveness.AGGRESSIVE, prediction.aggressiveness)
    }

    @Test
    fun legacyLookaheadProfilesAreMigratedToPersistedIntegers() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val cases = mapOf("short" to 1, "standard" to 3, "long" to 6)

        cases.forEach { (legacyValue, expectedCount) ->
            preferences.edit()
                .putString("prediction_lookahead_preference", legacyValue)
                .commit()

            AppPreference.migratePredictionLookaheadPreferenceIfNeeded()

            assertEquals(expectedCount, AppPreference.prediction_lookahead_character_count_preference)
            assertEquals(expectedCount, preferences.all["prediction_lookahead_preference"])
        }
    }

    @Test
    fun legacyCombinedSymbolEmojiCandidatePreferenceIsSplitAndPersisted() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        preferences.edit()
            .putBoolean("symbol_emoji_candidate_enable_preference", false)
            .commit()

        AppPreference.migrateSymbolEmojiCandidatePreferenceIfNeeded()

        assertFalse(AppPreference.symbol_candidate_enable_preference)
        assertFalse(AppPreference.emoji_candidate_enable_preference)
        assertFalse(preferences.contains("symbol_emoji_candidate_enable_preference"))
    }

    @Test
    fun conversionSettingsAreIndexedUnderConversionCategory() {
        val settings = SettingSearchIndex.searchable(context)

        CONVERSION_KEYS.forEach { key ->
            assertEquals(
                SettingCategory.CONVERSION,
                settings.first { it.key == key }.category,
            )
        }
    }

    @Test
    fun conversionPreferenceScreenInflatesExpectedToggles() {
        val screen = PreferenceManager(context).inflateFromResource(
            context,
            R.xml.pref_conversion,
            null,
        )

        CONVERSION_KEYS.forEach { key ->
            val pref = screen.findPreference<androidx.preference.SwitchPreferenceCompat>(key)
            assertEquals(key, pref?.key)
            assertTrue(pref?.isChecked == true)
        }
    }

    private companion object {
        val CONVERSION_KEYS = listOf(
            "jasmine_conversion_enable_preference",
            "jasmine_prediction_enable_preference",
            "emoji_candidate_enable_preference",
        )
    }
}
