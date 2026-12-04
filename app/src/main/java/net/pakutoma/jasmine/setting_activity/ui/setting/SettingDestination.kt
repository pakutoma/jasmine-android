package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import androidx.annotation.ArrayRes
import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import net.pakutoma.jasmine.core.R as CoreR
import net.pakutoma.jasmine.R

enum class SettingCategory {
    MANAGEMENT,
    DISPLAY,
    INPUT,
    CONVERSION,
    BACKUP,
    ADVANCED,
    ABOUT,
}

sealed class SettingDestinationType {
    data class NavDestination(
        @IdRes val destinationId: Int,
        val highlightPreferenceKey: String? = null,
    ) : SettingDestinationType()

    data class ManagementDestination(
        @IdRes val destinationId: Int,
        val highlightPreferenceKey: String? = null,
    ) : SettingDestinationType()

    data class SwitchPreference(
        val preferenceKey: String,
        val defaultValue: Boolean,
        @IdRes val destinationId: Int,
        val highlightPreferenceKey: String? = preferenceKey,
    ) : SettingDestinationType()

    data class ListPreference(
        val preferenceKey: String,
        @ArrayRes val entriesResId: Int,
        @ArrayRes val entryValuesResId: Int,
        val defaultValue: String,
        @IdRes val destinationId: Int,
        val highlightPreferenceKey: String? = preferenceKey,
    ) : SettingDestinationType()

    data class SeekBarPreference(
        val preferenceKey: String,
        val min: Int,
        val max: Int,
        val increment: Int,
        val defaultValue: Int,
        @IdRes val destinationId: Int,
        val highlightPreferenceKey: String? = preferenceKey,
    ) : SettingDestinationType()

    data class EditTextPreference(
        val preferenceKey: String,
        val defaultValue: String,
        val obscureValue: Boolean,
        @IdRes val destinationId: Int,
        val highlightPreferenceKey: String? = preferenceKey,
    ) : SettingDestinationType()

    data class IntPreferenceDialog(
        val preferenceKey: String,
        val min: Int,
        val max: Int,
        val step: Int,
        val defaultValue: Int,
        val unit: String,
        @IdRes val destinationId: Int,
        val highlightPreferenceKey: String? = preferenceKey,
    ) : SettingDestinationType()
}

data class SettingDestination(
    val key: String,
    val title: String,
    val summary: String,
    val category: SettingCategory,
    val keywords: List<String>,
    val destination: SettingDestinationType,
    @DrawableRes val iconRes: Int,
)

object SettingDestinations {

    private val managementDestinationKeys = setOf(
        "setting_management_user_dictionary",
        "setting_management_learn_dictionary",
        "setting_management_ng_word",
        "custom_romaji_preference",
        "physical_keyboard_shortcut_setting_preference",
        "jasmine_model_status_preference",
        "preference_open_source",
    )

    fun management(context: Context): List<SettingDestination> = listOf(
        destination(
            key = "setting_management_user_dictionary",
            title = context.getString(R.string.user_dictionary_title),
            summary = context.getString(R.string.setting_management_user_dictionary_summary),
            category = SettingCategory.MANAGEMENT,
            keywords = listOf(
                "user", "dictionary", "word", "user_dictionary_preference",
                "ユーザー辞書", "単語登録", "ユーザー辞書を有効にする",
            ),
            destinationId = R.id.navigation_user_dictionary,
            iconRes = CoreR.drawable.dictionary_24px,
            destinationType = SettingDestinationType.ManagementDestination(
                destinationId = R.id.navigation_user_dictionary,
            ),
        ),
        destination(
            key = "setting_management_learn_dictionary",
            title = context.getString(R.string.learn_dictionary_fragment_title),
            summary = context.getString(R.string.setting_management_learn_dictionary_summary),
            category = SettingCategory.MANAGEMENT,
            keywords = listOf(
                "learn", "learned", "candidates", "dictionary", "history",
                "learn_dictionary_preference",
                "学習した変換候補", "変換結果を学習する", "学習", "変換候補", "学習辞書",
            ),
            destinationId = R.id.navigation_learn_dictionary,
            iconRes = CoreR.drawable.table_lamp_24px,
            destinationType = SettingDestinationType.ManagementDestination(
                destinationId = R.id.navigation_learn_dictionary,
            ),
        ),
        destination(
            key = "setting_management_ng_word",
            title = context.getString(R.string.ng_word_dictionary_title),
            summary = context.getString(R.string.setting_management_ng_word_summary),
            category = SettingCategory.MANAGEMENT,
            keywords = listOf(
                "ng", "word", "dictionary", "block", "hide",
                "ng_word_enable_preference", "ng_word_preference",
                "NGワード", "NG ワード", "NGワード辞書", "NG ワード辞書",
                "NG ワードを有効にする", "非表示", "除外",
            ),
            destinationId = R.id.ngWordFragment,
            iconRes = CoreR.drawable.outline_border_color_24,
            destinationType = SettingDestinationType.ManagementDestination(
                destinationId = R.id.ngWordFragment,
            ),
        ),
    )

    fun basicCategories(context: Context): List<SettingDestination> = listOf(
        destination(
            key = "setting_route_display",
            title = context.getString(R.string.setting_category_display_title),
            summary = context.getString(R.string.setting_category_display_summary),
            category = SettingCategory.DISPLAY,
            keywords = listOf(
                "display", "theme", "color", "scheme", "light", "dark", "flick", "guide",
                "テーマ", "配色", "ライト", "ダーク", "フリックガイド",
            ),
            destinationId = R.id.displayPreferenceFragment,
            iconRes = CoreR.drawable.keyboard_24px,
        ),
        destination(
            key = "setting_route_input",
            title = context.getString(R.string.setting_category_input_title),
            summary = context.getString(R.string.setting_category_input_summary),
            category = SettingCategory.INPUT,
            keywords = listOf("input", "flick", "toggle", "sensitivity", "space", "フリック", "トグル", "感度", "スペース"),
            destinationId = R.id.inputPreferenceFragment,
            iconRes = CoreR.drawable.input_24px,
        ),
        destination(
            key = "setting_route_conversion",
            title = context.getString(R.string.setting_category_conversion_title),
            summary = context.getString(R.string.setting_category_conversion_summary),
            category = SettingCategory.CONVERSION,
            keywords = listOf(
                "conversion", "candidate", "jasmine", "model", "emoji", "hentaigana",
                "変換", "候補", "モデル", "絵文字", "変体仮名",
            ),
            destinationId = R.id.conversionPreferenceFragment,
            iconRes = CoreR.drawable.arrows_output_24px,
        ),
        destination(
            key = "setting_route_backup",
            title = context.getString(R.string.setting_category_backup_title),
            summary = context.getString(R.string.setting_category_backup_summary),
            category = SettingCategory.BACKUP,
            keywords = listOf(
                "backup", "export", "import", "restore", "dictionary", "user", "learn", "ng",
                "バックアップ", "エクスポート", "インポート", "復元", "書き出し", "読み込み", "辞書",
            ),
            destinationId = R.id.backupPreferenceFragment,
            iconRes = CoreR.drawable.baseline_save_24,
        ),
    )

    fun otherCategories(context: Context): List<SettingDestination> = listOf(
        destination(
            key = "setting_route_advanced",
            title = context.getString(R.string.setting_category_advanced_title),
            summary = context.getString(R.string.setting_category_advanced_summary),
            category = SettingCategory.ADVANCED,
            keywords = listOf(
                "advanced", "hardware", "physical", "keyboard", "shortcut", "romaji",
                "詳細", "物理キーボード", "ショートカット", "ローマ字",
            ),
            destinationId = R.id.advancedPreferenceFragment,
            iconRes = CoreR.drawable.more_vert_24px,
        ),
        destination(
            key = "setting_route_about",
            title = context.getString(R.string.setting_category_about_title),
            summary = context.getString(R.string.setting_category_about_summary),
            category = SettingCategory.ABOUT,
            keywords = listOf(
                "about", "version", "license", "open source", "commit",
                "バージョン", "ライセンス", "オープンソース",
            ),
            destinationId = R.id.aboutPreferenceFragment,
            iconRes = CoreR.drawable.question_mark_24dp,
        ),
    )

    fun categories(context: Context): List<SettingDestination> =
        basicCategories(context) + otherCategories(context)

    fun categoryTitle(context: Context, category: SettingCategory): String =
        when (category) {
            SettingCategory.MANAGEMENT -> context.getString(R.string.setting_section_management)
            SettingCategory.DISPLAY -> context.getString(R.string.setting_category_display_title)
            SettingCategory.INPUT -> context.getString(R.string.setting_category_input_title)
            SettingCategory.CONVERSION -> context.getString(R.string.setting_category_conversion_title)
            SettingCategory.BACKUP -> context.getString(R.string.setting_category_backup_title)
            SettingCategory.ADVANCED -> context.getString(R.string.setting_category_advanced_title)
            SettingCategory.ABOUT -> context.getString(R.string.setting_category_about_title)
        }

    @DrawableRes
    fun defaultIconForCategory(category: SettingCategory): Int =
        when (category) {
            SettingCategory.MANAGEMENT -> CoreR.drawable.dictionary_24px
            SettingCategory.DISPLAY -> CoreR.drawable.keyboard_24px
            SettingCategory.INPUT -> CoreR.drawable.input_24px
            SettingCategory.CONVERSION -> CoreR.drawable.arrows_output_24px
            SettingCategory.BACKUP -> CoreR.drawable.baseline_save_24
            SettingCategory.ADVANCED -> CoreR.drawable.more_vert_24px
            SettingCategory.ABOUT -> CoreR.drawable.question_mark_24dp
        }

    @IdRes
    fun routeDestinationId(key: String): Int? =
        when (key) {
            "setting_route_display" -> R.id.displayPreferenceFragment
            "setting_route_input" -> R.id.inputPreferenceFragment
            "setting_route_conversion" -> R.id.conversionPreferenceFragment
            "setting_route_backup" -> R.id.backupPreferenceFragment
            "setting_route_advanced" -> R.id.advancedPreferenceFragment
            "setting_route_about" -> R.id.aboutPreferenceFragment
            "setting_management_learn_dictionary" -> R.id.navigation_learn_dictionary
            "setting_management_user_dictionary" -> R.id.navigation_user_dictionary
            "setting_management_ng_word" -> R.id.ngWordFragment
            "custom_romaji_preference" -> R.id.romajiMapFragment
            "jasmine_model_status_preference" -> R.id.modelDownloadFragment
            "preference_open_source" -> R.id.openSourceFragment
            "physical_keyboard_shortcut_setting_preference" -> R.id.physicalKeyboardShortcutListFragment
            else -> null
        }

    fun isManagementDestinationKey(key: String): Boolean =
        key in managementDestinationKeys

    fun plainPreferenceInlineEditException(
        key: String,
        @IdRes destinationId: Int,
        highlightPreferenceKey: String?,
    ): SettingDestinationType? = null

    @IdRes
    fun destinationId(destinationType: SettingDestinationType): Int? =
        when (destinationType) {
            is SettingDestinationType.NavDestination -> destinationType.destinationId
            is SettingDestinationType.ManagementDestination -> destinationType.destinationId
            is SettingDestinationType.SwitchPreference -> destinationType.destinationId
            is SettingDestinationType.ListPreference -> destinationType.destinationId
            is SettingDestinationType.SeekBarPreference -> destinationType.destinationId
            is SettingDestinationType.EditTextPreference -> destinationType.destinationId
            is SettingDestinationType.IntPreferenceDialog -> destinationType.destinationId
        }

    fun highlightPreferenceKey(destinationType: SettingDestinationType): String? =
        when (destinationType) {
            is SettingDestinationType.NavDestination -> destinationType.highlightPreferenceKey
            is SettingDestinationType.ManagementDestination -> destinationType.highlightPreferenceKey
            is SettingDestinationType.SwitchPreference -> destinationType.highlightPreferenceKey
            is SettingDestinationType.ListPreference -> destinationType.highlightPreferenceKey
            is SettingDestinationType.SeekBarPreference -> destinationType.highlightPreferenceKey
            is SettingDestinationType.EditTextPreference -> destinationType.highlightPreferenceKey
            is SettingDestinationType.IntPreferenceDialog -> destinationType.highlightPreferenceKey
        }

    fun destination(
        key: String,
        title: String,
        summary: String,
        category: SettingCategory,
        keywords: List<String>,
        @IdRes destinationId: Int,
        @DrawableRes iconRes: Int,
        highlightPreferenceKey: String? = null,
        destinationType: SettingDestinationType? = null,
    ): SettingDestination {
        val localizedKeywords = buildList {
            add(title)
            add(summary)
            add(key)
            addAll(keywords)
        }
        return SettingDestination(
            key = key,
            title = title,
            summary = summary,
            category = category,
            keywords = localizedKeywords,
            destination = destinationType ?: SettingDestinationType.NavDestination(
                destinationId = destinationId,
                highlightPreferenceKey = highlightPreferenceKey,
            ),
            iconRes = iconRes,
        )
    }
}
