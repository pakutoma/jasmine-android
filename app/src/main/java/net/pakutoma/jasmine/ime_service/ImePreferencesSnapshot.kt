package net.pakutoma.jasmine.ime_service

import net.pakutoma.jasmine.core.domain.flick.FlickThresholdShape
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.converter.engine.PredictionAggressiveness
import net.pakutoma.jasmine.converter.engine.PredictionConfig
import net.pakutoma.jasmine.setting_activity.AppPreference

data class ImePreferencesSnapshot(
    val isFlickOnlyMode: Boolean,
    val flickEditorPreviewPreference: Boolean,
    val delayTime: Int,
    val isLearnDictionaryMode: Boolean,
    val incognitoModeDetectionPreference: Boolean,
    val showLearnedCandidatesInIncognitoPreference: Boolean,
    val isUserDictionaryEnable: Boolean,
    val systemNgramDictionaryEnabled: Boolean,
    val customNgramDictionaryEnabled: Boolean,
    val showDictionaryCandidateLabels: Boolean,
    val suppressHentaiganaCandidates: Boolean,
    val jasmineConversionEnabled: Boolean,
    val jasminePredictionEnabled: Boolean,
    val hankakuPreference: Boolean,
    val nBest: Int,
    val conversionBeamWidth: Int,
    val predictionConfig: PredictionConfig,
    val flickSensitivityPreferenceValue: Int,
    val flickThresholdShapePreferenceValue: String,
    val showCandidateInPasswordPreference: Boolean,
    val isNgWordEnable: Boolean,
    val deleteKeyHighLight: Boolean,
    val candidateColumns: String,
    val candidateColumnsLandscape: String,
    val tenkeyUseThreeStateKeyboard: Boolean,
    val tenkeyJapaneseKeymapGuide: Boolean,
    val tenkeyEnglishKeymapGuide: Boolean,
    val tenkeyNumberKeymapGuide: Boolean,
    val physicalKeyboardInputMode: String,
    val candidateViewHeightPreferenceValue: Int,
    val candidateViewLandscapeHeightPreferenceValue: Int,
    val keyboardThemeMode: String,
    val keyboardColorScheme: String,
    val learnFirstCandidateDictionaryPreference: Boolean,
    val learnDictionaryAllowMixedSymbolsNumbersPreference: Boolean,
    val enablePredictionSearchLearnDictionaryPreference: Boolean,
    val learnPredictionPreference: Int,
    val learnDictionaryPredictionCandidateLimit: Int,
    val customRomajiZenkakuConversionEnablePreference: Boolean,
    val enableTypoCorrectionJapaneseFlickKeyboardOffsetScorePreference: Int,
    val enableTypoCorrectionJapaneseFlickKeyboardPreference: Boolean,
) {
    companion object {
        fun from(
            appPreference: AppPreference,
        ): ImePreferencesSnapshot {
            val learnDictionaryEnabled = appPreference.learn_dictionary_preference ?: true
            val japanesePredictionEnabled = false
            return ImePreferencesSnapshot(
                isFlickOnlyMode = !appPreference.toggle_input_enable_preference,
                flickEditorPreviewPreference = false,
                delayTime = appPreference.time_same_pronounce_typing_preference ?: 1000,
                isLearnDictionaryMode = learnDictionaryEnabled,
                incognitoModeDetectionPreference = true,
                showLearnedCandidatesInIncognitoPreference = true,
                isUserDictionaryEnable = appPreference.user_dictionary_preference ?: true,
                systemNgramDictionaryEnabled = false,
                customNgramDictionaryEnabled = false,
                showDictionaryCandidateLabels = false,
                suppressHentaiganaCandidates =
                    !appPreference.hentaigana_candidate_enable_preference,
                jasmineConversionEnabled = appPreference.jasmine_conversion_enable_preference,
                jasminePredictionEnabled = appPreference.jasmine_prediction_enable_preference,
                hankakuPreference = appPreference.space_hankaku_preference ?: true,
                nBest = 4,
                conversionBeamWidth = 20,
                predictionConfig = PredictionConfig(
                    japanesePredictionEnabled = japanesePredictionEnabled,
                    englishPredictionEnabled = false,
                    systemDictionaryEnabled =
                        appPreference.system_dictionary_prediction_enable_preference,
                    minimumInputLength =
                        appPreference.prediction_minimum_input_length_preference,
                    systemCandidateLimit =
                        appPreference.system_prediction_candidate_limit_preference,
                    lookaheadCharacterCount =
                        appPreference.prediction_lookahead_character_count_preference,
                    aggressiveness = PredictionAggressiveness.fromPreference(
                        appPreference.prediction_aggressiveness_preference,
                    ),
                    readingCorrectionEnabled =
                        appPreference.reading_correction_prediction_enable_preference,
                    externalMozcEnabled =
                        appPreference.external_mozc_prediction_enable_preference,
                    symbolEmojiEnabled =
                        appPreference.symbol_emoji_prediction_enable_preference,
                    showSymbolCandidates = true,
                    showEmojiCandidates =
                        appPreference.emoji_candidate_enable_preference,
                ),
                flickSensitivityPreferenceValue = appPreference.flick_sensitivity_preference ?: 20,
                flickThresholdShapePreferenceValue = FlickThresholdShape.Radial.preferenceValue,
                showCandidateInPasswordPreference = true,
                isNgWordEnable = appPreference.ng_word_preference ?: false,
                deleteKeyHighLight = true,
                candidateColumns = "1",
                candidateColumnsLandscape = "1",
                // In the flat 12-key layout, あA toggles Japanese/English and 123 opens
                // the dedicated number/symbol panel.
                tenkeyUseThreeStateKeyboard = false,
                tenkeyJapaneseKeymapGuide =
                    appPreference.tenkey_keymap_guide_layout ?: false,
                tenkeyEnglishKeymapGuide = appPreference.tenkey_keymap_guide_english,
                tenkeyNumberKeymapGuide = false,
                physicalKeyboardInputMode = appPreference.physical_keyboard_input_mode_preference,
                candidateViewHeightPreferenceValue = 46,
                candidateViewLandscapeHeightPreferenceValue = 30,
                keyboardThemeMode = JasmineThemePalettePolicy.normalizeMode(appPreference.theme_mode),
                keyboardColorScheme =
                    JasmineThemePalettePolicy.normalizeColorScheme(appPreference.theme_color_scheme),
                learnFirstCandidateDictionaryPreference = false,
                learnDictionaryAllowMixedSymbolsNumbersPreference = true,
                enablePredictionSearchLearnDictionaryPreference =
                    learnDictionaryEnabled && japanesePredictionEnabled,
                learnPredictionPreference = appPreference.learn_prediction_preference,
                learnDictionaryPredictionCandidateLimit =
                    appPreference.learn_dictionary_prediction_candidate_limit_preference,
                customRomajiZenkakuConversionEnablePreference =
                    appPreference.custom_romaji_zenkaku_conversion_enable_preference,
                enableTypoCorrectionJapaneseFlickKeyboardOffsetScorePreference = 3000,
                enableTypoCorrectionJapaneseFlickKeyboardPreference = false,
            )
        }
    }
}
