package net.pakutoma.jasmine.setting_activity

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import androidx.core.graphics.toColorInt
import androidx.preference.PreferenceManager
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import net.pakutoma.jasmine.core.domain.flick.FlickThresholdShape
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.converter.engine.PredictionConfig
import net.pakutoma.jasmine.ime_service.state.CandidateTab
import net.pakutoma.jasmine.ime_service.state.KeyboardType
import net.pakutoma.jasmine.setting_activity.backup.PrefBackup
import net.pakutoma.jasmine.setting_activity.backup.PrefEntry

object AppPreference {

    const val PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MIN =
        PredictionConfig.MIN_LOOKAHEAD_CHARACTER_COUNT
    const val PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MAX =
        PredictionConfig.MAX_LOOKAHEAD_CHARACTER_COUNT
    const val PREDICTION_LOOKAHEAD_CHARACTER_COUNT_DEFAULT =
        PredictionConfig.DEFAULT_LOOKAHEAD_CHARACTER_COUNT
    const val TOGGLE_INPUT_ENABLE_KEY = "toggle_input_enable_preference"
    const val FLICK_SENSITIVITY_KEY = "flick_sensitivity_preference"
    const val FLICK_THRESHOLD_SHAPE_KEY = "flick_threshold_shape_preference"
    const val FLICK_EDITOR_PREVIEW_KEY = "flick_editor_preview_preference"
    const val TENKEY_KEYMAP_GUIDE_JAPANESE_KEY = "tenkey_keymap_guide"
    const val TENKEY_KEYMAP_GUIDE_ENGLISH_KEY = "tenkey_keymap_guide_english"
    const val TENKEY_KEYMAP_GUIDE_NUMBER_KEY = "tenkey_keymap_guide_number"
    const val INITIAL_MODEL_SETUP_COMPLETED_KEY = "initial_model_setup_completed_preference"
    const val JASMINE_CONVERSION_ENABLE_KEY = "jasmine_conversion_enable_preference"
    const val JASMINE_PREDICTION_ENABLE_KEY = "jasmine_prediction_enable_preference"
    const val JASMINE_MODEL_GENERATION_KEY = "jasmine_model_generation_preference"
    const val JASMINE_MODEL_INSTALLED_VARIANT_ID_KEY = "jasmine_model_installed_variant_id_preference"
    const val HENTAIGANA_CANDIDATE_ENABLE_KEY = "hentaigana_candidate_enable_preference"
    const val BACKUP_USER_DICTIONARY_KEY = "backup_user_dictionary_preference"
    private const val MIN_CANDIDATE_VISIBLE_HEIGHT_DP = 30
    private const val MAX_CANDIDATE_VISIBLE_HEIGHT_DP = 300

    private lateinit var preferences: SharedPreferences
    private val gson = Gson()

    var backup_user_dictionary_preference: Boolean
        get() = preferences.getBoolean(BACKUP_USER_DICTIONARY_KEY, true)
        set(value) = preferences.edit {
            it.putBoolean(BACKUP_USER_DICTIONARY_KEY, value)
        }
    private const val LEGACY_SYMBOL_EMOJI_CANDIDATE_ENABLE_KEY =
        "symbol_emoji_candidate_enable_preference"

    private val TIME_SAME_PRONOUNCE_TYPING = Pair("time_same_pronounce_typing_preference", 1000)
    private val FLICK_SENSITIVITY = Pair(FLICK_SENSITIVITY_KEY, 20)
    private val FLICK_THRESHOLD_SHAPE = Pair(
        FLICK_THRESHOLD_SHAPE_KEY,
        FlickThresholdShape.Radial.preferenceValue
    )
    private val LEARN_DICTIONARY_PREFERENCE = Pair("learn_dictionary_preference", true)
    private val USER_DICTIONARY_PREFERENCE = Pair("user_dictionary_preference", true)
    private val USER_DICTIONARY_PREFIX_PREFERENCE = Pair("user_dictionary_prefix_match_number", 2)
    private val USER_TEMPLATE_PREFERENCE = Pair("user_template_preference", true)
    private val SYSTEM_NGRAM_DICTIONARY_ENABLE_PREFERENCE =
        Pair("system_ngram_dictionary_enable_preference", true)
    private val CUSTOM_NGRAM_DICTIONARY_ENABLE_PREFERENCE =
        Pair("custom_ngram_dictionary_enable_preference", true)
    private val SHOW_DICTIONARY_CANDIDATE_LABELS_PREFERENCE =
        Pair("show_dictionary_candidate_labels_preference", false)
    private val HENTAIGANA_CANDIDATE_ENABLE_PREFERENCE =
        Pair(HENTAIGANA_CANDIDATE_ENABLE_KEY, false)
    private val NG_WORD_ENABLE_PREFERENCE = Pair("ng_word_enable_preference", false)
    private val N_BEST_PREFERENCE = Pair("n_best_preference", 4)
    private val CONVERSION_BEAM_WIDTH_PREFERENCE = Pair("conversion_beam_width_preference", 20)
    private val JAPANESE_PREDICTION_ENABLE_PREFERENCE =
        Pair("japanese_prediction_enable_preference", false)
    private val ENGLISH_PREDICTION_ENABLE_PREFERENCE =
        Pair("english_prediction_enable_preference", false)
    private val SYSTEM_DICTIONARY_PREDICTION_ENABLE_PREFERENCE =
        Pair("system_dictionary_prediction_enable_preference", true)
    private val PREDICTION_MINIMUM_INPUT_LENGTH_PREFERENCE =
        Pair("prediction_minimum_input_length_preference", 3)
    private val SYSTEM_PREDICTION_CANDIDATE_LIMIT_PREFERENCE =
        Pair("system_prediction_candidate_limit_preference", 4)
    private val PREDICTION_LOOKAHEAD_CHARACTER_COUNT_PREFERENCE =
        Pair("prediction_lookahead_preference", PREDICTION_LOOKAHEAD_CHARACTER_COUNT_DEFAULT)
    private val PREDICTION_AGGRESSIVENESS_PREFERENCE =
        Pair("prediction_aggressiveness_preference", "standard")
    private val READING_CORRECTION_PREDICTION_ENABLE_PREFERENCE =
        Pair("reading_correction_prediction_enable_preference", true)
    private val EXTERNAL_MOZC_PREDICTION_ENABLE_PREFERENCE =
        Pair("external_mozc_prediction_enable_preference", true)
    private val SYMBOL_EMOJI_PREDICTION_ENABLE_PREFERENCE =
        Pair("symbol_emoji_prediction_enable_preference", true)
    private val SYMBOL_CANDIDATE_ENABLE_PREFERENCE =
        Pair("symbol_candidate_enable_preference", true)
    private val EMOJI_CANDIDATE_ENABLE_PREFERENCE =
        Pair("emoji_candidate_enable_preference", true)

    private val TENKEY_USE_THREE_STATE_KEYBOARD_PREFERENCE =
        Pair("tenkey_use_three_state_keyboard_preference", true)

    private val TENKEY_SWITCH_NUMBER_TO_QWERTY_NUMBER_PREFERENCE =
        Pair("tenkey_switch_number_to_qwerty_number_preference", false)

    private val TENKEY_KEYMAP_GUIDE_PREFERENCE =
        Pair(TENKEY_KEYMAP_GUIDE_JAPANESE_KEY, false)
    private val TENKEY_KEYMAP_GUIDE_ENGLISH_PREFERENCE =
        Pair(TENKEY_KEYMAP_GUIDE_ENGLISH_KEY, false)
    private val TENKEY_KEYMAP_GUIDE_NUMBER_PREFERENCE =
        Pair(TENKEY_KEYMAP_GUIDE_NUMBER_KEY, false)

    private val QWERTY_ENABLE_FLICK_UP_WINDOW = Pair("qwerty_enable_flick_up_preference", false)

    private val QWERTY_ENABLE_FLICK_DOWN_WINDOW = Pair("qwerty_enable_flick_down_preference", false)

    private val QWERTY_SHOW_POPUP_WINDOW = Pair("qwerty_show_popup_window_preference", true)

    private val KEY_POPUP_USE_CUSTOM_COLOR =
        Pair("key_popup_use_custom_color_preference", false)
    private val KEY_POPUP_BACKGROUND_COLOR =
        Pair("key_popup_background_color_preference", Color.WHITE)
    private val KEY_POPUP_TEXT_COLOR =
        Pair("key_popup_text_color_preference", Color.BLACK)

    private val TENKEY_POPUP_SIZE_SCALE_PERCENT =
        Pair("tenkey_popup_size_scale_percent_preference", 100)
    private val TENKEY_POPUP_TEXT_SIZE_SP = Pair("tenkey_popup_text_size_sp_preference", 28.0f)

    private val QWERTY_KEY_PREVIEW_POPUP_SIZE_SCALE_PERCENT =
        Pair("qwerty_key_preview_popup_size_scale_percent_preference", 100)
    private val QWERTY_KEY_PREVIEW_POPUP_TEXT_SIZE_SP =
        Pair("qwerty_key_preview_popup_text_size_sp_preference", 28.0f)
    private val QWERTY_VARIATION_POPUP_SIZE_SCALE_PERCENT =
        Pair("qwerty_variation_popup_size_scale_percent_preference", 100)
    private val QWERTY_VARIATION_POPUP_TEXT_SIZE_SP =
        Pair("qwerty_variation_popup_text_size_sp_preference", 28.0f)

    private val CANDIDATE_IN_PASSWORD_COMPOSE = Pair("password_compose_preference", false)

    private val TYPE_NULL_INPUT_BEHAVIOR = Pair("type_null_input_behavior_preference", "default")

    private val QWERTY_SHOW_KUTOUTEN_BUTTONS =
        Pair("qwerty_show_kutouten_buttons_preference", false)

    private val CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE =
        Pair("candidate_view_height_dp_landscape_preference", 30)
    private val CANDIDATE_VIEW_EMPTY_HEIGHT_DP_LANDSCAPE =
        Pair("candidate_view_empty_height_dp_landscape_preference", 30)

    private val TOGGLE_INPUT_ENABLE = Pair(TOGGLE_INPUT_ENABLE_KEY, false)
    private val FLICK_EDITOR_PREVIEW = Pair(FLICK_EDITOR_PREVIEW_KEY, false)
    private val SPACE_HANKAKU_ENABLE = Pair("space_key_preference", true)
    private val LEGACY_LIVE_CONVERSION_KEYS = listOf(
        "live_conversion_preference",
        "live_conversion_start_length_preference",
        "live_conversion_candidate_yomi_preference",
    )

    private val DELETE_KEY_HIGH_LIGHT = Pair("henkan_delete_key_action_preference", true)

    private val defaultKeyboardOrderJson = gson.toJson(
        listOf(KeyboardType.TENKEY)
    )
    private val KEYBOARD_ORDER = Pair("keyboard_order_preference", defaultKeyboardOrderJson)
    private val SETTING_HOME_FREQUENT_KEYS =
        Pair("setting_home_frequent_keys_preference", "")
    private val SETTING_USE_NEW_HOME_SCREEN =
        Pair("setting_use_new_home_screen_preference", true)

    private val defaultCandidateTabJson = gson.toJson(
        listOf(
            CandidateTab.PREDICTION,
            CandidateTab.CONVERSION,
            CandidateTab.EISUKANA,
        )
    )

    private val CANDIDATE_TAB_ORDER_PREFERENCE =
        Pair("candidate_tab_preference", defaultCandidateTabJson)

    private val CANDIDATE_COLUMN_PREFERENCE = Pair("candidate_column_preference", "1")
    private val CANDIDATE_COLUMN_LANDSCAPE_PREFERENCE =
        Pair("candidate_column_landscape_preference", "1")

    private val APP_THEME_SEED_COLOR = Pair("app_theme_seed_color_preference", 0x00000000)

    private val KEYBOARD_THEME_MODE =
        Pair("keyboard_theme_mode_preference", "default") // default, light, dark
    private val KEYBOARD_COLOR_SCHEME =
        Pair(
            "keyboard_color_scheme_preference",
            JasmineThemePalettePolicy.COLOR_SCHEME_JASMINE,
        ) // jasmine, monochrome

    val DEFAULT_CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS = listOf(
        "()",
        "[]",
        "{}",
        "<>",
        "「」",
        "（）",
        "［］",
        "｛｝",
        "＜＞",
        "〔〕",
        "〘〙",
        "〚〛",
        "〈〉",
        "《》",
        "«»",
        "‹›",
        "『』",
        "【】"
    )
    private val CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS_PREFERENCE = Pair(
        "cursor_move_after_commit_target_pairs_preference",
        gson.toJson(DEFAULT_CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS)
    )

    private val CANDIDATE_VIEW_HEIGHT_DP = Pair("candidate_view_height_dp_preference", 46)
    private val CANDIDATE_VIEW_EMPTY_HEIGHT_DP =
        Pair("candidate_view_empty_height_dp_preference", 46)
    private val CANDIDATE_VIEW_HEIGHT_PORTRAIT_COLUMN_1_DP =
        Pair("candidate_view_height_portrait_column_1_dp_preference", 46)
    private val CANDIDATE_VIEW_HEIGHT_PORTRAIT_COLUMN_2_DP =
        Pair("candidate_view_height_portrait_column_2_dp_preference", 46)
    private val CANDIDATE_VIEW_HEIGHT_PORTRAIT_COLUMN_3_DP =
        Pair("candidate_view_height_portrait_column_3_dp_preference", 46)
    private val CANDIDATE_VIEW_HEIGHT_LANDSCAPE_COLUMN_1_DP =
        Pair("candidate_view_height_landscape_column_1_dp_preference", 30)
    private val CANDIDATE_VIEW_HEIGHT_LANDSCAPE_COLUMN_2_DP =
        Pair("candidate_view_height_landscape_column_2_dp_preference", 30)
    private val CANDIDATE_VIEW_HEIGHT_LANDSCAPE_COLUMN_3_DP =
        Pair("candidate_view_height_landscape_column_3_dp_preference", 30)
    private val CANDIDATE_DEFAULT_HEIGHT_PORTRAIT_COLUMN_1_DP =
        Pair("candidate_default_height_portrait_column_1_dp_preference", 110)
    private val CANDIDATE_DEFAULT_HEIGHT_PORTRAIT_COLUMN_2_DP =
        Pair("candidate_default_height_portrait_column_2_dp_preference", 120)
    private val CANDIDATE_DEFAULT_HEIGHT_PORTRAIT_COLUMN_3_DP =
        Pair("candidate_default_height_portrait_column_3_dp_preference", 160)
    private val CANDIDATE_DEFAULT_HEIGHT_LANDSCAPE_COLUMN_1_DP =
        Pair("candidate_default_height_landscape_column_1_dp_preference", 60)
    private val CANDIDATE_DEFAULT_HEIGHT_LANDSCAPE_COLUMN_2_DP =
        Pair("candidate_default_height_landscape_column_2_dp_preference", 90)
    private val CANDIDATE_DEFAULT_HEIGHT_LANDSCAPE_COLUMN_3_DP =
        Pair("candidate_default_height_landscape_column_3_dp_preference", 120)
    private val CANDIDATE_HEIGHT_PER_COLUMN_MIGRATED =
        Pair("candidate_height_per_column_migrated_preference", false)

    private val PHYSICAL_KEYBOARD_INPUT_MODE_PREFERENCE =
        Pair("physical_keyboard_input_mode_preference", "romaji")

    private val ROMAJI_MAP_DATA_VERSION = Pair("romaji_map_data_version", 0)

    private val QWERTY_KEY_VERTICAL_MARGIN = Pair("qwerty_key_vertical_margin_preference", 5.0f)
    private val QWERTY_KEY_HORIZONTAL_GAP = Pair("qwerty_key_horizontal_gap_preference", 2.0f)
    private val QWERTY_KEY_INDENT_LARGE = Pair("qwerty_key_indent_large_preference", 23.0f)
    private val QWERTY_KEY_INDENT_SMALL = Pair("qwerty_key_indent_small_preference", 9.0f)
    private val QWERTY_KEY_SIDE_MARGIN = Pair("qwerty_key_side_margin_preference", 4.0f)
    private val QWERTY_KEY_TEXT_SIZE = Pair("qwerty_key_text_size_preference", 18.0f)
    private val QWERTY_SYMBOL_KEYMAP_TEXT_SIZE =
        Pair("qwerty_symbol_keymap_text_size_preference", 9.0f)
    private val QWERTY_SPECIAL_KEY_TEXT_SIZE = Pair("special_key_text_size_preference", 12.0f)
    private val QWERTY_SPECIAL_KEY_ICON_SIZE =
        Pair("qwerty_special_key_icon_size_preference", 18.0f)

    private val LIQUID_GLASS_ENABLE = Pair("liquid_glass_preference", false)
    private val LIQUID_GLASS_KEY_ALPHA = Pair("liquid_glass_key_alpha_preference", 255)

    private val LEARN_FIRST_CANDIDATE_DICTIONARY_PREFERENCE =
        Pair("learn_first_candidate_dictionary_preference", false)

    private val LEARN_DICTIONARY_ALLOW_MIXED_SYMBOLS_NUMBERS_PREFERENCE =
        Pair("learn_dictionary_allow_mixed_symbols_numbers_preference", true)

    private val ENABLE_PREDICTION_SEARCH_LEARN_DICTIONARY_PREFERENCE =
        Pair("enable_prediction_search_learn_dictionary_preference", false)

    private val LEARN_PREDICTION_PREFERENCE = Pair("learn_prediction_preference", 4)
    private val LEARN_PREDICTION_CANDIDATE_LIMIT_PREFERENCE =
        Pair("learn_dictionary_prediction_candidate_limit_preference", 4)
    private val USER_DICTIONARY_PREDICTION_CANDIDATE_LIMIT_PREFERENCE =
        Pair("user_dictionary_prediction_candidate_limit_preference", 4)

    private val QWERTY_SWITCH_NUMBER_KEY_WITHOUT_NUMBER_PREFERENCE =
        Pair("qwerty_switch_number_key_without_number_preference", false)

    private val SAVE_LAST_USED_KEYBOARD = Pair("save_last_used_keyboard", false)
    private val SAVE_LAST_USED_KEYBOARD_POSITION = Pair("save_last_used_keyboard_int", 0)

    private val TYPO_CORRECTION_JA_FLICK =
        Pair("enable_typo_correction_japanese_flick_keyboard_preference", false)

    private val CUSTOM_ROMAJI_ZENKAKU_CONVERSION_ENABLE_PREFERENCE =
        Pair("custom_romaji_zenkaku_conversion_enable_preference", true)

    private val TYPO_CORRECTION_JA_FLICK_OFFSET_SCORE_PREFERENCE =
        Pair("enable_typo_correction_japanese_flick_keyboard_offset_score_preference", 3000)

    fun init(context: Context) {
        preferences = PreferenceManager.getDefaultSharedPreferences(context)
        migratePredictionLookaheadPreferenceIfNeeded()
        migrateSymbolEmojiCandidatePreferenceIfNeeded()
        removeLegacyLiveConversionPreferencesIfNeeded()
    }

    fun removeLegacyLiveConversionPreferencesIfNeeded() {
        val existingKeys = LEGACY_LIVE_CONVERSION_KEYS.filter { preferences.contains(it) }
        if (existingKeys.isEmpty()) return
        preferences.edit { editor ->
            existingKeys.forEach { editor.remove(it) }
        }
    }

    fun migrateSymbolEmojiCandidatePreferenceIfNeeded() {
        if (!preferences.contains(LEGACY_SYMBOL_EMOJI_CANDIDATE_ENABLE_KEY)) return
        val legacyValue = preferences.getBoolean(
            LEGACY_SYMBOL_EMOJI_CANDIDATE_ENABLE_KEY,
            true,
        )
        preferences.edit {
            if (!preferences.contains(SYMBOL_CANDIDATE_ENABLE_PREFERENCE.first)) {
                it.putBoolean(SYMBOL_CANDIDATE_ENABLE_PREFERENCE.first, legacyValue)
            }
            if (!preferences.contains(EMOJI_CANDIDATE_ENABLE_PREFERENCE.first)) {
                it.putBoolean(EMOJI_CANDIDATE_ENABLE_PREFERENCE.first, legacyValue)
            }
            it.remove(LEGACY_SYMBOL_EMOJI_CANDIDATE_ENABLE_KEY)
        }
    }

    private inline fun SharedPreferences.edit(operation: (SharedPreferences.Editor) -> Unit) {
        val editor = edit()
        operation(editor)
        editor.apply()
    }

    private fun normalizeCursorMoveTargetPair(value: String): String? {
        val trimmed = value.trim()
        return if (trimmed.length == 2) trimmed else null
    }

    private fun readIntPreference(key: String, defaultValue: Int): Int {
        return runCatching {
            preferences.getInt(key, defaultValue)
        }.getOrDefault(defaultValue)
    }

    private fun normalizeCandidateColumn(column: String): String =
        if (column in setOf("1", "2", "3")) column else "1"

    private fun candidateHeightPreferenceFor(
        isLandscape: Boolean,
        column: String
    ): Pair<String, Int> {
        return when (normalizeCandidateColumn(column)) {
            "2" -> if (isLandscape) {
                CANDIDATE_VIEW_HEIGHT_LANDSCAPE_COLUMN_2_DP
            } else {
                CANDIDATE_VIEW_HEIGHT_PORTRAIT_COLUMN_2_DP
            }

            "3" -> if (isLandscape) {
                CANDIDATE_VIEW_HEIGHT_LANDSCAPE_COLUMN_3_DP
            } else {
                CANDIDATE_VIEW_HEIGHT_PORTRAIT_COLUMN_3_DP
            }

            else -> if (isLandscape) {
                CANDIDATE_VIEW_HEIGHT_LANDSCAPE_COLUMN_1_DP
            } else {
                CANDIDATE_VIEW_HEIGHT_PORTRAIT_COLUMN_1_DP
            }
        }
    }

    private fun candidateDefaultHeightPreferenceFor(
        isLandscape: Boolean,
        column: String
    ): Pair<String, Int> {
        return when (normalizeCandidateColumn(column)) {
            "2" -> if (isLandscape) {
                CANDIDATE_DEFAULT_HEIGHT_LANDSCAPE_COLUMN_2_DP
            } else {
                CANDIDATE_DEFAULT_HEIGHT_PORTRAIT_COLUMN_2_DP
            }

            "3" -> if (isLandscape) {
                CANDIDATE_DEFAULT_HEIGHT_LANDSCAPE_COLUMN_3_DP
            } else {
                CANDIDATE_DEFAULT_HEIGHT_PORTRAIT_COLUMN_3_DP
            }

            else -> if (isLandscape) {
                CANDIDATE_DEFAULT_HEIGHT_LANDSCAPE_COLUMN_1_DP
            } else {
                CANDIDATE_DEFAULT_HEIGHT_PORTRAIT_COLUMN_1_DP
            }
        }
    }

    var tenkey_use_three_state_keyboard_preference: Boolean
        get() = preferences.getBoolean(
            TENKEY_USE_THREE_STATE_KEYBOARD_PREFERENCE.first,
            TENKEY_USE_THREE_STATE_KEYBOARD_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(TENKEY_USE_THREE_STATE_KEYBOARD_PREFERENCE.first, value)
        }

    var tenkey_switch_number_to_qwerty_number_preference: Boolean
        get() = preferences.getBoolean(
            TENKEY_SWITCH_NUMBER_TO_QWERTY_NUMBER_PREFERENCE.first,
            TENKEY_SWITCH_NUMBER_TO_QWERTY_NUMBER_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(TENKEY_SWITCH_NUMBER_TO_QWERTY_NUMBER_PREFERENCE.first, value)
        }

    var tenkey_keymap_guide_layout: Boolean?
        get() = preferences.getBoolean(
            TENKEY_KEYMAP_GUIDE_PREFERENCE.first, TENKEY_KEYMAP_GUIDE_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(TENKEY_KEYMAP_GUIDE_PREFERENCE.first, value ?: false)
        }

    var tenkey_keymap_guide_english: Boolean
        get() = preferences.getBoolean(
            TENKEY_KEYMAP_GUIDE_ENGLISH_PREFERENCE.first,
            TENKEY_KEYMAP_GUIDE_ENGLISH_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(TENKEY_KEYMAP_GUIDE_ENGLISH_PREFERENCE.first, value)
        }

    var tenkey_keymap_guide_number: Boolean
        get() = preferences.getBoolean(
            TENKEY_KEYMAP_GUIDE_NUMBER_PREFERENCE.first,
            TENKEY_KEYMAP_GUIDE_NUMBER_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(TENKEY_KEYMAP_GUIDE_NUMBER_PREFERENCE.first, value)
        }

    var qwerty_enable_flick_up_preference: Boolean?
        get() = preferences.getBoolean(
            QWERTY_ENABLE_FLICK_UP_WINDOW.first, QWERTY_ENABLE_FLICK_UP_WINDOW.second
        )
        set(value) = preferences.edit {
            it.putBoolean(QWERTY_ENABLE_FLICK_UP_WINDOW.first, value ?: false)
        }

    var qwerty_enable_flick_down_preference: Boolean?
        get() = preferences.getBoolean(
            QWERTY_ENABLE_FLICK_DOWN_WINDOW.first, QWERTY_ENABLE_FLICK_DOWN_WINDOW.second
        )
        set(value) = preferences.edit {
            it.putBoolean(QWERTY_ENABLE_FLICK_DOWN_WINDOW.first, value ?: false)
        }


    var qwerty_show_popup_window: Boolean?
        get() = preferences.getBoolean(
            QWERTY_SHOW_POPUP_WINDOW.first, QWERTY_SHOW_POPUP_WINDOW.second
        )
        set(value) = preferences.edit {
            it.putBoolean(QWERTY_SHOW_POPUP_WINDOW.first, value ?: true)
        }

    var key_popup_use_custom_color: Boolean
        get() = preferences.getBoolean(
            KEY_POPUP_USE_CUSTOM_COLOR.first,
            KEY_POPUP_USE_CUSTOM_COLOR.second
        )
        set(value) = preferences.edit {
            it.putBoolean(KEY_POPUP_USE_CUSTOM_COLOR.first, value)
        }

    var key_popup_background_color: Int
        get() = readIntPreference(
            KEY_POPUP_BACKGROUND_COLOR.first,
            KEY_POPUP_BACKGROUND_COLOR.second
        )
        set(value) = preferences.edit {
            it.putInt(KEY_POPUP_BACKGROUND_COLOR.first, value)
        }

    var key_popup_text_color: Int
        get() = readIntPreference(KEY_POPUP_TEXT_COLOR.first, KEY_POPUP_TEXT_COLOR.second)
        set(value) = preferences.edit {
            it.putInt(KEY_POPUP_TEXT_COLOR.first, value)
        }

    var show_candidates_password_compose: Boolean?
        get() = preferences.getBoolean(
            CANDIDATE_IN_PASSWORD_COMPOSE.first, CANDIDATE_IN_PASSWORD_COMPOSE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(CANDIDATE_IN_PASSWORD_COMPOSE.first, value ?: false)
        }

    var type_null_input_behavior_preference: String?
        get() = preferences.getString(
            TYPE_NULL_INPUT_BEHAVIOR.first,
            TYPE_NULL_INPUT_BEHAVIOR.second
        )
        set(value) = preferences.edit {
            it.putString(TYPE_NULL_INPUT_BEHAVIOR.first, value ?: TYPE_NULL_INPUT_BEHAVIOR.second)
        }

    var qwerty_show_kutouten_buttons: Boolean?
        get() = preferences.getBoolean(
            QWERTY_SHOW_KUTOUTEN_BUTTONS.first, QWERTY_SHOW_KUTOUTEN_BUTTONS.second
        )
        set(value) = preferences.edit {
            it.putBoolean(QWERTY_SHOW_KUTOUTEN_BUTTONS.first, value ?: false)
        }

    var keyboard_order: List<KeyboardType>
        get() {
            val json = preferences.getString(KEYBOARD_ORDER.first, KEYBOARD_ORDER.second)
            val type = object : TypeToken<List<KeyboardType?>>() {}.type
            return runCatching {
                gson.fromJson<List<KeyboardType?>>(json, type)
                    .orEmpty()
                    .filterNotNull()
                    .ifEmpty { listOf(KeyboardType.TENKEY) }
            }.getOrElse {
                listOf(KeyboardType.TENKEY)
            }
        }
        set(value) = preferences.edit {
            val json = gson.toJson(value)
            it.putString(KEYBOARD_ORDER.first, json)
        }

    var setting_home_frequent_keys: List<String>
        get() {
            val json = preferences.getString(
                SETTING_HOME_FREQUENT_KEYS.first,
                SETTING_HOME_FREQUENT_KEYS.second
            )
            if (json.isNullOrBlank()) return emptyList()
            val type = object : TypeToken<List<String>>() {}.type
            return runCatching {
                gson.fromJson<List<String>>(json, type)
                    .orEmpty()
                    .filter { it.isNotBlank() }
                    .distinct()
            }.getOrDefault(emptyList())
        }
        set(value) = preferences.edit {
            it.putString(
                SETTING_HOME_FREQUENT_KEYS.first,
                gson.toJson(value.filter { key -> key.isNotBlank() }.distinct())
            )
        }

    val has_setting_home_frequent_keys: Boolean
        get() = preferences.contains(SETTING_HOME_FREQUENT_KEYS.first)

    var setting_use_new_home_screen_preference: Boolean
        get() = preferences.getBoolean(
            SETTING_USE_NEW_HOME_SCREEN.first,
            SETTING_USE_NEW_HOME_SCREEN.second
        )
        set(value) = preferences.edit {
            it.putBoolean(SETTING_USE_NEW_HOME_SCREEN.first, value)
        }

    var candidate_tab_order: List<CandidateTab>
        get() {
            val json = preferences.getString(
                CANDIDATE_TAB_ORDER_PREFERENCE.first,
                CANDIDATE_TAB_ORDER_PREFERENCE.second
            )
            val type = object : TypeToken<List<CandidateTab>>() {}.type
            return gson.fromJson(json, type)
        }
        set(value) = preferences.edit {
            val json = gson.toJson(value)
            it.putString(CANDIDATE_TAB_ORDER_PREFERENCE.first, json)
        }

    var ng_word_preference: Boolean?
        get() = preferences.getBoolean(
            NG_WORD_ENABLE_PREFERENCE.first, NG_WORD_ENABLE_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(NG_WORD_ENABLE_PREFERENCE.first, value ?: false)
        }

    var flick_sensitivity_preference: Int?
        get() = preferences.getInt(
            FLICK_SENSITIVITY.first, FLICK_SENSITIVITY.second
        )
        set(value) = preferences.edit {
            it.putInt(FLICK_SENSITIVITY.first, value ?: 20)
        }

    var flick_threshold_shape_preference: String
        get() = preferences.getString(
            FLICK_THRESHOLD_SHAPE.first,
            FLICK_THRESHOLD_SHAPE.second
        ) ?: FLICK_THRESHOLD_SHAPE.second
        set(value) = preferences.edit {
            it.putString(
                FLICK_THRESHOLD_SHAPE.first,
                FlickThresholdShape.fromPreferenceValue(value).preferenceValue
            )
        }

    var n_best_preference: Int?
        get() = preferences.getInt(
            N_BEST_PREFERENCE.first, N_BEST_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putInt(N_BEST_PREFERENCE.first, value ?: 4)
        }

    var conversion_beam_width_preference: Int
        get() = preferences.getInt(
            CONVERSION_BEAM_WIDTH_PREFERENCE.first,
            CONVERSION_BEAM_WIDTH_PREFERENCE.second,
        ).coerceIn(1, 100)
        set(value) = preferences.edit {
            it.putInt(CONVERSION_BEAM_WIDTH_PREFERENCE.first, value.coerceIn(1, 100))
        }

    var japanese_prediction_enable_preference: Boolean
        get() = preferences.getBoolean(
            JAPANESE_PREDICTION_ENABLE_PREFERENCE.first,
            JAPANESE_PREDICTION_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(JAPANESE_PREDICTION_ENABLE_PREFERENCE.first, value)
        }

    var english_prediction_enable_preference: Boolean
        get() = preferences.getBoolean(
            ENGLISH_PREDICTION_ENABLE_PREFERENCE.first,
            ENGLISH_PREDICTION_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(ENGLISH_PREDICTION_ENABLE_PREFERENCE.first, value)
        }

    var system_dictionary_prediction_enable_preference: Boolean
        get() = preferences.getBoolean(
            SYSTEM_DICTIONARY_PREDICTION_ENABLE_PREFERENCE.first,
            SYSTEM_DICTIONARY_PREDICTION_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(SYSTEM_DICTIONARY_PREDICTION_ENABLE_PREFERENCE.first, value)
        }

    var prediction_minimum_input_length_preference: Int
        get() = preferences.getInt(
            PREDICTION_MINIMUM_INPUT_LENGTH_PREFERENCE.first,
            PREDICTION_MINIMUM_INPUT_LENGTH_PREFERENCE.second,
        ).coerceIn(3, 8)
        set(value) = preferences.edit {
            it.putInt(PREDICTION_MINIMUM_INPUT_LENGTH_PREFERENCE.first, value.coerceIn(3, 8))
        }

    var system_prediction_candidate_limit_preference: Int
        get() = preferences.getInt(
            SYSTEM_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.first,
            SYSTEM_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.second,
        ).coerceIn(1, 16)
        set(value) = preferences.edit {
            it.putInt(SYSTEM_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.first, value.coerceIn(1, 16))
        }

    var prediction_lookahead_character_count_preference: Int
        get() = when (
            val storedValue = preferences.all[PREDICTION_LOOKAHEAD_CHARACTER_COUNT_PREFERENCE.first]
        ) {
            is Number -> storedValue.toInt()
            is String -> legacyPredictionLookaheadCharacterCount(storedValue)
            else -> PREDICTION_LOOKAHEAD_CHARACTER_COUNT_PREFERENCE.second
        }.coerceIn(
            PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MIN,
            PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MAX,
        )
        set(value) = preferences.edit {
            it.putInt(
                PREDICTION_LOOKAHEAD_CHARACTER_COUNT_PREFERENCE.first,
                value.coerceIn(
                    PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MIN,
                    PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MAX,
                ),
            )
        }

    fun migratePredictionLookaheadPreferenceIfNeeded() {
        val key = PREDICTION_LOOKAHEAD_CHARACTER_COUNT_PREFERENCE.first
        val storedValue = preferences.all[key] ?: return
        val normalizedValue = when (storedValue) {
            is Number -> storedValue.toInt()
            is String -> legacyPredictionLookaheadCharacterCount(storedValue)
            else -> PREDICTION_LOOKAHEAD_CHARACTER_COUNT_PREFERENCE.second
        }.coerceIn(
            PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MIN,
            PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MAX,
        )
        if (storedValue !is Int || storedValue != normalizedValue) {
            preferences.edit { it.putInt(key, normalizedValue) }
        }
    }

    private fun legacyPredictionLookaheadCharacterCount(value: String): Int =
        when (value) {
            "short" -> 1
            "standard" -> PREDICTION_LOOKAHEAD_CHARACTER_COUNT_DEFAULT
            "long" -> PREDICTION_LOOKAHEAD_CHARACTER_COUNT_MAX
            else -> value.toIntOrNull() ?: PREDICTION_LOOKAHEAD_CHARACTER_COUNT_DEFAULT
        }

    var prediction_aggressiveness_preference: String
        get() = preferences.getString(
            PREDICTION_AGGRESSIVENESS_PREFERENCE.first,
            PREDICTION_AGGRESSIVENESS_PREFERENCE.second,
        ) ?: PREDICTION_AGGRESSIVENESS_PREFERENCE.second
        set(value) = preferences.edit {
            it.putString(PREDICTION_AGGRESSIVENESS_PREFERENCE.first, value)
        }

    var reading_correction_prediction_enable_preference: Boolean
        get() = preferences.getBoolean(
            READING_CORRECTION_PREDICTION_ENABLE_PREFERENCE.first,
            READING_CORRECTION_PREDICTION_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(READING_CORRECTION_PREDICTION_ENABLE_PREFERENCE.first, value)
        }

    var external_mozc_prediction_enable_preference: Boolean
        get() = preferences.getBoolean(
            EXTERNAL_MOZC_PREDICTION_ENABLE_PREFERENCE.first,
            EXTERNAL_MOZC_PREDICTION_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(EXTERNAL_MOZC_PREDICTION_ENABLE_PREFERENCE.first, value)
        }

    var symbol_emoji_prediction_enable_preference: Boolean
        get() = preferences.getBoolean(
            SYMBOL_EMOJI_PREDICTION_ENABLE_PREFERENCE.first,
            SYMBOL_EMOJI_PREDICTION_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(SYMBOL_EMOJI_PREDICTION_ENABLE_PREFERENCE.first, value)
        }

    var symbol_candidate_enable_preference: Boolean
        get() = preferences.getBoolean(
            SYMBOL_CANDIDATE_ENABLE_PREFERENCE.first,
            SYMBOL_CANDIDATE_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(SYMBOL_CANDIDATE_ENABLE_PREFERENCE.first, value)
        }

    var emoji_candidate_enable_preference: Boolean
        get() = preferences.getBoolean(
            EMOJI_CANDIDATE_ENABLE_PREFERENCE.first,
            EMOJI_CANDIDATE_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(EMOJI_CANDIDATE_ENABLE_PREFERENCE.first, value)
        }

    var learn_dictionary_preference: Boolean?
        get() = preferences.getBoolean(
            LEARN_DICTIONARY_PREFERENCE.first, LEARN_DICTIONARY_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(LEARN_DICTIONARY_PREFERENCE.first, value ?: true)
        }

    var user_dictionary_preference: Boolean?
        get() = preferences.getBoolean(
            USER_DICTIONARY_PREFERENCE.first, USER_DICTIONARY_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(USER_DICTIONARY_PREFERENCE.first, value ?: true)
        }

    var user_dictionary_prefix_match_number_preference: Int?
        get() = preferences.getInt(
            USER_DICTIONARY_PREFIX_PREFERENCE.first, USER_DICTIONARY_PREFIX_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putInt(USER_DICTIONARY_PREFIX_PREFERENCE.first, value ?: 2)
        }

    var user_dictionary_prediction_candidate_limit_preference: Int
        get() = preferences.getInt(
            USER_DICTIONARY_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.first,
            USER_DICTIONARY_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.second,
        ).coerceIn(1, 8)
        set(value) = preferences.edit {
            it.putInt(
                USER_DICTIONARY_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.first,
                value.coerceIn(1, 8),
            )
        }

    var user_template_preference: Boolean?
        get() = preferences.getBoolean(
            USER_TEMPLATE_PREFERENCE.first, USER_TEMPLATE_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(USER_TEMPLATE_PREFERENCE.first, value ?: true)
        }

    var system_ngram_dictionary_enable_preference: Boolean
        get() = preferences.getBoolean(
            SYSTEM_NGRAM_DICTIONARY_ENABLE_PREFERENCE.first,
            SYSTEM_NGRAM_DICTIONARY_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(SYSTEM_NGRAM_DICTIONARY_ENABLE_PREFERENCE.first, value)
        }

    var custom_ngram_dictionary_enable_preference: Boolean
        get() = preferences.getBoolean(
            CUSTOM_NGRAM_DICTIONARY_ENABLE_PREFERENCE.first,
            CUSTOM_NGRAM_DICTIONARY_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(CUSTOM_NGRAM_DICTIONARY_ENABLE_PREFERENCE.first, value)
        }

    var show_dictionary_candidate_labels_preference: Boolean
        get() = preferences.getBoolean(
            SHOW_DICTIONARY_CANDIDATE_LABELS_PREFERENCE.first,
            SHOW_DICTIONARY_CANDIDATE_LABELS_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(SHOW_DICTIONARY_CANDIDATE_LABELS_PREFERENCE.first, value)
        }

    var hentaigana_candidate_enable_preference: Boolean
        get() = preferences.getBoolean(
            HENTAIGANA_CANDIDATE_ENABLE_PREFERENCE.first,
            HENTAIGANA_CANDIDATE_ENABLE_PREFERENCE.second,
        )
        set(value) = preferences.edit {
            it.putBoolean(HENTAIGANA_CANDIDATE_ENABLE_PREFERENCE.first, value)
        }

    var time_same_pronounce_typing_preference: Int?
        get() = preferences.getInt(
            TIME_SAME_PRONOUNCE_TYPING.first, TIME_SAME_PRONOUNCE_TYPING.second
        )
        set(value) = preferences.edit {
            it.putInt(TIME_SAME_PRONOUNCE_TYPING.first, value ?: 1000)
        }

    var candidate_view_height_dp_landscape: Int?
        get() = preferences.getInt(
            CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.first, CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.second
        )
        set(value) = preferences.edit {
            it.putInt(
                CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.first,
                value ?: CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.second
            )
        }

    var candidate_view_empty_height_dp_landscape: Int?
        get() = preferences.getInt(
            CANDIDATE_VIEW_EMPTY_HEIGHT_DP_LANDSCAPE.first,
            CANDIDATE_VIEW_EMPTY_HEIGHT_DP_LANDSCAPE.second
        )
        set(value) = preferences.edit {
            it.putInt(
                CANDIDATE_VIEW_EMPTY_HEIGHT_DP_LANDSCAPE.first,
                value ?: CANDIDATE_VIEW_EMPTY_HEIGHT_DP_LANDSCAPE.second
            )
        }

    var toggle_input_enable_preference: Boolean
        get() = preferences.getBoolean(TOGGLE_INPUT_ENABLE.first, TOGGLE_INPUT_ENABLE.second)
        set(value) = preferences.edit {
            it.putBoolean(TOGGLE_INPUT_ENABLE.first, value)
        }

    var flick_editor_preview_preference: Boolean
        get() = preferences.getBoolean(
            FLICK_EDITOR_PREVIEW.first,
            FLICK_EDITOR_PREVIEW.second
        )
        set(value) = preferences.edit {
            it.putBoolean(FLICK_EDITOR_PREVIEW.first, value)
        }

    var space_hankaku_preference: Boolean?
        get() = preferences.getBoolean(SPACE_HANKAKU_ENABLE.first, SPACE_HANKAKU_ENABLE.second)
        set(value) = preferences.edit {
            it.putBoolean(SPACE_HANKAKU_ENABLE.first, value ?: true)
        }

    var delete_key_high_light_preference: Boolean?
        get() = preferences.getBoolean(DELETE_KEY_HIGH_LIGHT.first, DELETE_KEY_HIGH_LIGHT.second)
        set(value) = preferences.edit {
            it.putBoolean(DELETE_KEY_HIGH_LIGHT.first, value ?: true)
        }

    var candidate_view_height_dp: Int?
        get() = preferences.getInt(
            CANDIDATE_VIEW_HEIGHT_DP.first, CANDIDATE_VIEW_HEIGHT_DP.second
        )
        set(value) = preferences.edit {
            it.putInt(CANDIDATE_VIEW_HEIGHT_DP.first, value ?: CANDIDATE_VIEW_HEIGHT_DP.second)
        }

    var candidate_view_empty_height_dp: Int?
        get() = preferences.getInt(
            CANDIDATE_VIEW_EMPTY_HEIGHT_DP.first, CANDIDATE_VIEW_EMPTY_HEIGHT_DP.second
        )
        set(value) = preferences.edit {
            it.putInt(
                CANDIDATE_VIEW_EMPTY_HEIGHT_DP.first,
                value ?: CANDIDATE_VIEW_EMPTY_HEIGHT_DP.second
            )
        }

    var candidate_column_preference: String
        get() = preferences.getString(
            CANDIDATE_COLUMN_PREFERENCE.first, CANDIDATE_COLUMN_PREFERENCE.second
        ) ?: "1"
        set(value) = preferences.edit {
            it.putString(CANDIDATE_COLUMN_PREFERENCE.first, value)
        }

    var candidate_column_landscape_preference: String
        get() = preferences.getString(
            CANDIDATE_COLUMN_LANDSCAPE_PREFERENCE.first,
            CANDIDATE_COLUMN_LANDSCAPE_PREFERENCE.second
        ) ?: "1"
        set(value) = preferences.edit {
            it.putString(CANDIDATE_COLUMN_LANDSCAPE_PREFERENCE.first, value)
        }

    fun migrateCandidateHeightPerColumnPreferencesIfNeeded() {
        if (preferences.getBoolean(
                CANDIDATE_HEIGHT_PER_COLUMN_MIGRATED.first,
                CANDIDATE_HEIGHT_PER_COLUMN_MIGRATED.second
            )
        ) {
            return
        }

        val portraitColumn = normalizeCandidateColumn(candidate_column_preference)
        val landscapeColumn = normalizeCandidateColumn(candidate_column_landscape_preference)
        val portraitHeight = (candidate_view_height_dp
            ?: CANDIDATE_VIEW_HEIGHT_DP.second).coerceIn(MIN_CANDIDATE_VISIBLE_HEIGHT_DP, MAX_CANDIDATE_VISIBLE_HEIGHT_DP)
        val landscapeHeight = (candidate_view_height_dp_landscape
            ?: CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.second).coerceIn(MIN_CANDIDATE_VISIBLE_HEIGHT_DP, MAX_CANDIDATE_VISIBLE_HEIGHT_DP)

        preferences.edit { editor ->
            candidateHeightPreferenceFor(isLandscape = false, column = "1").let { editor.putInt(it.first, it.second) }
            candidateHeightPreferenceFor(isLandscape = false, column = "2").let { editor.putInt(it.first, it.second) }
            candidateHeightPreferenceFor(isLandscape = false, column = "3").let { editor.putInt(it.first, it.second) }
            candidateHeightPreferenceFor(isLandscape = true, column = "1").let { editor.putInt(it.first, it.second) }
            candidateHeightPreferenceFor(isLandscape = true, column = "2").let { editor.putInt(it.first, it.second) }
            candidateHeightPreferenceFor(isLandscape = true, column = "3").let { editor.putInt(it.first, it.second) }
            editor.putInt(candidateHeightPreferenceFor(false, portraitColumn).first, portraitHeight)
            editor.putInt(candidateHeightPreferenceFor(true, landscapeColumn).first, landscapeHeight)
            editor.putBoolean(CANDIDATE_HEIGHT_PER_COLUMN_MIGRATED.first, true)
        }
    }

    fun getCandidateVisibleHeightDp(
        isLandscape: Boolean,
        column: String
    ): Int {
        migrateCandidateHeightPerColumnPreferencesIfNeeded()
        val preference = candidateHeightPreferenceFor(isLandscape, normalizeCandidateColumn(column))
        return readIntPreference(preference.first, preference.second)
            .coerceIn(MIN_CANDIDATE_VISIBLE_HEIGHT_DP, MAX_CANDIDATE_VISIBLE_HEIGHT_DP)
    }

    fun setCandidateVisibleHeightDp(
        isLandscape: Boolean,
        column: String,
        heightDp: Int
    ) {
        migrateCandidateHeightPerColumnPreferencesIfNeeded()
        val normalizedColumn = normalizeCandidateColumn(column)
        val clampedHeight = heightDp.coerceIn(
            MIN_CANDIDATE_VISIBLE_HEIGHT_DP,
            MAX_CANDIDATE_VISIBLE_HEIGHT_DP
        )
        val preference = candidateHeightPreferenceFor(isLandscape, normalizedColumn)
        preferences.edit { editor ->
            editor.putInt(preference.first, clampedHeight)
            if (normalizeCandidateColumn(getCandidateColumn(isLandscape)) == normalizedColumn) {
                editor.putInt(
                    if (isLandscape) {
                        CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.first
                    } else {
                        CANDIDATE_VIEW_HEIGHT_DP.first
                    },
                    clampedHeight
                )
            }
        }
    }

    fun getCandidateDefaultVisibleHeightDp(
        isLandscape: Boolean,
        column: String
    ): Int {
        val preference = candidateDefaultHeightPreferenceFor(
            isLandscape,
            normalizeCandidateColumn(column)
        )
        return readIntPreference(preference.first, preference.second)
            .coerceIn(MIN_CANDIDATE_VISIBLE_HEIGHT_DP, MAX_CANDIDATE_VISIBLE_HEIGHT_DP)
    }

    fun setCandidateDefaultVisibleHeightDp(
        isLandscape: Boolean,
        column: String,
        heightDp: Int
    ) {
        val preference = candidateDefaultHeightPreferenceFor(
            isLandscape,
            normalizeCandidateColumn(column)
        )
        preferences.edit { editor ->
            editor.putInt(
                preference.first,
                heightDp.coerceIn(
                    MIN_CANDIDATE_VISIBLE_HEIGHT_DP,
                    MAX_CANDIDATE_VISIBLE_HEIGHT_DP
                )
            )
        }
    }

    fun resetCandidateVisibleHeightsToUserDefaults(isLandscape: Boolean) {
        migrateCandidateHeightPerColumnPreferencesIfNeeded()
        val activeColumn = getCandidateColumn(isLandscape)
        preferences.edit { editor ->
            listOf("1", "2", "3").forEach { column ->
                val heightDp = getCandidateDefaultVisibleHeightDp(isLandscape, column)
                editor.putInt(candidateHeightPreferenceFor(isLandscape, column).first, heightDp)
                if (column == activeColumn) {
                    editor.putInt(
                        if (isLandscape) {
                            CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.first
                        } else {
                            CANDIDATE_VIEW_HEIGHT_DP.first
                        },
                        heightDp
                    )
                }
            }
        }
    }

    fun resetCandidateDefaultVisibleHeightsToFactoryDefaults(isLandscape: Boolean) {
        preferences.edit { editor ->
            listOf("1", "2", "3").forEach { column ->
                val preference = candidateDefaultHeightPreferenceFor(isLandscape, column)
                editor.putInt(preference.first, preference.second)
            }
        }
    }

    fun copyCandidateVisibleHeightsToUserDefaults(isLandscape: Boolean) {
        migrateCandidateHeightPerColumnPreferencesIfNeeded()
        preferences.edit { editor ->
            listOf("1", "2", "3").forEach { column ->
                val heightDp = getCandidateVisibleHeightDp(isLandscape, column)
                editor.putInt(
                    candidateDefaultHeightPreferenceFor(isLandscape, column).first,
                    heightDp
                )
            }
        }
    }

    fun getCandidateColumn(isLandscape: Boolean): String =
        normalizeCandidateColumn(
            if (isLandscape) {
                candidate_column_landscape_preference
            } else {
                candidate_column_preference
            }
        )

    fun setCandidateColumnAndSyncHeight(
        isLandscape: Boolean,
        column: String
    ) {
        migrateCandidateHeightPerColumnPreferencesIfNeeded()
        val normalizedColumn = normalizeCandidateColumn(column)
        val heightDp = getCandidateVisibleHeightDp(isLandscape, normalizedColumn)
        preferences.edit { editor ->
            editor.putString(
                if (isLandscape) {
                    CANDIDATE_COLUMN_LANDSCAPE_PREFERENCE.first
                } else {
                    CANDIDATE_COLUMN_PREFERENCE.first
                },
                normalizedColumn
            )
            editor.putInt(
                if (isLandscape) {
                    CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.first
                } else {
                    CANDIDATE_VIEW_HEIGHT_DP.first
                },
                heightDp
            )
        }
    }

    fun syncActiveCandidateVisibleHeightToImePreference(isLandscape: Boolean) {
        migrateCandidateHeightPerColumnPreferencesIfNeeded()
        val column = getCandidateColumn(isLandscape)
        val heightDp = getCandidateVisibleHeightDp(isLandscape, column)
        preferences.edit { editor ->
            editor.putInt(
                if (isLandscape) {
                    CANDIDATE_VIEW_HEIGHT_DP_LANDSCAPE.first
                } else {
                    CANDIDATE_VIEW_HEIGHT_DP.first
                },
                heightDp
            )
        }
    }

    var seedColor: Int
        get() = preferences.getInt(
            APP_THEME_SEED_COLOR.first, APP_THEME_SEED_COLOR.second
        )
        set(value) = preferences.edit {
            it.putInt(APP_THEME_SEED_COLOR.first, value)
        }

    var theme_mode: String
        get() = preferences.getString(KEYBOARD_THEME_MODE.first, KEYBOARD_THEME_MODE.second)
            ?: "default"
        set(value) = preferences.edit {
            it.putString(KEYBOARD_THEME_MODE.first, value)
        }

    var theme_color_scheme: String
        get() = JasmineThemePalettePolicy.normalizeColorScheme(
            preferences.getString(KEYBOARD_COLOR_SCHEME.first, KEYBOARD_COLOR_SCHEME.second)
        )
        set(value) = preferences.edit {
            it.putString(
                KEYBOARD_COLOR_SCHEME.first,
                JasmineThemePalettePolicy.normalizeColorScheme(value),
            )
        }

    var cursor_move_after_commit_target_pairs_preference: List<String>
        get() {
            val raw = preferences.getString(
                CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS_PREFERENCE.first,
                CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS_PREFERENCE.second
            ) ?: CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS_PREFERENCE.second

            val parsed = runCatching {
                gson.fromJson<List<String>>(
                    raw,
                    object : TypeToken<List<String>>() {}.type
                )
            }.getOrNull()

            return parsed?.mapNotNull(::normalizeCursorMoveTargetPair)?.distinct()
                ?: DEFAULT_CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS
        }
        set(value) = preferences.edit {
            val normalized = value.mapNotNull(::normalizeCursorMoveTargetPair).distinct()
            it.putString(
                CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS_PREFERENCE.first,
                gson.toJson(normalized)
            )
        }

    fun defaultCursorMoveAfterCommitTargetPairs(): List<String> =
        DEFAULT_CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS

    var tenkey_popup_size_scale_percent: Int?
        get() = preferences.getInt(
            TENKEY_POPUP_SIZE_SCALE_PERCENT.first,
            TENKEY_POPUP_SIZE_SCALE_PERCENT.second
        )
        set(value) = preferences.edit {
            it.putInt(
                TENKEY_POPUP_SIZE_SCALE_PERCENT.first,
                value ?: TENKEY_POPUP_SIZE_SCALE_PERCENT.second
            )
        }

    var tenkey_popup_text_size_sp: Float?
        get() = preferences.getFloat(
            TENKEY_POPUP_TEXT_SIZE_SP.first,
            TENKEY_POPUP_TEXT_SIZE_SP.second
        )
        set(value) = preferences.edit {
            it.putFloat(TENKEY_POPUP_TEXT_SIZE_SP.first, value ?: TENKEY_POPUP_TEXT_SIZE_SP.second)
        }

    var qwerty_key_preview_popup_size_scale_percent: Int?
        get() = preferences.getInt(
            QWERTY_KEY_PREVIEW_POPUP_SIZE_SCALE_PERCENT.first,
            QWERTY_KEY_PREVIEW_POPUP_SIZE_SCALE_PERCENT.second
        )
        set(value) = preferences.edit {
            it.putInt(
                QWERTY_KEY_PREVIEW_POPUP_SIZE_SCALE_PERCENT.first,
                value ?: QWERTY_KEY_PREVIEW_POPUP_SIZE_SCALE_PERCENT.second
            )
        }

    var qwerty_key_preview_popup_text_size_sp: Float?
        get() = preferences.getFloat(
            QWERTY_KEY_PREVIEW_POPUP_TEXT_SIZE_SP.first,
            QWERTY_KEY_PREVIEW_POPUP_TEXT_SIZE_SP.second
        )
        set(value) = preferences.edit {
            it.putFloat(
                QWERTY_KEY_PREVIEW_POPUP_TEXT_SIZE_SP.first,
                value ?: QWERTY_KEY_PREVIEW_POPUP_TEXT_SIZE_SP.second
            )
        }

    var qwerty_variation_popup_size_scale_percent: Int?
        get() = preferences.getInt(
            QWERTY_VARIATION_POPUP_SIZE_SCALE_PERCENT.first,
            QWERTY_VARIATION_POPUP_SIZE_SCALE_PERCENT.second
        )
        set(value) = preferences.edit {
            it.putInt(
                QWERTY_VARIATION_POPUP_SIZE_SCALE_PERCENT.first,
                value ?: QWERTY_VARIATION_POPUP_SIZE_SCALE_PERCENT.second
            )
        }

    var qwerty_variation_popup_text_size_sp: Float?
        get() = preferences.getFloat(
            QWERTY_VARIATION_POPUP_TEXT_SIZE_SP.first,
            QWERTY_VARIATION_POPUP_TEXT_SIZE_SP.second
        )
        set(value) = preferences.edit {
            it.putFloat(
                QWERTY_VARIATION_POPUP_TEXT_SIZE_SP.first,
                value ?: QWERTY_VARIATION_POPUP_TEXT_SIZE_SP.second
            )
        }

    var physical_keyboard_input_mode_preference: String
        get() = preferences.getString(
            PHYSICAL_KEYBOARD_INPUT_MODE_PREFERENCE.first,
            PHYSICAL_KEYBOARD_INPUT_MODE_PREFERENCE.second
        ) ?: PHYSICAL_KEYBOARD_INPUT_MODE_PREFERENCE.second
        set(value) = preferences.edit {
            it.putString(PHYSICAL_KEYBOARD_INPUT_MODE_PREFERENCE.first, value)
        }

    var romaji_map_data_version: Int
        get() = preferences.getInt(ROMAJI_MAP_DATA_VERSION.first, ROMAJI_MAP_DATA_VERSION.second)
        set(value) = preferences.edit {
            it.putInt(ROMAJI_MAP_DATA_VERSION.first, value)
        }

    var qwerty_key_vertical_margin: Float?
        get() = preferences.getFloat(
            QWERTY_KEY_VERTICAL_MARGIN.first,
            QWERTY_KEY_VERTICAL_MARGIN.second
        )
        set(value) = preferences.edit {
            it.putFloat(
                QWERTY_KEY_VERTICAL_MARGIN.first,
                value ?: 5.0f
            )
        }

    var qwerty_key_horizontal_gap: Float?
        get() = preferences.getFloat(
            QWERTY_KEY_HORIZONTAL_GAP.first,
            QWERTY_KEY_HORIZONTAL_GAP.second
        )
        set(value) = preferences.edit {
            it.putFloat(
                QWERTY_KEY_HORIZONTAL_GAP.first,
                value ?: 2.0f
            )
        }

    var qwerty_key_indent_large: Float?
        get() = preferences.getFloat(QWERTY_KEY_INDENT_LARGE.first, QWERTY_KEY_INDENT_LARGE.second)
        set(value) = preferences.edit { it.putFloat(QWERTY_KEY_INDENT_LARGE.first, value ?: 23.0f) }

    var qwerty_key_indent_small: Float?
        get() = preferences.getFloat(QWERTY_KEY_INDENT_SMALL.first, QWERTY_KEY_INDENT_SMALL.second)
        set(value) = preferences.edit { it.putFloat(QWERTY_KEY_INDENT_SMALL.first, value ?: 9.0f) }

    var qwerty_key_side_margin: Float?
        get() = preferences.getFloat(QWERTY_KEY_SIDE_MARGIN.first, QWERTY_KEY_SIDE_MARGIN.second)
        set(value) = preferences.edit { it.putFloat(QWERTY_KEY_SIDE_MARGIN.first, value ?: 4.0f) }

    var qwerty_key_text_size: Float?
        get() = preferences.getFloat(QWERTY_KEY_TEXT_SIZE.first, QWERTY_KEY_TEXT_SIZE.second)
        set(value) = preferences.edit { it.putFloat(QWERTY_KEY_TEXT_SIZE.first, value ?: 18.0f) }

    var qwerty_symbol_keymap_text_size: Float?
        get() = preferences.getFloat(
            QWERTY_SYMBOL_KEYMAP_TEXT_SIZE.first,
            QWERTY_SYMBOL_KEYMAP_TEXT_SIZE.second
        ).coerceIn(4.0f, 24.0f)
        set(value) = preferences.edit {
            it.putFloat(
                QWERTY_SYMBOL_KEYMAP_TEXT_SIZE.first,
                (value ?: QWERTY_SYMBOL_KEYMAP_TEXT_SIZE.second).coerceIn(4.0f, 24.0f)
            )
        }

    var qwerty_special_key_text_size: Float?
        get() = preferences.getFloat(
            QWERTY_SPECIAL_KEY_TEXT_SIZE.first,
            QWERTY_SPECIAL_KEY_TEXT_SIZE.second
        )
        set(value) = preferences.edit {
            it.putFloat(
                QWERTY_SPECIAL_KEY_TEXT_SIZE.first,
                value ?: 12.0f
            )
        }

    var qwerty_special_key_icon_size: Float?
        get() = preferences.getFloat(
            QWERTY_SPECIAL_KEY_ICON_SIZE.first,
            QWERTY_SPECIAL_KEY_ICON_SIZE.second
        )
        set(value) = preferences.edit {
            it.putFloat(
                QWERTY_SPECIAL_KEY_ICON_SIZE.first,
                value ?: 24.0f
            )
        }

    var liquid_glass_preference: Boolean
        get() = preferences.getBoolean(
            LIQUID_GLASS_ENABLE.first,
            LIQUID_GLASS_ENABLE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(LIQUID_GLASS_ENABLE.first, value)
        }

    var liquid_glass_key_alpha: Int
        get() = preferences.getInt(
            LIQUID_GLASS_KEY_ALPHA.first,
            LIQUID_GLASS_KEY_ALPHA.second
        )
        set(value) = preferences.edit {
            it.putInt(LIQUID_GLASS_KEY_ALPHA.first, value)
        }

    var learn_first_candidate_dictionary_preference: Boolean
        get() = preferences.getBoolean(
            LEARN_FIRST_CANDIDATE_DICTIONARY_PREFERENCE.first,
            LEARN_FIRST_CANDIDATE_DICTIONARY_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(LEARN_FIRST_CANDIDATE_DICTIONARY_PREFERENCE.first, value)
        }

    var learn_dictionary_allow_mixed_symbols_numbers_preference: Boolean
        get() = preferences.getBoolean(
            LEARN_DICTIONARY_ALLOW_MIXED_SYMBOLS_NUMBERS_PREFERENCE.first,
            LEARN_DICTIONARY_ALLOW_MIXED_SYMBOLS_NUMBERS_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(LEARN_DICTIONARY_ALLOW_MIXED_SYMBOLS_NUMBERS_PREFERENCE.first, value)
        }

    var enable_prediction_search_learn_dictionary_preference: Boolean
        get() = preferences.getBoolean(
            ENABLE_PREDICTION_SEARCH_LEARN_DICTIONARY_PREFERENCE.first,
            ENABLE_PREDICTION_SEARCH_LEARN_DICTIONARY_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(ENABLE_PREDICTION_SEARCH_LEARN_DICTIONARY_PREFERENCE.first, value)
        }

    var learn_prediction_preference: Int
        get() = preferences.getInt(
            LEARN_PREDICTION_PREFERENCE.first,
            LEARN_PREDICTION_PREFERENCE.second
        )
        set(value) = preferences.edit { it.putInt(LEARN_PREDICTION_PREFERENCE.first, value) }

    var learn_dictionary_prediction_candidate_limit_preference: Int
        get() = preferences.getInt(
            LEARN_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.first,
            LEARN_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.second,
        ).coerceIn(1, 8)
        set(value) = preferences.edit {
            it.putInt(
                LEARN_PREDICTION_CANDIDATE_LIMIT_PREFERENCE.first,
                value.coerceIn(1, 8),
            )
        }

    var qwerty_switch_number_key_without_number_preference: Boolean
        get() = preferences.getBoolean(
            QWERTY_SWITCH_NUMBER_KEY_WITHOUT_NUMBER_PREFERENCE.first,
            QWERTY_SWITCH_NUMBER_KEY_WITHOUT_NUMBER_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(
                QWERTY_SWITCH_NUMBER_KEY_WITHOUT_NUMBER_PREFERENCE.first,
                value
            )
        }

    var save_last_used_keyboard_enable_preference: Boolean
        get() = preferences.getBoolean(
            SAVE_LAST_USED_KEYBOARD.first,
            SAVE_LAST_USED_KEYBOARD.second
        )
        set(value) = preferences.edit {
            it.putBoolean(SAVE_LAST_USED_KEYBOARD.first, value)
        }

    var save_last_used_keyboard_position_preference: Int
        get() = preferences.getInt(
            SAVE_LAST_USED_KEYBOARD_POSITION.first,
            SAVE_LAST_USED_KEYBOARD_POSITION.second
        )
        set(value) = preferences.edit {
            it.putInt(SAVE_LAST_USED_KEYBOARD_POSITION.first, value)
        }

    var enable_typo_correction_japanese_flick_keyboard_preference: Boolean
        get() = preferences.getBoolean(
            TYPO_CORRECTION_JA_FLICK.first,
            TYPO_CORRECTION_JA_FLICK.second
        )
        set(value) = preferences.edit {
            it.putBoolean(TYPO_CORRECTION_JA_FLICK.first, value)
        }

    var custom_romaji_zenkaku_conversion_enable_preference: Boolean
        get() = preferences.getBoolean(
            CUSTOM_ROMAJI_ZENKAKU_CONVERSION_ENABLE_PREFERENCE.first,
            CUSTOM_ROMAJI_ZENKAKU_CONVERSION_ENABLE_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putBoolean(
                CUSTOM_ROMAJI_ZENKAKU_CONVERSION_ENABLE_PREFERENCE.first,
                value
            )
        }

    var enable_typo_correction_japanese_flick_keyboard_offset_score_preference: Int
        get() = preferences.getInt(
            TYPO_CORRECTION_JA_FLICK_OFFSET_SCORE_PREFERENCE.first,
            TYPO_CORRECTION_JA_FLICK_OFFSET_SCORE_PREFERENCE.second
        )
        set(value) = preferences.edit {
            it.putInt(TYPO_CORRECTION_JA_FLICK_OFFSET_SCORE_PREFERENCE.first, value)
        }

    var initial_model_setup_completed: Boolean
        get() = preferences.getBoolean(INITIAL_MODEL_SETUP_COMPLETED_KEY, false)
        set(value) = preferences.edit {
            it.putBoolean(INITIAL_MODEL_SETUP_COMPLETED_KEY, value)
        }

    var jasmine_conversion_enable_preference: Boolean
        get() = preferences.getBoolean(JASMINE_CONVERSION_ENABLE_KEY, true)
        set(value) = preferences.edit {
            it.putBoolean(JASMINE_CONVERSION_ENABLE_KEY, value)
        }

    var jasmine_prediction_enable_preference: Boolean
        get() = preferences.getBoolean(JASMINE_PREDICTION_ENABLE_KEY, true)
        set(value) = preferences.edit {
            it.putBoolean(JASMINE_PREDICTION_ENABLE_KEY, value)
        }

    var jasmine_model_generation: Long
        get() = preferences.getLong(JASMINE_MODEL_GENERATION_KEY, 0L)
        set(value) = preferences.edit {
            it.putLong(JASMINE_MODEL_GENERATION_KEY, value)
        }

    var jasmine_model_installed_variant_id: String
        get() = preferences.getString(JASMINE_MODEL_INSTALLED_VARIANT_ID_KEY, "") ?: ""
        set(value) = preferences.edit {
            it.putString(JASMINE_MODEL_INSTALLED_VARIANT_ID_KEY, value)
        }

    /**
     * SharedPreferences 全体を JSON として書き出す（将来キーが増えても自動対応）
     */
    fun exportAllToJson(): String {
        val all = preferences.all // Map<String, *>
        val entries = all.entries.map { (k, v) ->
            when (v) {
                null -> PrefEntry(k, "null", null)
                is Boolean -> PrefEntry(k, "boolean", v)
                is Int -> PrefEntry(k, "int", v)
                is Long -> PrefEntry(k, "long", v)
                is Float -> PrefEntry(k, "float", v)
                is String -> PrefEntry(k, "string", v)
                is Set<*> -> {
                    val list = v.filterIsInstance<String>()
                    PrefEntry(k, "string_set", list)
                }

                else -> {
                    // 想定外は string に落とす（壊さないため）
                    PrefEntry(k, "string", v.toString())
                }
            }
        }

        return gson.toJson(PrefBackup(entries = entries))
    }

    /**
     * JSON を読み込んで SharedPreferences に反映
     * @param replaceAll true の場合は一旦 clear() してから復元（バックアップ復元向け）
     */
    fun importAllFromJson(json: String, replaceAll: Boolean = true) {
        val backup = try {
            gson.fromJson(json, PrefBackup::class.java)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid backup json", e)
        }

        preferences.edit { editor ->
            if (replaceAll) editor.clear()

            backup.entries.forEach { e ->
                when (e.type) {
                    "null" -> editor.remove(e.key)
                    "boolean" -> editor.putBoolean(e.key, (e.value as Boolean))
                    "int" -> editor.putInt(e.key, (e.value as Number).toInt())
                    "long" -> editor.putLong(e.key, (e.value as Number).toLong())
                    "float" -> editor.putFloat(e.key, (e.value as Number).toFloat())
                    "string" -> editor.putString(e.key, e.value as String)
                    "string_set" -> {
                        val list = (e.value as List<*>).filterIsInstance<String>()
                        editor.putStringSet(e.key, list.toSet())
                    }

                    else -> {
                        // unknown type は無視（将来バージョン差分で落ちないように）
                    }
                }
            }
        }
    }

}
