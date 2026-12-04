package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import androidx.preference.Preference
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.R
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
class SimplifiedSettingsStructureTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        AppPreference.init(context)
    }

    @Test
    fun allSimplifiedPreferenceXmlsInflateCleanly() {
        val manager = PreferenceManager(context)
        listOf(
            R.xml.pref_display,
            R.xml.pref_input,
            R.xml.pref_conversion,
            R.xml.pref_backup,
            R.xml.pref_advanced,
            R.xml.pref_about,
        ).forEach { xmlRes ->
            val screen = manager.inflateFromResource(context, xmlRes, null)
            assertTrue("Preference screen $xmlRes should have items", screen.preferenceCount > 0)

            val allPreferences = mutableListOf<Preference>()
            fun collect(group: PreferenceGroup) {
                for (index in 0 until group.preferenceCount) {
                    val pref = group.getPreference(index)
                    allPreferences += pref
                    if (pref is PreferenceGroup) {
                        collect(pref)
                    }
                }
            }
            collect(screen)
            val keys = allPreferences.mapNotNull { it.key }.toSet()
            allPreferences.forEach { pref ->
                val dependency = pref.dependency
                if (!dependency.isNullOrBlank()) {
                    assertTrue(
                        "Preference ${pref.key} in $xmlRes depends on missing key $dependency",
                        dependency in keys,
                    )
                }
            }
        }
    }

    @Test
    fun searchIndexContainsCoreSettingsAndExcludesRemovedSettings() {
        val keys = SettingSearchIndex.searchable(context).map { it.key }.toSet()

        val expectedKeys = listOf(
            "setting_management_user_dictionary",
            "setting_management_learn_dictionary",
            "setting_management_ng_word",
            "keyboard_theme_mode_preference",
            "keyboard_color_scheme_preference",
            "toggle_input_enable_preference",
            "time_same_pronounce_typing_preference",
            "space_key_preference",
            "hentaigana_candidate_enable_preference",
            "jasmine_conversion_enable_preference",
            "jasmine_prediction_enable_preference",
            "setting_route_backup",
            "backup_user_dictionary_preference",
            "pref_backup_export",
            "pref_backup_import",
            "pref_backup_user_dictionary_export",
            "pref_backup_user_dictionary_import",
            "pref_backup_user_dictionary_other_import",
            "pref_backup_learn_dictionary_export",
            "pref_backup_ng_word_export",
            "pref_backup_ng_word_import",
            "physical_keyboard_input_mode_preference",
            "physical_keyboard_shortcut_setting_preference",
            "custom_romaji_preference",
            "jasmine_model_status_preference",
        )
        expectedKeys.forEach { key ->
            assertTrue("Expected $key in SettingSearchIndex", key in keys)
        }

        val searchableByKey = SettingSearchIndex.searchable(context).associateBy { it.key }
        assertEquals(
            R.id.advancedPreferenceFragment,
            SettingDestinations.destinationId(
                searchableByKey.getValue("physical_keyboard_input_mode_preference").destination
            ),
        )
        assertEquals(
            R.id.backupPreferenceFragment,
            SettingDestinations.routeDestinationId("setting_route_backup"),
        )
        assertEquals(
            R.id.backupPreferenceFragment,
            SettingDestinations.destinationId(
                searchableByKey.getValue("pref_backup_user_dictionary_other_import").destination
            ),
        )
        listOf(
            "jasmine_conversion_enable_preference",
            "jasmine_prediction_enable_preference",
            "jasmine_model_status_preference",
            "hentaigana_candidate_enable_preference",
        ).forEach { key ->
            assertEquals(
                "Expected $key under CONVERSION category",
                SettingCategory.CONVERSION,
                searchableByKey[key]?.category,
            )
        }

        assertEquals(
            null,
            SettingDestinations.routeDestinationId("setting_route_keyboard_background_preferences"),
        )
        assertEquals(
            R.id.modelDownloadFragment,
            SettingDestinations.routeDestinationId("jasmine_model_status_preference"),
        )
        val downloadSearchResults = SettingSearchIndex.search(
            context = context,
            destinations = SettingSearchIndex.searchable(context),
            query = "ダウンロード",
        )
        assertTrue(
            "Expected jasmine_model_status_preference to match download search query",
            downloadSearchResults.any { it.key == "jasmine_model_status_preference" },
        )

        val colorSearchResults = SettingSearchIndex.search(
            context = context,
            destinations = SettingSearchIndex.searchable(context),
            query = "Monochrome",
        )
        assertTrue(
            "Expected keyboard_color_scheme_preference to match Monochrome search query",
            colorSearchResults.any { it.key == "keyboard_color_scheme_preference" },
        )

        val legacyColorSearchResults = SettingSearchIndex.search(
            context = context,
            destinations = SettingSearchIndex.searchable(context),
            query = "無彩色",
        )
        assertTrue(
            "Expected keyboard_color_scheme_preference to match legacy monochrome alias",
            legacyColorSearchResults.any { it.key == "keyboard_color_scheme_preference" },
        )

        val themeSearchResults = SettingSearchIndex.search(
            context = context,
            destinations = SettingSearchIndex.searchable(context),
            query = "テーマ",
        )
        assertTrue(
            "Expected keyboard_theme_mode_preference to match theme search query",
            themeSearchResults.any { it.key == "keyboard_theme_mode_preference" },
        )

        val kisekaeSearchResults = SettingSearchIndex.search(
            context = context,
            destinations = SettingSearchIndex.searchable(context),
            query = "きせかえ",
        )
        assertTrue(
            "Expected removed kisekae query to return no results",
            kisekaeSearchResults.isEmpty(),
        )

        val flickGuideSearchResults = SettingSearchIndex.search(
            context = context,
            destinations = SettingSearchIndex.searchable(context),
            query = "フリックガイド",
        )
        assertTrue(
            "Expected tenkey_keymap_guide to match flick guide search query",
            flickGuideSearchResults.any { it.key == "tenkey_keymap_guide" },
        )

        val removedKeys = listOf(
            "setting_route_hardware_keyboard_preferences",
            "pref_backup_learn_dictionary_import",
            "allow_fullscreen_mode_preference",
            "keyboard_screen_preference",
            "keyboard_screen_landscape_preference",
            "keyboard_key_letter_size_fragment_preference",
            "tenkey_show_switch_ime_button_preference",
            "setting_route_keyboard_background_preferences",
            "keyboard_background_image_select_preference",
            "keyboard_background_image_display_mode_preference",
            "keyboard_background_key_opacity_percent_preference",
            "keyboard_background_image_clear_preference",
            "keyboard_background_video_select_preference",
            "keyboard_background_video_quality_preference",
            "keyboard_background_video_clear_preference",
            "symbol_mode_preference",
            "default_emoji_skin_tone_preference",
            "keyboard_floating_preference",
            "round_corner_keyboard_preference",
            "keyboard_touch_effect_type_preference",
            "candidate_column_preference",
            "candidate_view_height_setting_fragment_preference",
            "candidate_tab_visibility_preference",
            "n_best_preference",
            "conversion_beam_width_preference",
            "system_ngram_dictionary_enable_preference",
            "show_dictionary_candidate_labels_preference",
            "tenkey_use_three_state_keyboard_preference",
            "qwerty_switch_number_key_without_number_preference",
            "save_last_used_keyboard",
            "app_setting_language_preference",
            "external_dictionary_settings_preference",
            "system_user_dictionary_builder_preference",
            "flick_threshold_shape_preference",
            "flick_editor_preview_preference",
            "delete_long_press_conversion_behavior",
            "cursor_move_after_commit_target_pairs_preference",
            "type_null_input_behavior_preference",
            "henkan_delete_key_action_preference",
            "tenkey_restore_input_mode_only_within_time_preference",
            "tenkey_restore_input_mode_timeout_minutes_preference",
            "symbol_candidate_enable_preference",
            "user_template_preference",
            "setting_management_user_template",
            "setting_management_clipboard_history",
            "clipboard_preview_enable_preference",
            "clipboard_preview_tap_delete_preference",
            "clipboard_delete_unpinned_after_hours_preference",
            "clipboard_unpinned_retention_hours_preference",
            "learn_first_candidate_dictionary_preference",
            "learn_dictionary_allow_mixed_symbols_numbers_preference",
            "enable_prediction_search_learn_dictionary_preference",
            "learn_dictionary_preference",
            "user_dictionary_preference",
            "ng_word_enable_preference",
            "ng_word_preference",
            "setting_route_tools_dictionary",
            "japanese_prediction_enable_preference",
            "english_prediction_enable_preference",
            "enable_typo_correction_japanese_flick_keyboard_preference",
            "omission_search_preference",
            "conversion_bunsetsu_separation_preference",
            "conversion_bunsetsu_cursor_move_preference",
            "candidate_order_override_enable_preference",
            "candidate_order_override_preference",
            "custom_zero_query_dictionary_preference",
            "suppress_hentaigana_candidates_preference",
            "hide_candidate_password_preference",
            "incognito_mode_detection_preference",
            "show_learned_candidates_in_incognito_preference",
            "conversion_key_swipe_cursor_move_preference",
            "flick_input_only_preference",
            "delete_key_flick_left_preference",
            "delete_key_flick_left_targets_preference",
            "tenkey_restore_input_mode_on_restart_preference",
            "vibration_preference",
            "vibration_timing",
            "key_sound_preference",
            "key_sound_volume_percent_preference",
            "shortcut_toolbar_visibility_preference",
            "shortcut_toolbar_integrated_in_suggestion_preference",
            "shortcut_toolbar_setting_preference",
            "shortcut_toolbar_size_setting_preference",
            "long_press_timeout_preference",
            "delete_key_flick_up_preference",
            "delete_key_flick_down_preference",
            "undo_enable_preference",
            "zero_query_suggestion_preference",
            "reconversion_preference",
            "conversion_candidates_romaji_enable_preference",
            "sudachi_dictionary_preference",
            "mozc_ut_neologd_preference",
            "live_conversion_preference",
            "live_conversion_start_length_preference",
            "live_conversion_candidate_yomi_preference",
        )
        removedKeys.forEach { key ->
            assertFalse("Removed setting $key should not be searchable", key in keys)
        }
    }

    @Test
    @Config(qualifiers = "ja")
    fun homeLabelsAndAboutPreferencesMatchRefinedWordings() {
        val jaContext = ApplicationProvider.getApplicationContext<Context>()

        assertEquals("辞書の管理", jaContext.getString(R.string.setting_section_management))
        assertEquals("変換と候補", jaContext.getString(R.string.setting_category_conversion_title))
        assertEquals(
            "上級者向けの細かい調整",
            jaContext.getString(R.string.setting_category_advanced_summary),
        )
        assertFalse(jaContext.getString(R.string.setting_category_about_summary).contains("言語"))
        assertEquals("オープンソースライセンス", jaContext.getString(R.string.open_source_libraries_title))
        assertEquals("オープンソースライセンス", jaContext.getString(R.string.open_source_fragment_label))

        val basicCategories = SettingDestinations.basicCategories(jaContext)
        val basicCategoryKeys = basicCategories.map { it.key }
        assertTrue("setting_route_backup" in basicCategoryKeys)
        assertEquals("バックアップ", jaContext.getString(R.string.setting_category_backup_title))
        assertEquals(
            "バックアップ",
            SettingDestinations.categoryTitle(jaContext, SettingCategory.BACKUP),
        )
        assertEquals(
            "バックアップ",
            basicCategories.first { it.key == "setting_route_backup" }.title,
        )

        val aboutScreen = PreferenceManager(jaContext).inflateFromResource(jaContext, R.xml.pref_about, null)
        val openSourcePref = aboutScreen.findPreference<Preference>("preference_open_source")
        assertEquals("オープンソースライセンス", openSourcePref?.title?.toString())
        assertTrue(openSourcePref?.summary.isNullOrEmpty())

        val privacyPolicyPref = aboutScreen.findPreference<Preference>("preference_privacy_policy")
        assertEquals("プライバシーポリシー", privacyPolicyPref?.title?.toString())
        assertTrue(privacyPolicyPref?.summary.isNullOrEmpty())
        assertEquals(
            "https://pakutoma.github.io/jasmine-privacy/",
            CommonPreferenceFragment.PRIVACY_POLICY_URL,
        )
        val privacySearchResults = SettingSearchIndex.search(
            jaContext,
            SettingSearchIndex.searchable(jaContext),
            "プライバシー",
        )
        assertTrue(privacySearchResults.any { it.key == "preference_privacy_policy" })
    }

    @Test
    fun snapshotEnforcesSimplifiedDefaultsAndColorScheme() {
        AppPreference.candidate_column_preference = "3"
        AppPreference.show_dictionary_candidate_labels_preference = true
        AppPreference.system_ngram_dictionary_enable_preference = true
        AppPreference.custom_ngram_dictionary_enable_preference = true
        AppPreference.symbol_candidate_enable_preference = false
        AppPreference.theme_mode = "light"

        val defaultSnapshot = ImePreferencesSnapshot.from(AppPreference)
        assertTrue(defaultSnapshot.isFlickOnlyMode)
        assertTrue(defaultSnapshot.hankakuPreference)
        assertTrue(defaultSnapshot.predictionConfig.showSymbolCandidates)
        assertEquals("1", defaultSnapshot.candidateColumns)
        assertEquals("1", defaultSnapshot.candidateColumnsLandscape)
        assertFalse(defaultSnapshot.showDictionaryCandidateLabels)
        assertFalse(defaultSnapshot.systemNgramDictionaryEnabled)
        assertFalse(defaultSnapshot.customNgramDictionaryEnabled)
        assertEquals(JasmineThemePalettePolicy.MODE_LIGHT, defaultSnapshot.keyboardThemeMode)
        assertEquals(
            JasmineThemePalettePolicy.COLOR_SCHEME_JASMINE,
            defaultSnapshot.keyboardColorScheme,
        )

        AppPreference.theme_color_scheme = JasmineThemePalettePolicy.COLOR_SCHEME_MONOCHROME

        val monochromeSnapshot = ImePreferencesSnapshot.from(AppPreference)
        assertEquals(
            JasmineThemePalettePolicy.COLOR_SCHEME_MONOCHROME,
            monochromeSnapshot.keyboardColorScheme,
        )
    }

    @Test
    fun xmlPlainPreferencesAreClassifiedAsNavOrManagementDestinations() {
        val searchableByKey = SettingSearchIndex.searchable(context).associateBy { it.key }

        val appVersionDestination = searchableByKey.getValue("app_version_preference").destination
        assertTrue(
            "Expected app_version_preference to be classified as NavDestination",
            appVersionDestination is SettingDestinationType.NavDestination,
        )
        assertEquals(
            R.id.aboutPreferenceFragment,
            (appVersionDestination as SettingDestinationType.NavDestination).destinationId,
        )
        assertEquals("app_version_preference", appVersionDestination.highlightPreferenceKey)

        val shortcutDestination =
            searchableByKey.getValue("physical_keyboard_shortcut_setting_preference").destination
        assertTrue(
            "Expected physical_keyboard_shortcut_setting_preference to be classified as ManagementDestination",
            shortcutDestination is SettingDestinationType.ManagementDestination,
        )
        assertEquals(
            R.id.physicalKeyboardShortcutListFragment,
            (shortcutDestination as SettingDestinationType.ManagementDestination).destinationId,
        )
    }

    @Test
    fun initRemovesLegacyLiveConversionPreferenceKeys() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit()
            .putBoolean("live_conversion_preference", true)
            .putInt("live_conversion_start_length_preference", 3)
            .putBoolean("live_conversion_candidate_yomi_preference", true)
            .putBoolean("space_key_preference", false)
            .commit()

        AppPreference.init(context)

        assertFalse(prefs.contains("live_conversion_preference"))
        assertFalse(prefs.contains("live_conversion_start_length_preference"))
        assertFalse(prefs.contains("live_conversion_candidate_yomi_preference"))
        assertFalse(prefs.getBoolean("space_key_preference", true))
    }
}
