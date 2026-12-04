package net.pakutoma.jasmine.converter.jasmine_conversion

import android.content.res.AssetManager
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.ln1p

/**
 * Jasmine 変換の完全一致 N-best 候補とシステム辞書の前方一致補完候補を
 * 軽量ステートレス LightGBM モデル（D0）で統合リランキングする。
 *
 * 特徴量定義・float32 丸め・exactCost 計算・exactBias・安定ソートは
 * `jasmine-conversion` の参照実装 (`CompletionRanking.java` / `PhoneSuggestions.java`) と一致させる。
 */
class JasmineCompletionReranker internal constructor(
    private val model: LightGbmModel,
    val exactBias: Double,
    val reserveTop3Exact: Boolean,
    val minInputLength: Int,
) {
    /** リランキング結果の 1 候補。[exactPath] が非 null のときは完全一致候補、null のときは辞書補完候補。 */
    data class RankedSuggestion(
        val surface: String,
        val exactPath: JasmineConversionDraftConverter.ConversionPath?,
        val completionHit: KanaKanjiEngine.SystemCompletionHit?,
        val score: Double,
    )

    /** 共有統計テーブル参照の抽象（単体テストでモック可能にするため）。 */
    interface StatsContext {
        fun wordFeatures(surface: String, out: DoubleArray)
    }

    private class TablesStatsContext(
        private val tables: JasmineConversionTables,
        converter: JasmineConversionDraftConverter,
        left: String,
        useCharCounts: Boolean,
    ) : StatsContext {
        private val older: Int
        private val prev: Int
        private val chars: IntArray?
        private val counts = LongArray(3)

        init {
            val words = converter.segment(left)
            val size = words.size
            prev = if (size == 0) tables.BOS else tables.id(words[size - 1])
            older = if (size < 2) tables.BOS else tables.id(words[size - 2])
            chars = if (useCharCounts) {
                val leftCp = codePointLength(left)
                val start = left.offsetByCodePoints(left.length, -minOf(3, leftCp))
                val tailCount = left.codePointCount(start, left.length)
                val arr = IntArray(tailCount + 1)
                var idx = 0
                var offset = start
                while (offset < left.length) {
                    val cp = left.codePointAt(offset)
                    arr[idx++] = tables.charId(cp)
                    offset += Character.charCount(cp)
                }
                arr
            } else {
                null
            }
        }

        override fun wordFeatures(surface: String, out: DoubleArray) {
            val id = tables.id(surface)
            tables.wordTriAndBiCounts(older, prev, id, counts)
            out[6] = ln1p((if (id < 0) 0L else tables.uni(id)).toDouble())
            out[7] = ln1p(counts[2].toDouble())
            out[8] = ln1p(counts[0].toDouble())
            val charArr = chars ?: run {
                out[9] = 0.0
                out[10] = 0.0
                out[11] = 0.0
                return
            }
            if (surface.isEmpty()) {
                out[9] = 0.0
                out[10] = 0.0
                out[11] = 0.0
                return
            }
            charArr[charArr.size - 1] = tables.charId(surface.codePointAt(0))
            out[9] = 0.0
            out[10] = 0.0
            out[11] = 0.0
            val maxN = minOf(charArr.size, 4)
            for (n in 2..maxN) {
                out[n + 7] = ln1p(tables.charCount(charArr, charArr.size - n, charArr.size).toDouble())
            }
        }
    }

    private class PoolCandidate(
        val surface: String,
        var exactPath: JasmineConversionDraftConverter.ConversionPath? = null,
        var exactRank: Int = 0,
        var exactCost: Int = 0,
        var completionHit: KanaKanjiEngine.SystemCompletionHit? = null,
        var completionRank: Int = 0,
    )

    private val columns: IntArray
    private val expanded: Boolean
    private val useStats: Boolean
    private val useCharCounts: Boolean
    private val useSurfaceShape: Boolean

    init {
        val names = model.featureNames
        columns = IntArray(names.size)
        var extra = false
        var stats = false
        var charCounts = false
        var shape = false
        for (i in names.indices) {
            val name = names[i]
            val idx = FEATURES.indexOf(name)
            require(idx >= 0 && names.indexOf(name) == i) {
                "Unsupported or duplicate completion feature: $name"
            }
            require(idx !in 16..19) {
                "Stateful previous-key feature is not supported in stateless reranker: $name"
            }
            columns[i] = idx
            if (idx >= 23) extra = true
            if (idx in 6..11 || idx in 40..43) stats = true
            if (idx in 9..11) charCounts = true
            if (idx in 30..34) shape = true
        }
        expanded = extra
        useStats = stats
        useCharCounts = charCounts
        useSurfaceShape = shape
    }

    /** 共有統計テーブルと変換器を使って完全一致 N-best と辞書補完候補をリランキングする。 */
    fun rank(
        tables: JasmineConversionTables,
        converter: JasmineConversionDraftConverter,
        connection: (Int, Int) -> Int,
        left: String,
        reading: String,
        exactPaths: List<JasmineConversionDraftConverter.ConversionPath>,
        completions: List<KanaKanjiEngine.SystemCompletionHit>,
    ): List<RankedSuggestion> {
        val statsContext = if (useStats && reading.isNotEmpty()) {
            TablesStatsContext(tables, converter, left, useCharCounts)
        } else {
            null
        }
        return rankInternal(
            statsContext = statsContext,
            connection = connection,
            left = left,
            reading = reading,
            exactPaths = exactPaths,
            completions = completions,
        )
    }

    internal fun rankWithStatsContext(
        statsContext: StatsContext?,
        connection: (Int, Int) -> Int,
        left: String,
        reading: String,
        exactPaths: List<JasmineConversionDraftConverter.ConversionPath>,
        completions: List<KanaKanjiEngine.SystemCompletionHit>,
    ): List<RankedSuggestion> = rankInternal(
        statsContext = statsContext,
        connection = connection,
        left = left,
        reading = reading,
        exactPaths = exactPaths,
        completions = completions,
    )

    private fun rankInternal(
        statsContext: StatsContext?,
        connection: (Int, Int) -> Int,
        left: String,
        reading: String,
        exactPaths: List<JasmineConversionDraftConverter.ConversionPath>,
        completions: List<KanaKanjiEngine.SystemCompletionHit>,
    ): List<RankedSuggestion> {
        if (reading.isEmpty()) return emptyList()

        val n = codePointLength(reading)
        val allow = n >= minInputLength

        val poolBySurface = LinkedHashMap<String, PoolCandidate>(exactPaths.size + completions.size)
        for (path in exactPaths) {
            if (poolBySurface.containsKey(path.surface)) continue
            val entry = PoolCandidate(
                surface = path.surface,
                exactPath = path,
                exactRank = poolBySurface.size + 1,
                exactCost = computeExactPathCost(path, connection),
            )
            poolBySurface[path.surface] = entry
        }
        var compRank = 0
        for (hit in completions) {
            val entry = poolBySurface.getOrPut(hit.surface) { PoolCandidate(surface = hit.surface) }
            if (entry.completionRank == 0) {
                compRank += 1
                entry.completionRank = compRank
                entry.completionHit = hit
            }
        }

        val pool = ArrayList<PoolCandidate>(poolBySurface.size)
        var minExact = Int.MAX_VALUE
        var minCost = Int.MAX_VALUE
        var exactCount = 0
        var completionCount = 0
        var firstExact: PoolCandidate? = null
        var secondExact: PoolCandidate? = null

        for (c in poolBySurface.values) {
            if (c.exactRank == 0 && !(allow && c.completionRank != 0)) continue
            pool.add(c)
            if (c.exactRank > 0) {
                if (c.exactCost < minExact) minExact = c.exactCost
                exactCount += 1
                if (firstExact == null || c.exactRank < firstExact.exactRank) {
                    secondExact = firstExact
                    firstExact = c
                } else if (secondExact == null || c.exactRank < secondExact.exactRank) {
                    secondExact = c
                }
            }
            if (allow && c.completionRank > 0) {
                val cost = c.completionHit!!.cost
                if (cost < minCost) minCost = cost
                completionCount += 1
            }
        }
        if (pool.isEmpty()) return emptyList()

        val x = DoubleArray(if (expanded) FEATURES.size else 23)
        val selected = DoubleArray(columns.size)
        val leftLen = codePointLength(left).toDouble()
        val hasLeft = if (left.isEmpty()) 0.0 else 1.0
        val sentenceStart =
            if (left.isEmpty() || isSentenceEndCodePoint(left.codePointBefore(left.length))) {
                1.0
            } else {
                0.0
            }
        val secondMinusFirstExactCost =
            if (secondExact == null) Double.NaN else (secondExact.exactCost - firstExact!!.exactCost).toDouble()

        val ranked = ArrayList<RankedSuggestion>(pool.size)
        for (c in pool) {
            val e = c.exactRank
            val p = if (allow) c.completionRank else 0
            val hit = c.completionHit
            x[0] = if (e == 0) Double.NaN else e.toDouble()
            x[1] = if (p == 0) Double.NaN else p.toDouble()
            x[2] = n.toDouble()
            val fullReadingLen = if (p == 0) n else codePointLength(hit!!.reading)
            x[3] = if (p == 0) 0.0 else (fullReadingLen - n).toDouble()
            x[4] = if (e > 0) 1.0 else 0.0
            x[5] = if (p > 0) 1.0 else 0.0
            if (useStats && statsContext != null) {
                statsContext.wordFeatures(c.surface, x)
            }
            x[12] = leftLen
            x[13] = pool.size.toDouble()
            x[14] = if (e == 0) Double.NaN else (c.exactCost - minExact).toDouble()
            x[15] = if (p == 0) Double.NaN else (hit!!.cost - minCost).toDouble()
            x[20] = Double.NaN
            x[21] = 0.0
            x[22] = 0.0
            if (expanded) {
                x[23] = if (e == 0) Double.NaN else c.exactCost.toDouble()
                x[24] = if (p == 0) Double.NaN else hit!!.cost.toDouble()
                x[25] = x[23] / n
                x[26] = x[24] / fullReadingLen
                x[27] = secondMinusFirstExactCost
                x[28] = Double.NaN
                x[29] = Double.NaN
                if (useSurfaceShape) {
                    x[31] = 0.0
                    x[32] = 0.0
                    x[33] = 0.0
                    x[34] = 0.0
                    fillSurfaceFeatures(x, c.surface)
                }
                x[35] = fullReadingLen.toDouble()
                x[36] = n.toDouble() / fullReadingLen
                x[37] = exactCount.toDouble()
                x[38] = completionCount.toDouble()
                x[39] = if (e > 0 && p > 0) 1.0 else 0.0
                x[40] = x[7] - x[6]
                x[41] = x[8] - x[7]
                x[42] = if (x[7] > 0.0) 1.0 else 0.0
                x[43] = if (x[8] > 0.0) 1.0 else 0.0
                x[44] = hasLeft
                x[45] = sentenceStart
            }
            for (i in columns.indices) {
                selected[i] = x[columns[i]].toFloat().toDouble()
            }
            val score = model.rawScore(selected) + if (e > 0) exactBias else 0.0
            ranked.add(
                RankedSuggestion(
                    surface = c.surface,
                    exactPath = c.exactPath,
                    completionHit = hit,
                    score = score,
                )
            )
        }

        ranked.sortWith { a, b -> b.score.compareTo(a.score) }

        if (reserveTop3Exact && ranked.size > 3) {
            val hasExactInTop3 = (0 until 3).any { ranked[it].exactPath != null }
            if (!hasExactInTop3) {
                var bestIdx = -1
                var bestRank = Int.MAX_VALUE
                for (i in 3 until ranked.size) {
                    val item = ranked[i]
                    if (item.exactPath != null) {
                        val exactRank = poolBySurface[item.surface]?.exactRank ?: Int.MAX_VALUE
                        if (exactRank < bestRank) {
                            bestRank = exactRank
                            bestIdx = i
                        }
                    }
                }
                if (bestIdx >= 0) {
                    ranked.add(2, ranked.removeAt(bestIdx))
                }
            }
        }

        return ranked
    }

    companion object {
        const val ASSET_DIR = "jasmine_completion"
        const val SELECTION_ASSET_PATH = "$ASSET_DIR/selection.json"
        const val MIN_INPUT_LENGTH = 3
        const val MAX_INPUT_LENGTH = 16
        const val MAX_LOOKAHEAD = 3
        const val MAX_COMPLETION_HITS = 16

        private fun isSentenceEndCodePoint(cp: Int): Boolean =
            cp == '。'.code ||
                cp == '！'.code ||
                cp == '？'.code ||
                cp == '!'.code ||
                cp == '?'.code ||
                cp == '\n'.code

        private val FEATURES = listOf(
            "exact_rank",
            "completion_rank",
            "input_length",
            "completion_length",
            "is_exact",
            "is_completion",
            "log_uni",
            "log_word2",
            "log_word3",
            "log_char2",
            "log_char3",
            "log_char4",
            "left_length",
            "pool_size",
            "exact_cost_gap",
            "completion_cost_gap",
            "previous_rank",
            "rank_change",
            "new_surface",
            "became_exact",
            "history_rank",
            "history_length",
            "history_exact",
            "exact_cost",
            "dictionary_cost",
            "exact_cost_per_kana",
            "dictionary_cost_per_kana",
            "second_minus_first_exact_cost",
            "first_minus_second_rule_score",
            "base_decision_margin",
            "surface_length",
            "han_fraction",
            "hiragana_fraction",
            "katakana_fraction",
            "latin_digit_fraction",
            "full_reading_length",
            "typed_fraction",
            "exact_count",
            "completion_count",
            "exact_and_completion",
            "log_bigram_minus_unigram",
            "log_trigram_minus_bigram",
            "word_bigram_seen",
            "word_trigram_seen",
            "has_left",
            "sentence_start",
        )

        /** APK 内アセット (`assets/jasmine_completion/selection.json` + モデル本体) から読み込む。 */
        @Throws(IOException::class)
        fun openFromAssets(assetManager: AssetManager): JasmineCompletionReranker {
            return openFromStreams(
                selectionStream = assetManager.open(SELECTION_ASSET_PATH),
                openModelStream = { modelName -> assetManager.open("$ASSET_DIR/$modelName") },
            )
        }

        /** ストリームから selection.json と SHA-256 検証済みモデルを読み込む。 */
        @Throws(IOException::class)
        fun openFromStreams(
            selectionStream: InputStream,
            openModelStream: (modelFileName: String) -> InputStream,
        ): JasmineCompletionReranker {
            val spec: JsonObject = selectionStream.use { stream ->
                InputStreamReader(stream, Charsets.UTF_8).use { reader ->
                    JsonParser.parseReader(reader).asJsonObject
                }
            }
            val method = spec.get("method").asString
            if (method != "D0") {
                throw IOException("Unsupported completion reranker method: $method")
            }
            val modelFileName = spec.get("model").asString
            val expectedSha256 = spec.get("model_sha256").asString
            val bias = spec.get("bias").asDouble
            val reserve = spec.get("reserve").asBoolean
            val minimum = spec.get("minimum").asInt

            val modelBytes = openModelStream(modelFileName).use { it.readBytes() }
            val actualSha256 = sha256Hex(modelBytes)
            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                throw IOException(
                    "Completion model SHA-256 mismatch: expected=$expectedSha256 actual=$actualSha256"
                )
            }
            val model = LightGbmModel(ByteArrayInputStream(modelBytes))
            return JasmineCompletionReranker(
                model = model,
                exactBias = bias,
                reserveTop3Exact = reserve,
                minInputLength = minimum,
            )
        }

        internal fun computeExactPathCost(
            path: JasmineConversionDraftConverter.ConversionPath,
            connection: (Int, Int) -> Int,
        ): Int {
            var previousRid = 0
            var totalCost = 0
            for (word in path.words) {
                totalCost += connection(previousRid, word.lid) + word.cost
                previousRid = word.rid
            }
            return totalCost + connection(previousRid, 0)
        }

        private fun codePointLength(s: String): Int = s.codePointCount(0, s.length)

        private fun fillSurfaceFeatures(x: DoubleArray, surface: String) {
            val size = codePointLength(surface)
            x[30] = size.toDouble()
            var i = 0
            while (i < surface.length) {
                val cp = surface.codePointAt(i)
                i += Character.charCount(cp)
                when {
                    cp in 0x3400..0x4dbf ||
                        cp in 0x4e00..0x9fff ||
                        cp in 0xf900..0xfaff ||
                        cp in 0x20000..0x2fa1f ||
                        cp in 0x30000..0x323af -> x[31] += 1.0
                    cp in 0x3040..0x309f -> x[32] += 1.0
                    cp in 0x30a0..0x30ff || cp in 0xff66..0xff9f -> x[33] += 1.0
                    cp in 'a'.code..'z'.code ||
                        cp in 'A'.code..'Z'.code ||
                        cp in '0'.code..'9'.code ||
                        cp in 0xff10..0xff19 ||
                        cp in 0xff21..0xff3a ||
                        cp in 0xff41..0xff5a -> x[34] += 1.0
                }
            }
            val denom = maxOf(1, size).toDouble()
            for (j in 31..34) {
                x[j] /= denom
            }
        }

        private fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = StringBuilder(digest.size * 2)
            for (b in digest) {
                hex.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xff))
            }
            return hex.toString()
        }
    }
}
