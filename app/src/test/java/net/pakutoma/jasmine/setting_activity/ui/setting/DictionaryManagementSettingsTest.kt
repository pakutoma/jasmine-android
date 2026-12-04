package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.view.menu.MenuBuilder
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.card.MaterialCardView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputLayout
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.ime_service.ImePreferencesSnapshot
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.ng_word.database.NgWord
import net.pakutoma.jasmine.ng_word.ui.NgWordFragment
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.setting_activity.ui.dictionary_learn.DictionaryLearnFragment
import net.pakutoma.jasmine.setting_activity.ui.user_dictionary.UserDictionaryFragment
import net.pakutoma.jasmine.user_dictionary.PosMapper
import net.pakutoma.jasmine.user_dictionary.database.UserWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DictionaryManagementSettingsTest {

    private lateinit var context: Context
    private lateinit var themedContext: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        themedContext = ContextThemeWrapper(context, R.style.Theme_MarkdownKeyboard)
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        AppPreference.init(context)
    }

    @Test
    fun managementSectionListsThreeDictionariesInOrder() {
        val management = SettingDestinations.management(context)

        assertEquals(
            listOf(
                "setting_management_user_dictionary",
                "setting_management_learn_dictionary",
                "setting_management_ng_word",
            ),
            management.map { it.key },
        )
        assertEquals(
            listOf(
                R.id.navigation_user_dictionary,
                R.id.navigation_learn_dictionary,
                R.id.ngWordFragment,
            ),
            management.map { SettingDestinations.destinationId(it.destination) },
        )
        assertEquals(
            R.id.ngWordFragment,
            SettingDestinations.routeDestinationId("setting_management_ng_word"),
        )
        assertNull(SettingDestinations.routeDestinationId("ng_word_preference"))
    }

    @Test
    fun settingsSearchFindsAllThreeDictionaryManagementScreens() {
        val destinations = SettingSearchIndex.searchable(context)

        val userDictResults = SettingSearchIndex.search(context, destinations, "ユーザー辞書")
        assertTrue(userDictResults.any { it.key == "setting_management_user_dictionary" })

        val learnedResults = SettingSearchIndex.search(context, destinations, "学習した変換候補")
        assertTrue(learnedResults.any { it.key == "setting_management_learn_dictionary" })

        val legacyLearnedResults = SettingSearchIndex.search(context, destinations, "学習辞書")
        assertTrue(legacyLearnedResults.any { it.key == "setting_management_learn_dictionary" })

        val ngWordResults = SettingSearchIndex.search(context, destinations, "NG ワード")
        assertTrue(ngWordResults.any { it.key == "setting_management_ng_word" })
    }

    @Test
    fun learningPreferencesFollowConsolidatedRules() {
        // Default: learn=true, japanesePrediction=false (fixed OFF) -> prediction search disabled
        var snapshot = ImePreferencesSnapshot.from(AppPreference)
        assertTrue(snapshot.isLearnDictionaryMode)
        assertFalse(snapshot.enablePredictionSearchLearnDictionaryPreference)
        assertTrue(snapshot.showLearnedCandidatesInIncognitoPreference)
        assertFalse(snapshot.learnFirstCandidateDictionaryPreference)
        assertTrue(snapshot.learnDictionaryAllowMixedSymbolsNumbersPreference)

        // Legacy persisted values for removed settings must not override fixed values
        AppPreference.learn_first_candidate_dictionary_preference = true
        AppPreference.learn_dictionary_allow_mixed_symbols_numbers_preference = false
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putBoolean("show_learned_candidates_in_incognito_preference", false)
            .commit()
        AppPreference.enable_prediction_search_learn_dictionary_preference = true
        AppPreference.japanese_prediction_enable_preference = true

        snapshot = ImePreferencesSnapshot.from(AppPreference)
        assertFalse(snapshot.learnFirstCandidateDictionaryPreference)
        assertTrue(snapshot.learnDictionaryAllowMixedSymbolsNumbersPreference)
        assertTrue(snapshot.showLearnedCandidatesInIncognitoPreference)
        assertFalse(snapshot.enablePredictionSearchLearnDictionaryPreference)

        // Disabling learning dictionary turns off learning mode
        AppPreference.learn_dictionary_preference = false
        snapshot = ImePreferencesSnapshot.from(AppPreference)
        assertFalse(snapshot.isLearnDictionaryMode)
        assertFalse(snapshot.enablePredictionSearchLearnDictionaryPreference)
    }

    @Test
    fun ngWordToggleDefaultsOffAndPropagatesToSnapshot() {
        assertFalse(AppPreference.ng_word_preference == true)
        assertFalse(ImePreferencesSnapshot.from(AppPreference).isNgWordEnable)

        AppPreference.ng_word_preference = true
        assertTrue(AppPreference.ng_word_preference == true)
        assertTrue(ImePreferencesSnapshot.from(AppPreference).isNgWordEnable)

        AppPreference.ng_word_preference = false
        assertFalse(AppPreference.ng_word_preference == true)
        assertFalse(ImePreferencesSnapshot.from(AppPreference).isNgWordEnable)
    }

    @Test
    fun userDictionaryToggleDefaultsOnAndPropagatesToSnapshot() {
        assertTrue(AppPreference.user_dictionary_preference == true)
        assertTrue(ImePreferencesSnapshot.from(AppPreference).isUserDictionaryEnable)

        AppPreference.user_dictionary_preference = false
        assertFalse(AppPreference.user_dictionary_preference == true)
        assertFalse(ImePreferencesSnapshot.from(AppPreference).isUserDictionaryEnable)
    }

    @Test
    fun dictionaryMenusContainOnlyDeleteAll() {
        val inflater = android.view.MenuInflater(themedContext)

        fun menuItemIds(menuRes: Int): List<Int> {
            val menu = MenuBuilder(themedContext)
            inflater.inflate(menuRes, menu)
            return (0 until menu.size()).map { menu.getItem(it).itemId }
        }

        assertEquals(listOf(R.id.action_delete_all), menuItemIds(R.menu.user_dictionary_menu))
        assertEquals(listOf(R.id.action_delete_all_learn), menuItemIds(R.menu.learn_dictionary_menu))
        assertEquals(listOf(R.id.action_delete_all), menuItemIds(R.menu.ng_word_menu))
    }

    @Test
    fun dictionaryLayoutsExposeExpectedControlsAndRemoveLegacyFields() {
        val inflater = LayoutInflater.from(themedContext)

        val userDictView = inflater.inflate(R.layout.fragment_user_dictionary, null)
        assertNotNull(userDictView.findViewById<SwitchMaterial>(R.id.switch_user_dictionary_enable))
        assertNotNull(userDictView.findViewById<Spinner>(R.id.spinner_pos_add))
        assertEquals(0, context.resources.getIdentifier("layout_explanation", "id", context.packageName))
        assertEquals(0, context.resources.getIdentifier("button_toggle_explanation", "id", context.packageName))

        val editWordView = inflater.inflate(R.layout.dialog_edit_word, null)
        assertNotNull(editWordView.findViewById<Spinner>(R.id.spinner_pos_dialog))
        assertEquals(0, context.resources.getIdentifier("edit_text_pos_score_dialog", "id", context.packageName))

        val learnDictView = inflater.inflate(R.layout.fragment_learn_dictionary, null)
        assertNotNull(learnDictView.findViewById<SwitchMaterial>(R.id.switch_learn_dictionary_enable))
        val jasmineNote = learnDictView.findViewById<TextView>(R.id.text_learn_dictionary_jasmine_note)
        assertNotNull(jasmineNote)
        assertTrue(jasmineNote.text.isNotBlank())

        val editLearnView = inflater.inflate(R.layout.dialog_edit_learn_entry, null)
        assertNotNull(editLearnView.findViewById<View>(R.id.edit_text_input))
        assertNotNull(editLearnView.findViewById<View>(R.id.edit_text_output))
        assertEquals(0, context.resources.getIdentifier("edit_text_score", "id", context.packageName))

        val ngWordView = inflater.inflate(R.layout.fragment_ng_word, null)
        assertNotNull(ngWordView.findViewById<SwitchMaterial>(R.id.switch_ng_word_enable))
        assertNotNull(ngWordView.findViewById<View>(R.id.edit_text_search_ng_word))

        // Enable toggles use flat rows rather than bordered MaterialCardView boxes
        val userRow = userDictView.findViewById<View>(R.id.row_user_dictionary_enable)
        val learnRow = learnDictView.findViewById<View>(R.id.row_learn_dictionary_enable)
        val ngRow = ngWordView.findViewById<View>(R.id.row_ng_word_enable)
        assertTrue(userRow is LinearLayout && userRow !is MaterialCardView)
        assertTrue(learnRow is LinearLayout && learnRow !is MaterialCardView)
        assertTrue(ngRow is LinearLayout && ngRow !is MaterialCardView)

        // All dictionary add/edit layouts place word first and reading second
        fun collectTextInputIdsAndHints(root: View): List<Pair<Int, CharSequence?>> {
            val out = mutableListOf<Pair<Int, CharSequence?>>()
            fun walk(v: View) {
                if (v is TextInputLayout) {
                    val editText = v.editText
                    if (editText != null) {
                        out += editText.id to v.hint
                    }
                    return
                }
                if (v is ViewGroup) {
                    for (i in 0 until v.childCount) walk(v.getChildAt(i))
                }
            }
            walk(root)
            return out
        }

        val wordHint = themedContext.getString(R.string.word_edit_text_title)
        val yomiHint = themedContext.getString(R.string.yomi_edit_text_title)

        assertEquals(
            listOf(R.id.edit_text_word to wordHint, R.id.edit_text_reading to yomiHint),
            collectTextInputIdsAndHints(userDictView.findViewById(R.id.card_view_add_word)),
        )
        assertEquals(
            listOf(R.id.edit_text_word_dialog to wordHint, R.id.edit_text_reading_dialog to yomiHint),
            collectTextInputIdsAndHints(editWordView),
        )
        assertEquals(
            listOf(R.id.edit_text_tango to wordHint, R.id.edit_text_yomi to yomiHint),
            collectTextInputIdsAndHints(ngWordView.findViewById(R.id.card_view_add_ng_word)),
        )
        val editNgWordView = inflater.inflate(R.layout.dialog_edit_ng_word, null)
        assertEquals(
            listOf(R.id.edit_text_tango_dialog to wordHint, R.id.edit_text_yomi_dialog to yomiHint),
            collectTextInputIdsAndHints(editNgWordView),
        )
        assertEquals(
            listOf(R.id.edit_text_output to wordHint, R.id.edit_text_input to yomiHint),
            collectTextInputIdsAndHints(editLearnView),
        )

        val defaultPosLabels = context.resources.getStringArray(net.pakutoma.jasmine.core.R.array.parts_of_speech)
        assertEquals("Phrase / Shortcut", defaultPosLabels[PosMapper.POS_INDEX_SHORTCUT])
    }

    @Test
    @Config(sdk = [35], qualifiers = "ja")
    fun japaneseLabelsMatchRenamedSettingsAndShortcutPos() {
        val jaContext = ApplicationProvider.getApplicationContext<Context>()
        val posLabels = jaContext.resources.getStringArray(net.pakutoma.jasmine.core.R.array.parts_of_speech)
        assertEquals("定型文・短縮よみ", posLabels[PosMapper.POS_INDEX_SHORTCUT])
    }

    @Test
    fun filterHelpersMatchReadingAndWordWithRanking() {
        val userWords = listOf(
            UserWord(id = 1, word = "東京都庁", reading = "とうきょうとちょう", posIndex = 0, posScore = 4000),
            UserWord(id = 2, word = "東京", reading = "とうきょう", posIndex = 0, posScore = 4000),
            UserWord(id = 3, word = "新東京", reading = "しんとうきょう", posIndex = 0, posScore = 4000),
            UserWord(id = 4, word = "大阪", reading = "おおさか", posIndex = 0, posScore = 4000),
        )
        assertEquals(
            listOf("東京", "東京都庁", "新東京"),
            UserDictionaryFragment.filterUserWords(userWords, "東京").map { it.word },
        )

        val learnEntries = DictionaryLearnFragment.sortLearnEntries(
            listOf(
                LearnEntity(input = "きょう", out = "京", score = 2000, isPhrase = false, lastUsedAt = 10),
                LearnEntity(input = "きょう", out = "今日", score = 1000, isPhrase = true, lastUsedAt = 20),
                LearnEntity(input = "あした", out = "明日", score = 1500, isPhrase = true, lastUsedAt = 30),
            )
        )
        assertEquals(listOf("明日", "今日", "京"), learnEntries.map { it.out })
        assertEquals(
            listOf("今日", "京"),
            DictionaryLearnFragment.filterLearnEntries(learnEntries, "きょう").map { it.out },
        )

        val ngWords = listOf(
            NgWord(id = 1, yomi = "てすとわーど", tango = "テストワード"),
            NgWord(id = 2, yomi = "てすと", tango = "テスト"),
            NgWord(id = 3, yomi = "しんてすと", tango = "新テスト"),
            NgWord(id = 4, yomi = "べつ", tango = "別語"),
        )
        assertEquals(
            listOf("テスト", "テストワード", "新テスト"),
            NgWordFragment.filterNgWords(ngWords, "てすと").map { it.tango },
        )
        assertEquals(
            listOf("テスト", "テストワード", "新テスト"),
            NgWordFragment.filterNgWords(ngWords, "テスト").map { it.tango },
        )
    }
}
