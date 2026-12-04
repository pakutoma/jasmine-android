package net.pakutoma.jasmine.converter.graph

import java.math.BigInteger

/**
 * ひらがなの読みから日本語の数詞区間を抽出し、変換ラティス用の候補語（算用数字・漢数字）を生成する。
 *
 * 日本語の万進法（4 桁ブロック × 大位：万・億・兆・京・垓）および各桁の音便・連濁規則に基づき、
 * 指定位置 [start] から始まる妥当な数詞区間の切れ目ごとに以下を出力する：
 * - 万・億などの大位のみ漢字にした半角算用数字表記（例: `2015`, `1万2000`, `3億`）
 * - 上記と異なり 6 桁以下の場合は純半角算用数字表記（例: `12000`）
 * - 漢数字表記（例: `二千十五`, `一万二千`, `三億`）
 */
object NumberNodes {
    const val POS_ARABIC: Short = 2044 // 名詞,数,アラビア数字
    const val POS_KANJI: Short = 2046 // 名詞,数,漢数字

    data class NumberWord(val end: Int, val surface: String, val pos: Short, val cost: Int)

    private data class DigitToken(
        val reading: String,
        val value: Int,
        val kanji: String,
        /** 係数 + 桁名で構成される語において桁名が始まる文字位置（例: "にせん" の "せん" は 1）。単独桁は 0。 */
        val unitOffset: Int = 0,
        val terminalOnly: Boolean = false,
        val weakSingleChar: Boolean = false,
        val allowedBigUnits: Set<String>? = null,
    )

    private data class BigUnit(
        val reading: String,
        val kanji: String,
        val exponent: Int,
        val terminalOnly: Boolean = false,
    )

    /**
     * 数詞の読みと先頭が重なる一般語・助数詞の除外語（STOP ワード）リスト。
     * 位置がこれらの語で始まる場合は数詞として切り出さず、直前の数詞区間で読み取りを打ち切る
     * （例: 「にち」「にん」「ごう」「くみ」「せんち」「おくたーぶ」「ちょうめ」など）。
     *
     * Note: 以下の除外語（STOP ワード）リストは Mozc (`prediction/number_decoder.cc`) から移植した。
     * 除外語の単語列そのものに著作権が成立するものではないが、出典への倫理的な帰属表示として明記する。
     */
    private val STOP_WORDS: List<String> = listOf(
        "にぎり", "にち", "にん",
        "しーしー", "しーと", "しーべると", "しあい", "しき", "しつ", "しな", "しゃ",
        "しゅ", "しょう", "しょく", "しりんぐ", "しん",
        "よう",
        "ごう",
        "くだり", "くち", "くみ", "くらす", "くろーな",
        "せんち", "せんと",
        "おくたーぶ",
        "ちょうめ",
    )

    private val STOP_WORDS_BY_FIRST_CHAR: Map<Char, List<String>> =
        STOP_WORDS.groupBy { it[0] }

    // 4 桁ブロック内の各桁（千・百・十・一）の読みと音便・連濁表
    private val THOUSANDS: List<DigitToken> = listOf(
        DigitToken("いちせん", 1000, "一千", unitOffset = 2),
        DigitToken("いっせん", 1000, "一千", unitOffset = 2),
        DigitToken("きゅうせん", 9000, "九千", unitOffset = 3),
        DigitToken("きゅーせん", 9000, "九千", unitOffset = 3),
        DigitToken("よんせん", 4000, "四千", unitOffset = 2),
        DigitToken("ろくせん", 6000, "六千", unitOffset = 2),
        DigitToken("ななせん", 7000, "七千", unitOffset = 2),
        DigitToken("はちせん", 8000, "八千", unitOffset = 2),
        DigitToken("はっせん", 8000, "八千", unitOffset = 2),
        DigitToken("さんぜん", 3000, "三千", unitOffset = 2),
        DigitToken("にせん", 2000, "二千", unitOffset = 1),
        DigitToken("ごせん", 5000, "五千", unitOffset = 1),
        DigitToken("せん", 1000, "千"),
    )

    private val HUNDREDS: List<DigitToken> = listOf(
        DigitToken("いちひゃく", 100, "一百", unitOffset = 2),
        DigitToken("いちひゃっ", 100, "一百", unitOffset = 2, terminalOnly = true),
        DigitToken("きゅうひゃく", 900, "九百", unitOffset = 3),
        DigitToken("きゅーひゃく", 900, "九百", unitOffset = 3),
        DigitToken("きゅうひゃっ", 900, "九百", unitOffset = 3, terminalOnly = true),
        DigitToken("きゅーひゃっ", 900, "九百", unitOffset = 3, terminalOnly = true),
        DigitToken("さんびゃく", 300, "三百", unitOffset = 2),
        DigitToken("さんびゃっ", 300, "三百", unitOffset = 2, terminalOnly = true),
        DigitToken("よんひゃく", 400, "四百", unitOffset = 2),
        DigitToken("よんひゃっ", 400, "四百", unitOffset = 2, terminalOnly = true),
        DigitToken("ろくひゃく", 600, "六百", unitOffset = 2),
        DigitToken("ろくひゃっ", 600, "六百", unitOffset = 2, terminalOnly = true),
        DigitToken("ろっぴゃく", 600, "六百", unitOffset = 2),
        DigitToken("ろっぴゃっ", 600, "六百", unitOffset = 2, terminalOnly = true),
        DigitToken("ななひゃく", 700, "七百", unitOffset = 2),
        DigitToken("ななひゃっ", 700, "七百", unitOffset = 2, terminalOnly = true),
        DigitToken("はちひゃく", 800, "八百", unitOffset = 2),
        DigitToken("はちひゃっ", 800, "八百", unitOffset = 2, terminalOnly = true),
        DigitToken("はっぴゃく", 800, "八百", unitOffset = 2),
        DigitToken("はっぴゃっ", 800, "八百", unitOffset = 2, terminalOnly = true),
        DigitToken("にひゃく", 200, "二百", unitOffset = 1),
        DigitToken("にひゃっ", 200, "二百", unitOffset = 1, terminalOnly = true),
        DigitToken("ごひゃく", 500, "五百", unitOffset = 1),
        DigitToken("ごひゃっ", 500, "五百", unitOffset = 1, terminalOnly = true),
        DigitToken("ひゃく", 100, "百"),
        DigitToken("ひゃっ", 100, "百", terminalOnly = true),
    )

    private val TENS: List<DigitToken> = buildList {
        fun addTen(prefix: String, value: Int, kanji: String) {
            val offset = prefix.length
            add(DigitToken("${prefix}じゅう", value, kanji, unitOffset = offset))
            add(DigitToken("${prefix}じゅー", value, kanji, unitOffset = offset))
            add(DigitToken("${prefix}じゅっ", value, kanji, unitOffset = offset, terminalOnly = true))
        }
        addTen("いち", 10, "一十")
        addTen("きゅう", 90, "九十")
        addTen("きゅー", 90, "九十")
        addTen("さん", 30, "三十")
        addTen("よん", 40, "四十")
        addTen("ろく", 60, "六十")
        addTen("なな", 70, "七十")
        addTen("はち", 80, "八十")
        addTen("に", 20, "二十")
        // 「し」は末尾または「じゅう」の前のみ許容（「しじゅー」「しじゅっ」は不可）
        add(DigitToken("しじゅう", 40, "四十", unitOffset = 1))
        addTen("ご", 50, "五十")
        addTen("", 10, "十")
    }

    private val ONES: List<DigitToken> = listOf(
        DigitToken("きゅう", 9, "九"),
        DigitToken("きゅー", 9, "九"),
        DigitToken("いち", 1, "一"),
        DigitToken("いっ", 1, "一", allowedBigUnits = setOf("ちょう", "けい")),
        DigitToken("さん", 3, "三"),
        DigitToken("よん", 4, "四"),
        DigitToken("ろく", 6, "六"),
        DigitToken("ろっ", 6, "六", allowedBigUnits = setOf("けい")),
        DigitToken("なな", 7, "七"),
        DigitToken("しち", 7, "七", terminalOnly = true),
        DigitToken("はち", 8, "八"),
        DigitToken("はっ", 8, "八", allowedBigUnits = setOf("ちょう", "けい")),
        DigitToken("に", 2, "二"),
        DigitToken("ご", 5, "五"),
        DigitToken("し", 4, "四", terminalOnly = true, weakSingleChar = true),
        DigitToken("よ", 4, "四", terminalOnly = true, weakSingleChar = true),
        DigitToken("く", 9, "九", terminalOnly = true, weakSingleChar = true),
    )

    private val BIG_UNITS: List<BigUnit> = listOf(
        BigUnit("ちょう", "兆", 12),
        BigUnit("まん", "万", 4),
        BigUnit("おく", "億", 8),
        BigUnit("おっ", "億", 8, terminalOnly = true),
        BigUnit("けい", "京", 16),
        BigUnit("がい", "垓", 20),
    )

    private val PLACE_TABLES: Array<List<DigitToken>> = arrayOf(THOUSANDS, HUNDREDS, TENS, ONES)

    private val FIRST_CHARS: Set<Char> = buildSet {
        add('ぜ')
        for (table in PLACE_TABLES) {
            for (tok in table) add(tok.reading[0])
        }
    }

    private const val WEAK_COST = 4000
    private const val PLAIN_ARABIC_MAX_DIGITS = 6

    private data class SmallBlock(
        val end: Int,
        val value: Int,
        val kanji: String,
        val terminalOnly: Boolean,
        val endsWithGemination: Boolean,
        val isWeakSingleChar: Boolean,
        val allowedBigUnits: Set<String>?,
        /** 「にちょう」（「にちょうめ」を除く）では「に」単独での途中出力を抑止し「2兆」のみ出力する。 */
        val suppressStandaloneEmit: Boolean = false,
    )

    private data class EmitKey(val end: Int, val surface: String, val pos: Short)

    private fun startsWithStopWord(s: String, pos: Int): Boolean {
        if (pos >= s.length) return false
        val candidates = STOP_WORDS_BY_FIRST_CHAR[s[pos]] ?: return false
        for (word in candidates) {
            if (!s.startsWith(word, pos)) continue
            // 「にちょう」「にちょうめ」「にちゃん」は「にち」(日) ではなく数詞「に」で始まる例外語
            if (word == "にち" && (s.startsWith("にちょう", pos) || s.startsWith("にちゃん", pos))) {
                continue
            }
            return true
        }
        return false
    }

    /** 読み [s] の位置 [start] から始まる妥当な数詞候補を返す。 */
    fun wordsFrom(s: String, start: Int): List<NumberWord> {
        if (start >= s.length || s[start] !in FIRST_CHARS) return emptyList()
        if (startsWithStopWord(s, start)) return emptyList()

        val out = ArrayList<NumberWord>()
        val seen = HashSet<EmitKey>()

        fun emit(
            end: Int,
            mixedArabic: String,
            plainValue: BigInteger,
            kanji: String,
            weak: Boolean,
        ) {
            val plain = plainValue.toString()
            val digitCount = plain.length
            val baseCost = 1000 * (1 + digitCount)
            val cost = if (weak) maxOf(baseCost, WEAK_COST) else baseCost

            fun addWord(surface: String, pos: Short) {
                val key = EmitKey(end, surface, pos)
                if (seen.add(key)) {
                    out.add(NumberWord(end, surface, pos, cost))
                }
            }

            addWord(mixedArabic, POS_ARABIC)
            if (plain != mixedArabic && digitCount <= PLAIN_ARABIC_MAX_DIGITS) {
                addWord(plain, POS_ARABIC)
            }
            addWord(kanji, POS_KANJI)
        }

        // 単独の「ぜろ」
        if (s.startsWith("ぜろ", start)) {
            emit(
                end = start + 2,
                mixedArabic = "0",
                plainValue = BigInteger.ZERO,
                kanji = "〇",
                weak = false,
            )
            return out
        }

        fun parseBlocks(
            pos: Int,
            maxBigExpExclusive: Int,
            mixedPrefix: String,
            valuePrefix: BigInteger,
            kanjiPrefix: String,
        ) {
            val blocks = collectSmallBlocks(s, pos)
            for (block in blocks) {
                val nextMixed = mixedPrefix + block.value.toString()
                val nextValue = valuePrefix + BigInteger.valueOf(block.value.toLong())
                val nextKanji = kanjiPrefix + block.kanji
                val isWeak = (mixedPrefix.isEmpty() && block.isWeakSingleChar) || block.endsWithGemination
                if (!block.suppressStandaloneEmit) {
                    emit(block.end, nextMixed, nextValue, nextKanji, isWeak)
                }

                if (block.terminalOnly || block.end >= s.length) continue
                if (startsWithStopWord(s, block.end)) continue

                for (unit in BIG_UNITS) {
                    if (unit.exponent >= maxBigExpExclusive) continue
                    if (!s.startsWith(unit.reading, block.end)) continue
                    val allowed = block.allowedBigUnits
                    if (allowed != null && unit.reading !in allowed) continue

                    val unitEnd = block.end + unit.reading.length
                    val unitMixed = mixedPrefix + block.value.toString() + unit.kanji
                    val unitValue = valuePrefix +
                        BigInteger.valueOf(block.value.toLong()) * BigInteger.TEN.pow(unit.exponent)
                    val unitKanji = kanjiPrefix + block.kanji + unit.kanji
                    val unitWeak = unit.reading.endsWith('っ')
                    emit(unitEnd, unitMixed, unitValue, unitKanji, unitWeak)

                    if (!unit.terminalOnly && unitEnd < s.length) {
                        parseBlocks(
                            pos = unitEnd,
                            maxBigExpExclusive = unit.exponent,
                            mixedPrefix = unitMixed,
                            valuePrefix = unitValue,
                            kanjiPrefix = unitKanji,
                        )
                    }
                }
            }
        }

        parseBlocks(
            pos = start,
            maxBigExpExclusive = Int.MAX_VALUE,
            mixedPrefix = "",
            valuePrefix = BigInteger.ZERO,
            kanjiPrefix = "",
        )
        out.sortBy { it.end }
        return out
    }

    /** 位置 [from] から始まる 1..9999 の 4 桁ブロック候補をすべて収集する。 */
    private fun collectSmallBlocks(s: String, from: Int): List<SmallBlock> {
        val results = ArrayList<SmallBlock>()

        fun dfs(
            pos: Int,
            placeIdx: Int,
            valueAcc: Int,
            kanjiAcc: String,
            tokenCount: Int,
        ) {
            if (placeIdx >= PLACE_TABLES.size || pos >= s.length) return
            if (startsWithStopWord(s, pos)) return
            val table = PLACE_TABLES[placeIdx]
            for (tok in table) {
                if (!s.startsWith(tok.reading, pos)) continue
                if (tok.unitOffset > 0 && startsWithStopWord(s, pos + tok.unitOffset)) continue
                val nextPos = pos + tok.reading.length
                // 「10回」「10階」は促音形（「じゅっかい」「じっかい」）が必要であり、
                // 「じゅうかい」「にじゅうかい」等は「重解」「十戒」「二重回線」等と衝突するため抑止する。
                if ((tok.reading.endsWith("じゅう") || tok.reading.endsWith("じゅー")) &&
                    s.startsWith("かい", nextPos)
                ) {
                    break
                }
                val nextVal = valueAcc + tok.value
                val nextKanji = kanjiAcc + tok.kanji
                val nextCount = tokenCount + 1
                val endsGem = tok.reading.endsWith('っ')
                val singleWeak = nextCount == 1 && tok.weakSingleChar
                val isNiChou = tok.reading == "に" &&
                    s.startsWith("ちょう", nextPos) &&
                    !s.startsWith("ちょうめ", nextPos)
                val isNiChoumeOrChan = tok.reading == "に" &&
                    (s.startsWith("ちょうめ", nextPos) || s.startsWith("ちゃん", nextPos))
                results.add(
                    SmallBlock(
                        end = nextPos,
                        value = nextVal,
                        kanji = nextKanji,
                        terminalOnly = tok.terminalOnly || isNiChoumeOrChan,
                        endsWithGemination = endsGem,
                        isWeakSingleChar = singleWeak,
                        allowedBigUnits = tok.allowedBigUnits,
                        suppressStandaloneEmit = isNiChou,
                    )
                )
                if (!tok.terminalOnly && !endsGem && !isNiChou && !isNiChoumeOrChan) {
                    dfs(nextPos, placeIdx + 1, nextVal, nextKanji, nextCount)
                }
                // 同一桁内では最長一致する読みのみ採用する（例: 「よん」で「よ」、「しち」で「し」を重複出力しない）
                break
            }
            // この桁を使わず下位桁へ進む
            dfs(pos, placeIdx + 1, valueAcc, kanjiAcc, tokenCount)
        }

        dfs(from, placeIdx = 0, valueAcc = 0, kanjiAcc = "", tokenCount = 0)
        return results
    }
}
