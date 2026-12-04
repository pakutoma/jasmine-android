package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import android.content.res.XmlResourceParser
import androidx.annotation.IdRes
import androidx.annotation.XmlRes
import net.pakutoma.jasmine.R
import org.xmlpull.v1.XmlPullParser
import java.text.Normalizer
import java.util.Locale

object SettingSearchIndex {

    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private const val APP_NS = "http://schemas.android.com/apk/res-auto"
    private const val SINGLE_CHARACTER_RESULT_LIMIT = 20
    private const val MULTI_CHARACTER_RESULT_LIMIT = 50

    private val extraKeywordsByKey = mapOf(
        "keyboard_theme_mode_preference" to listOf(
            "ライト", "ダーク", "テーマ", "端末の設定に合わせる", "外観",
            "light", "dark", "theme", "system", "default",
        ),
        "keyboard_color_scheme_preference" to listOf(
            "カラー", "色", "配色", "無彩色", "モノクロ", "ジャスミン",
            "color", "palette", "scheme", "monochrome", "jasmine", "theme",
        ),
        "jasmine_conversion_enable_preference" to listOf(
            "jasmine", "conversion", "model", "ai", "enable",
            "ジャスミン", "変換", "モデル", "有効",
        ),
        "jasmine_prediction_enable_preference" to listOf(
            "jasmine", "prediction", "completion", "suggest", "model", "ai",
            "ジャスミン", "予測", "予測変換", "補完", "候補", "モデル",
        ),
        "tenkey_keymap_guide" to listOf(
            "フリックガイド", "キーガイド", "ガイド", "日本語",
            "flick", "guide", "keymap", "japanese",
        ),
        "tenkey_keymap_guide_english" to listOf(
            "フリックガイド", "キーガイド", "ガイド", "英語",
            "flick", "guide", "keymap", "english",
        ),
        "jasmine_model_status_preference" to listOf(
            "model", "download", "jasmine", "conversion", "1gb", "5gb", "10gb", "huggingface",
            "モデル", "ダウンロード", "変換モデル", "削除", "切り替え",
        ),
        "hentaigana_candidate_enable_preference" to listOf(
            "hentaigana", "candidate", "conversion",
            "変体仮名", "変換候補", "候補",
        ),
        "pref_backup_user_dictionary_other_import" to listOf(
            "google", "microsoft", "ime", "mozc", "import", "dictionary",
            "Google日本語入力", "Microsoft IME", "他社辞書", "インポート", "読み込み",
        ),
        "pref_backup_learn_dictionary_export" to listOf(
            "learn", "learned", "export", "backup", "学習", "変換候補", "エクスポート",
        ),
        "pref_backup_ng_word_export" to listOf(
            "ng", "word", "export", "backup", "NGワード", "エクスポート",
        ),
        "pref_backup_ng_word_import" to listOf(
            "ng", "word", "import", "restore", "NGワード", "インポート",
        ),
        "preference_privacy_policy" to listOf(
            "privacy", "policy", "security", "data",
            "プライバシー", "プライバシーポリシー", "セキュリティ", "個人情報",
        ),
        "app_version_preference" to listOf(
            "version", "versionCode", "commit", "hash", "build",
            "バージョン", "コミット", "ハッシュ", "ビルド",
        ),
    )

    private data class PreferenceXmlSource(
        @XmlRes val xmlRes: Int,
        @IdRes val destinationId: Int,
        val category: SettingCategory,
    )

    private data class ParsedSearchQuery(
        val normalized: String,
        val tokens: List<String>,
    )

    private data class ScoredDestination(
        val destination: SettingDestination,
        val score: Int,
    )

    private val highlightableDestinations = setOf(
        R.id.displayPreferenceFragment,
        R.id.inputPreferenceFragment,
        R.id.conversionPreferenceFragment,
        R.id.backupPreferenceFragment,
        R.id.advancedPreferenceFragment,
        R.id.aboutPreferenceFragment,
    )

    fun searchable(context: Context): List<SettingDestination> {
        val topLevel = SettingDestinations.management(context) +
            SettingDestinations.categories(context)
        val xmlItems = sources().flatMap { source ->
            readPreferenceXml(context, source)
        }
        return (topLevel + xmlItems).distinctBy { destination ->
            val targetId = SettingDestinations.destinationId(destination.destination)
            "${destination.key}:${destination.category}:$targetId"
        }
    }

    fun search(
        context: Context,
        destinations: List<SettingDestination>,
        query: String,
    ): List<SettingDestination> {
        val parsedQuery = parseQuery(query)
        if (parsedQuery.tokens.isEmpty()) return emptyList()
        val limit = if (parsedQuery.normalized.filterNot { it.isWhitespace() }.length <= 1) {
            SINGLE_CHARACTER_RESULT_LIMIT
        } else {
            MULTI_CHARACTER_RESULT_LIMIT
        }
        return rankedMatches(context, destinations, parsedQuery).take(limit)
    }

    fun normalizeForSearch(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(Regex("[_\\-.]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun parseQuery(query: String): ParsedSearchQuery {
        val normalized = normalizeForSearch(query)
        return ParsedSearchQuery(
            normalized = normalized,
            tokens = normalized.split(' ').filter { it.isNotBlank() },
        )
    }

    private fun rankedMatches(
        context: Context,
        destinations: List<SettingDestination>,
        query: ParsedSearchQuery,
    ): List<SettingDestination> =
        destinations
            .mapNotNull { destination ->
                score(context, destination, query)?.let { score ->
                    ScoredDestination(destination, score)
                }
            }
            .sortedWith(
                compareByDescending<ScoredDestination> { it.score }
                    .thenBy { it.destination.category.ordinal }
                    .thenBy { it.destination.title }
                    .thenBy { it.destination.key }
            )
            .map { it.destination }

    private fun score(
        context: Context,
        destination: SettingDestination,
        query: ParsedSearchQuery,
    ): Int? {
        val normalizedTitle = normalizeForSearch(destination.title)
        val normalizedKey = normalizeForSearch(destination.key)
        val normalizedSummary = normalizeForSearch(destination.summary)
        val normalizedCategory =
            normalizeForSearch(SettingDestinations.categoryTitle(context, destination.category))
        val coreFields = setOf(normalizedTitle, normalizedKey, normalizedSummary)
        val normalizedKeywords = destination.keywords
            .map(::normalizeForSearch)
            .filter { it.isNotBlank() && it !in coreFields }

        var score = 0
        query.tokens.forEach { token ->
            score += scoreToken(
                token = token,
                title = normalizedTitle,
                key = normalizedKey,
                keywords = normalizedKeywords,
                summary = normalizedSummary,
                category = normalizedCategory,
            ) ?: return null
        }

        if (normalizedTitle == query.normalized) {
            score += 100_000
        } else if (normalizedTitle.startsWith(query.normalized)) {
            score += 8_000
        }

        return score
    }

    private fun scoreToken(
        token: String,
        title: String,
        key: String,
        keywords: List<String>,
        summary: String,
        category: String,
    ): Int? =
        when {
            title == token -> 10_000
            title.startsWith(token) -> 8_000
            title.contains(token) -> 6_000
            key.contains(token) -> 4_500
            keywords.any { it.contains(token) } -> 3_500
            summary.contains(token) -> 2_500
            category.contains(token) -> 1_500
            else -> null
        }

    private fun sources(): List<PreferenceXmlSource> = listOf(
        PreferenceXmlSource(R.xml.pref_display, R.id.displayPreferenceFragment, SettingCategory.DISPLAY),
        PreferenceXmlSource(R.xml.pref_input, R.id.inputPreferenceFragment, SettingCategory.INPUT),
        PreferenceXmlSource(R.xml.pref_conversion, R.id.conversionPreferenceFragment, SettingCategory.CONVERSION),
        PreferenceXmlSource(R.xml.pref_backup, R.id.backupPreferenceFragment, SettingCategory.BACKUP),
        PreferenceXmlSource(R.xml.pref_advanced, R.id.advancedPreferenceFragment, SettingCategory.ADVANCED),
        PreferenceXmlSource(R.xml.pref_about, R.id.aboutPreferenceFragment, SettingCategory.ABOUT),
    )

    private fun readPreferenceXml(
        context: Context,
        source: PreferenceXmlSource,
    ): List<SettingDestination> {
        val parser = context.resources.getXml(source.xmlRes)
        return parser.use {
            buildList {
                while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType == XmlPullParser.START_TAG) {
                        val key = parser.getAttributeValue(ANDROID_NS, "key")
                        if (!key.isNullOrBlank() && !parser.isPreferenceCategoryOrScreen()) {
                            val title = readTextAttribute(context, parser, "title").ifBlank { key }
                            val summary = readSummary(context, parser)
                            val destinationId =
                                SettingDestinations.routeDestinationId(key) ?: source.destinationId
                            val highlightKey =
                                key.takeIf {
                                    destinationId == source.destinationId &&
                                        source.destinationId in highlightableDestinations
                                }
                            add(
                                SettingDestinations.destination(
                                    key = key,
                                    title = title,
                                    summary = summary,
                                    category = source.category,
                                    keywords = buildKeywords(key, title, summary),
                                    destinationId = destinationId,
                                    iconRes = readIcon(parser)
                                        ?: SettingDestinations.defaultIconForCategory(source.category),
                                    highlightPreferenceKey = highlightKey,
                                    destinationType = readDestinationType(
                                        context = context,
                                        parser = parser,
                                        key = key,
                                        destinationId = destinationId,
                                        highlightPreferenceKey = highlightKey,
                                    ),
                                )
                            )
                        }
                    }
                    parser.next()
                }
            }
        }
    }

    private fun readDestinationType(
        context: Context,
        parser: XmlResourceParser,
        key: String,
        @IdRes destinationId: Int,
        highlightPreferenceKey: String?,
    ): SettingDestinationType {
        val fallback = fallbackDestinationType(key, destinationId, highlightPreferenceKey)
        if (SettingDestinations.isManagementDestinationKey(key)) return fallback

        return when (parser.name.substringAfterLast('.')) {
            "SwitchPreferenceCompat",
            "SwitchPreference" -> SettingDestinationType.SwitchPreference(
                preferenceKey = key,
                defaultValue = readBooleanAttribute(context, parser, "defaultValue", false),
                destinationId = destinationId,
                highlightPreferenceKey = highlightPreferenceKey ?: key,
            )

            "ListPreference",
            "DropDownPreference" -> readListPreferenceType(
                context, parser, key, destinationId, highlightPreferenceKey
            ) ?: fallback

            "SeekBarPreference" -> readSeekBarPreferenceType(
                parser, key, destinationId, highlightPreferenceKey
            ) ?: fallback

            "EditTextPreference" -> SettingDestinationType.EditTextPreference(
                preferenceKey = key,
                defaultValue = readTextAttribute(context, parser, "defaultValue"),
                obscureValue = key.contains("password", ignoreCase = true) ||
                    key.contains("secret", ignoreCase = true) ||
                    key.contains("token", ignoreCase = true) ||
                    key.contains("api_key", ignoreCase = true),
                destinationId = destinationId,
                highlightPreferenceKey = highlightPreferenceKey ?: key,
            )

            "Preference" ->
                SettingDestinations.plainPreferenceInlineEditException(
                    key = key,
                    destinationId = destinationId,
                    highlightPreferenceKey = highlightPreferenceKey,
                ) ?: fallback

            else -> fallback
        }
    }

    private fun fallbackDestinationType(
        key: String,
        @IdRes destinationId: Int,
        highlightPreferenceKey: String?,
    ): SettingDestinationType =
        if (SettingDestinations.isManagementDestinationKey(key)) {
            SettingDestinationType.ManagementDestination(
                destinationId = destinationId,
                highlightPreferenceKey = highlightPreferenceKey ?: key,
            )
        } else {
            SettingDestinationType.NavDestination(
                destinationId = destinationId,
                highlightPreferenceKey = highlightPreferenceKey,
            )
        }

    private fun readListPreferenceType(
        context: Context,
        parser: XmlResourceParser,
        key: String,
        @IdRes destinationId: Int,
        highlightPreferenceKey: String?,
    ): SettingDestinationType.ListPreference? {
        val entriesResId = readResourceAttribute(parser, "entries") ?: return null
        val entryValuesResId = readResourceAttribute(parser, "entryValues") ?: return null
        val arraysMatch = runCatching {
            val entries = context.resources.getStringArray(entriesResId)
            val entryValues = context.resources.getStringArray(entryValuesResId)
            entries.isNotEmpty() && entries.size == entryValues.size
        }.getOrDefault(false)
        if (!arraysMatch) return null

        return SettingDestinationType.ListPreference(
            preferenceKey = key,
            entriesResId = entriesResId,
            entryValuesResId = entryValuesResId,
            defaultValue = readTextAttribute(context, parser, "defaultValue"),
            destinationId = destinationId,
            highlightPreferenceKey = highlightPreferenceKey ?: key,
        )
    }

    private fun readSeekBarPreferenceType(
        parser: XmlResourceParser,
        key: String,
        @IdRes destinationId: Int,
        highlightPreferenceKey: String?,
    ): SettingDestinationType.SeekBarPreference? {
        val min = readIntAttribute(parser, "min") ?: 0
        val max = readIntAttribute(parser, "max") ?: return null
        val increment = readIntAttribute(parser, "seekBarIncrement") ?: 1
        val defaultValue = readIntAttribute(parser, "defaultValue") ?: min
        if (max < min || increment <= 0) return null

        return SettingDestinationType.SeekBarPreference(
            preferenceKey = key,
            min = min,
            max = max,
            increment = increment,
            defaultValue = defaultValue.coerceIn(min, max),
            destinationId = destinationId,
            highlightPreferenceKey = highlightPreferenceKey ?: key,
        )
    }

    private fun readTextAttribute(
        context: Context,
        parser: XmlResourceParser,
        name: String,
    ): String {
        return readTextAttribute(context, parser, ANDROID_NS, name)
            .ifBlank { readTextAttribute(context, parser, APP_NS, name) }
    }

    private fun readTextAttribute(
        context: Context,
        parser: XmlResourceParser,
        namespace: String,
        name: String,
    ): String {
        val resourceId = parser.getAttributeResourceValue(namespace, name, 0)
        if (resourceId != 0) {
            return runCatching { context.getString(resourceId) }.getOrDefault("")
        }
        return parser.getAttributeValue(namespace, name).orEmpty()
    }

    private fun readBooleanAttribute(
        context: Context,
        parser: XmlResourceParser,
        name: String,
        defaultValue: Boolean,
    ): Boolean {
        listOf(ANDROID_NS, APP_NS).forEach { namespace ->
            val resourceId = parser.getAttributeResourceValue(namespace, name, 0)
            if (resourceId != 0) {
                return runCatching {
                    context.resources.getBoolean(resourceId)
                }.getOrDefault(defaultValue)
            }
        }

        val raw = parser.getAttributeValue(ANDROID_NS, name)
            ?: parser.getAttributeValue(APP_NS, name)
            ?: return defaultValue
        return when (raw.lowercase(Locale.ROOT)) {
            "true" -> true
            "false" -> false
            else -> defaultValue
        }
    }

    private fun readIntAttribute(
        parser: XmlResourceParser,
        name: String,
    ): Int? =
        parser.getAttributeValue(ANDROID_NS, name)?.toIntOrNull()
            ?: parser.getAttributeValue(APP_NS, name)?.toIntOrNull()

    private fun readResourceAttribute(
        parser: XmlResourceParser,
        name: String,
    ): Int? {
        val androidResourceId = parser.getAttributeResourceValue(ANDROID_NS, name, 0)
        if (androidResourceId != 0) return androidResourceId
        val appResourceId = parser.getAttributeResourceValue(APP_NS, name, 0)
        return appResourceId.takeIf { it != 0 }
    }

    private fun readSummary(context: Context, parser: XmlResourceParser): String {
        val summary = readTextAttribute(context, parser, "summary")
        if (summary == "%s") return ""
        if (summary.isNotBlank()) return summary
        val onOffSummary = listOf(
            readTextAttribute(context, parser, "summaryOn"),
            readTextAttribute(context, parser, "summaryOff"),
        ).filter { it.isNotBlank() }
        return onOffSummary.joinToString(" / ")
    }

    private fun readIcon(parser: XmlResourceParser): Int? {
        val resourceId = parser.getAttributeResourceValue(ANDROID_NS, "icon", 0)
        return resourceId.takeIf { it != 0 }
    }

    private fun XmlResourceParser.isPreferenceCategoryOrScreen(): Boolean =
        when (name.substringAfterLast('.')) {
            "PreferenceCategory",
            "PreferenceScreen" -> true
            else -> false
        }

    private fun buildKeywords(
        key: String,
        title: String,
        summary: String,
    ): List<String> =
        buildList {
            add(key)
            add(title)
            add(summary)
            addAll(key.split('_', '-', '.'))
            addAll(extraKeywordsByKey[key].orEmpty())
        }
}
