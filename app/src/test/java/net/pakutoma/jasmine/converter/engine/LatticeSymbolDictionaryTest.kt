package net.pakutoma.jasmine.converter.engine

import net.pakutoma.jasmine.Louds.LOUDS
import net.pakutoma.jasmine.Louds.with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.converter.ConnectionMatrix
import net.pakutoma.jasmine.converter.TestEngineFactory
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineConversionDraftConverter
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineConversionTables
import net.pakutoma.jasmine.converter.jasmine_conversion.LightGbmModel
import net.pakutoma.jasmine.dictionary.TokenArray
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.kotlin.mock
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.ObjectInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer

class LatticeSymbolDictionaryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private data class SymbolEntry(val surface: String, val lid: Short, val rid: Short, val cost: Short)

    private fun isSingleHalfWidthAsciiSymbol(s: String): Boolean {
        if (s.length != 1) return false
        val c = s[0]
        return c.code in 0x21..0x7E && !c.isLetterOrDigit()
    }

    private fun isSingleSymbolReading(s: String): Boolean =
        s.length == 1 && s[0] !in '\u3041'..'\u3096'

    private fun isKanaReading(s: String): Boolean =
        s.isNotEmpty() && s.all { it in '\u3041'..'\u3096' || it == 'ー' }

    private fun assertTsvMatchesSymbolBinary(
        tsvName: String,
        assetSubDir: String,
    ) {
        val assets = listOf(File("app/src/main/assets"), File("src/main/assets")).first { it.exists() }
        val tsv = listOf(File("tools/dictionary/$tsvName"), File("../tools/dictionary/$tsvName"))
            .first { it.exists() }

        val posIds = assets.resolve("id.def").readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() }
            .associate { line ->
                val (id, name) = line.split(' ', limit = 2)
                name to id.toShort()
            }

        val expectedByReading = tsv.readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("# ") }
            .map { line ->
                val cols = line.split('\t')
                assertEquals("$tsvName must have 4 columns: $line", 4, cols.size)
                val posId = requireNotNull(posIds[cols[2]]) { "Unknown POS in $tsvName: ${cols[2]}" }
                cols[0] to SymbolEntry(
                    surface = Normalizer.normalize(cols[1], Normalizer.Form.NFC),
                    lid = posId,
                    rid = posId,
                    cost = cols[3].toShort(),
                )
            }
            .groupBy({ it.first }, { it.second })

        fun <T> read(relPath: String, decode: (ObjectInputStream) -> T): T =
            ObjectInputStream(BufferedInputStream(FileInputStream(assets.resolve(relPath)))).use(decode)

        val tango = read("$assetSubDir/tango_symbol.dat") { LOUDS().readExternalNotCompress(it) }
        val yomi = read("$assetSubDir/yomi_symbol.dat") { LOUDSWithTermId().readExternalNotCompress(it) }
        val token = read("$assetSubDir/token_symbol.dat") { input -> TokenArray().also { it.readExternal(input) } }
        read("pos_table.dat") { token.readPOSTable(it) }
        val lbsYomi = SuccinctBitVector(yomi.LBS)
        val isLeafYomi = SuccinctBitVector(yomi.isLeaf)
        val tokenBv = SuccinctBitVector(token.bitvector)
        val tangoLbs = SuccinctBitVector(tango.LBS)

        val actualCount = yomi.isLeaf.cardinality()
        assertEquals("Reading count mismatch between $tsvName and bundled $assetSubDir assets", expectedByReading.size, actualCount)

        for ((reading, expectedEntries) in expectedByReading) {
            val nodeIndex = yomi.getNodeIndex(reading, lbsYomi)
            assertTrue("Missing reading '$reading' in bundled $assetSubDir assets", nodeIndex > 0 && yomi.isLeaf[nodeIndex])
            val termId = yomi.getTermId(nodeIndex, isLeafYomi)
            assertTrue("Invalid termId for reading '$reading'", termId > 0)
            val actualEntries = token.getListDictionaryByYomiTermId(termId, tokenBv).map { tok ->
                val surface = when (tok.nodeId) {
                    -2 -> reading
                    -1 -> reading.map { c -> if (c in 'ぁ'..'ゖ') c + 0x60 else c }.joinToString("")
                    else -> tango.getLetter(tok.nodeId, tangoLbs)
                }
                val posIdx = tok.posTableIndex.toInt()
                SymbolEntry(
                    surface = surface,
                    lid = token.leftIds[posIdx],
                    rid = token.rightIds[posIdx],
                    cost = tok.wordCost,
                )
            }
            assertEquals("Entries mismatch for reading '$reading' in $assetSubDir", expectedEntries, actualEntries)
        }
    }

    @Test
    fun bundledSymbolLatticeAssetsMatchSymbolLatticeTsv() {
        assertTsvMatchesSymbolBinary(
            tsvName = "symbol_lattice.tsv",
            assetSubDir = "symbol_lattice",
        )
    }

    @Test
    fun bundledStandaloneSymbolAssetsMatchSymbolTsv() {
        assertTsvMatchesSymbolBinary(
            tsvName = "symbol.tsv",
            assetSubDir = "symbol",
        )
    }

    @Test
    fun symbolLatticeTsvDoesNotMapSingleHalfWidthAsciiSymbolToDifferentSurface() {
        val tsv = listOf(File("tools/dictionary/symbol_lattice.tsv"), File("../tools/dictionary/symbol_lattice.tsv"))
            .first { it.exists() }
        val violations = tsv.readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("# ") }
            .map { it.split('\t') }
            .filter { cols -> isSingleHalfWidthAsciiSymbol(cols[0]) && cols[0] != cols[1] }
        assertTrue(
            "Single half-width ASCII symbol must stay as-is in lattice symbol_lattice.tsv, found: $violations",
            violations.isEmpty(),
        )
    }

    @Test
    fun symbolLatticeTsvDoesNotMapSingleSymbolToDifferentSurface() {
        val tsv = listOf(File("tools/dictionary/symbol_lattice.tsv"), File("../tools/dictionary/symbol_lattice.tsv"))
            .first { it.exists() }
        val violations = tsv.readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("# ") }
            .map { it.split('\t') }
            .filter { cols -> isSingleSymbolReading(cols[0]) && cols[0] != cols[1] }
        assertTrue(
            "Single-character symbol readings must stay passthrough-only in symbol_lattice.tsv, found: $violations",
            violations.isEmpty(),
        )
    }

    @Test
    fun symbolLatticeTsvExcludesKanaReadingPunctuationWhileKeepingSymbolPassthrough() {
        val tsv = listOf(File("tools/dictionary/symbol_lattice.tsv"), File("../tools/dictionary/symbol_lattice.tsv"))
            .first { it.exists() }
        // FineWeb-2 統計の KEEP 対象（超高頻度で暴発しやすい 7 記号）のかな読みを除外する。
        // なお @, &, #, 〜 等の in-sentence 変換用記号は意図的に維持するため Unicode P* 全般は弾かない。
        val excludedHighFreqPunctuation = setOf("。", "、", "．", "・", "？", "！", "…")
        val excludedNoisyPairs = setOf(
            "てん" to ".",
            "など" to "‥",
            "さん" to "＂",
            "せん" to "＂",
        )
        val rows = tsv.readLines(Charsets.UTF_8)
            .filter { it.isNotBlank() && !it.startsWith("# ") }
            .map { it.split('\t') }

        val violations = rows.filter { cols ->
            (isKanaReading(cols[0]) && cols[1] in excludedHighFreqPunctuation) ||
                (cols[0] to cols[1]) in excludedNoisyPairs
        }
        assertTrue(
            "Excluded kana-reading punctuation entries must not exist in symbol_lattice.tsv, found: $violations",
            violations.isEmpty(),
        )

        val pairs = rows.map { it[0] to it[1] }.toSet()
        assertTrue("Symbol passthrough ． -> ． must remain in symbol_lattice.tsv", ("．" to "．") in pairs)
        assertTrue("Symbol passthrough ！ -> ！ must remain in symbol_lattice.tsv", ("！" to "！") in pairs)
        assertTrue("Symbol passthrough ？ -> ？ must remain in symbol_lattice.tsv", ("？" to "？") in pairs)
    }

    @Test
    fun latticeExcludesMaruPeriodAndStandaloneSymbolMapsKagiToCornerBrackets() {
        val matrix = ConnectionMatrix.fromShortArray(TestEngineFactory.readConnectionIds())
        val engine = TestEngineFactory.create(connectionMatrix = matrix)
        ExtensionDictionaryInstaller.install(engine)
        val userDict = mock<UserDictionaryRepository>(stubOnly = true)

        val maruLattice = runBlocking {
            engine.getDraftLatticeWords("まる", userDict, null).first
        }.filter { it.start == 0 && it.readingLength == 2 }.mapTo(HashSet()) { it.surface }
        assertFalse("。 must not be injected into lattice for まる", "。" in maruLattice)
        assertTrue("○ should remain in lattice for まる", "○" in maruLattice)

        val kagiCandidates = runBlocking {
            engine.getCandidatesOriginal(
                input = "かぎ",
                n = 5,
                userDictionaryRepository = userDict,
                learnRepository = null,
                typoCorrectionOffsetScore = 3000,
            )
        }.map { it.string }
        assertTrue("「」 should appear in symbol candidates for かぎ, got: $kagiCandidates", "「」" in kagiCandidates)
        assertFalse("亅 must not appear in symbol candidates for かぎ", "亅" in kagiCandidates)
    }

    @Test
    fun latticeKeepsHalfWidthAsciiSymbolsAsIsAndPreservesKanaAndMultiCharSymbols() {
        val matrix = ConnectionMatrix.fromShortArray(TestEngineFactory.readConnectionIds())
        val engine = TestEngineFactory.create(connectionMatrix = matrix)
        ExtensionDictionaryInstaller.install(engine)
        val userDict = mock<UserDictionaryRepository>(stubOnly = true)

        fun latticeAt(reading: String, pos: Int): Set<String> = runBlocking {
            engine.getDraftLatticeWords(
                input = reading,
                userDictionaryRepository = userDict,
                learnRepository = null,
            ).first
        }.filter { it.start == pos && it.readingLength == 1 }.mapTo(HashSet()) { it.surface }

        // 1文字の半角ASCII記号が全角や別記号に化けないこと
        assertEquals(setOf(","), latticeAt("10,000えん", 2))
        assertEquals(setOf("."), latticeAt("3.14えん", 1))
        assertEquals(setOf("/"), latticeAt("10/20に", 2))
        assertEquals(setOf("("), latticeAt("10(じゅう)えん", 2))
        assertEquals(setOf(")"), latticeAt("10(じゅう)えん", 6))
        assertEquals(setOf("%"), latticeAt("10%おふ", 2))
        assertEquals(setOf("*"), latticeAt("10*20は", 2))
        assertEquals(setOf(","), latticeAt("a,bえん", 1))

        // 1文字の全角記号や ¥・半角括弧も別記号・半角/全角へ化けないこと
        assertEquals(setOf("？"), latticeAt("おさまるかな？", 6))
        assertEquals(setOf("！"), latticeAt("すごい！", 3))
        assertEquals(setOf("＋"), latticeAt("あ＋い", 1))
        assertEquals(setOf("，"), latticeAt("あ，い", 1))
        assertEquals(setOf("－"), latticeAt("あ－い", 1))
        assertEquals(setOf("．"), latticeAt("あ．い", 1))
        assertEquals(setOf("／"), latticeAt("あ／い", 1))
        assertEquals(setOf("："), latticeAt("あ：い", 1))
        assertEquals(setOf("；"), latticeAt("あ；い", 1))
        assertEquals(setOf("＼"), latticeAt("あ＼い", 1))
        assertEquals(setOf("￥"), latticeAt("あ￥い", 1))
        assertEquals(setOf("¥"), latticeAt("100¥えん", 3))
        assertEquals(setOf("｢"), latticeAt("｢あ｣", 0))
        assertEquals(setOf("｣"), latticeAt("｢あ｣", 2))

        // かな読みからの記号変換・複数文字ASCII記号は引き続き格子に含まれること
        val karaWords = runBlocking {
            engine.getDraftLatticeWords("から", userDict, null).first
        }.filter { it.start == 0 && it.readingLength == 2 }.mapTo(HashSet()) { it.surface }
        assertTrue("〜 should stay in lattice for から", "〜" in karaWords)

        val arrowWords = runBlocking {
            engine.getDraftLatticeWords("->えん", userDict, null).first
        }.filter { it.start == 0 && it.readingLength == 2 }.mapTo(HashSet()) { it.surface }
        assertTrue("→ should stay in lattice for ->", "→" in arrowWords)

        // 従来変換 (getCandidatesOriginal) の先頭も半角記号を保持すること
        val top10k = runBlocking {
            engine.getCandidatesOriginal(
                input = "10,000えん",
                n = 5,
                userDictionaryRepository = userDict,
                learnRepository = null,
                typoCorrectionOffsetScore = 3000,
            )
        }
        assertEquals("10,000円", top10k.first().string)
        assertFalse(top10k.any { it.string == "10，000円" })

        // 文末の全角「？」が従来変換 (backwardAStar) でも半角「?」に化けず、単文字「？」では assets/symbol 経由で「?」候補が残ること
        val osamaruTop = runBlocking {
            engine.getCandidatesOriginal(
                input = "おさまるかな？",
                n = 5,
                userDictionaryRepository = userDict,
                learnRepository = null,
                typoCorrectionOffsetScore = 3000,
            )
        }.take(5).map { it.string }
        assertTrue("Expected at least 2 top candidates for おさまるかな？, got: $osamaruTop", osamaruTop.size >= 2)
        assertTrue("Top candidates for おさまるかな？ must preserve full-width ？, got: $osamaruTop", osamaruTop.all { it.endsWith("？") })
        assertFalse("Top candidates for おさまるかな？ must not include half-width ?, got: $osamaruTop", osamaruTop.any { it.endsWith("?") })
        val osamaruTopPrefixes = osamaruTop.map { it.removeSuffix("？") }.distinct()
        assertTrue("Expected distinct converted prefixes for おさまるかな？, got: $osamaruTop", osamaruTopPrefixes.size >= 2)

        val standaloneQuestion = runBlocking {
            engine.getCandidatesOriginal(
                input = "？",
                n = 5,
                userDictionaryRepository = userDict,
                learnRepository = null,
                typoCorrectionOffsetScore = 3000,
            )
        }.map { it.string }
        assertTrue("Standalone ？ should still offer half-width ? via assets/symbol, got: $standaloneQuestion", "?" in standaloneQuestion)
    }

    @Test
    fun convertNBestPreservesTrailingFullWidthQuestionAcrossOneEditCandidates() {
        val matrix = ConnectionMatrix.fromShortArray(TestEngineFactory.readConnectionIds())
        val engine = TestEngineFactory.create(connectionMatrix = matrix)
        ExtensionDictionaryInstaller.install(engine)
        val userDict = mock<UserDictionaryRepository>(stubOnly = true)

        val reading = "おさまるかな？"
        val lattice = runBlocking {
            engine.getDraftLatticeWords(
                input = reading,
                userDictionaryRepository = userDict,
                learnRepository = null,
            ).first
        }
        val words = lattice.map {
            JasmineConversionDraftConverter.Word(
                start = it.start,
                len = it.readingLength,
                surface = it.surface,
                lid = it.leftId.toInt(),
                rid = it.rightId.toInt(),
                cost = it.cost,
            )
        }

        val converter = createLaGapDraftConverter(tmp.newFolder("jasmine_symbol_nbest_model"))
        val nBest = converter.convertNBest(
            left = "",
            reading = reading,
            words = words,
            connection = matrix::cost,
            nBest = 5,
        )
        val surfaces = nBest.map { it.surface }

        assertTrue("Expected at least 2 convertNBest candidates for $reading, got: $surfaces", surfaces.size >= 2)
        assertTrue("All convertNBest candidates for $reading must end with full-width ？, got: $surfaces", surfaces.all { it.endsWith("？") })
        assertFalse("convertNBest candidates for $reading must not end with half-width ?, got: $surfaces", surfaces.any { it.endsWith("?") })
        val distinctPrefixes = surfaces.map { it.removeSuffix("？") }.distinct()
        assertTrue(
            "Expected at least 2 distinct prefixes from convertNBest 1-edit expansion for $reading, got: $surfaces",
            distinctPrefixes.size >= 2,
        )
    }

    private fun createLaGapDraftConverter(dir: File): JasmineConversionDraftConverter {
        writeMinimalPackV2(dir)
        val modelFile = File(dir, "model.txt")
        modelFile.writeText(
            """
            tree
            version=v3
            num_class=1
            num_tree_per_iteration=1
            max_feature_idx=0
            feature_names=mozc.la_gap

            Tree=0
            num_leaves=3
            num_cat=0
            split_feature=0 0
            split_gain=1 1
            threshold=50 150
            decision_type=2 2
            left_child=-1 -2
            right_child=1 -3
            leaf_value=2.0 1.0 -1.0
            end of trees
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
        return JasmineConversionDraftConverter(JasmineConversionTables(dir), LightGbmModel(modelFile))
    }

    private fun writeMinimalPackV2(dir: File) {
        val meta = """
            pack_version=2
            V=2
            N=100
            vecs=0
            char_total=0
            dim=0
            id_bits=21
            char_bits=16
            count_mode=log11
            w2v_mode=none
            w2v_which=none
            pair=0
        """.trimIndent() + "\n"
        File(dir, "meta.txt").writeText(meta, Charsets.UTF_8)
        writeVocabV2(File(dir, "vocab.fc"), listOf("あ" to 0, "い" to 1))
        writeUniV2(File(dir, "uni.v2"), longArrayOf(50L, 30L))
        writeBlockSparseU64(File(dir, "df.v2"), longArrayOf(40L, 25L))
    }

    private fun writeEFBytes(vals: LongArray): ByteArray {
        val n = vals.size
        val u = if (n > 0) vals[n - 1] + 1L else 1L
        var l = 0
        if (n > 0 && u > n.toLong()) {
            val ratio = u / n.toLong()
            while ((1L shl (l + 1)) <= ratio) l++
        }
        val lowBits = n.toLong() * l.toLong()
        val lowWords = LongArray(((lowBits + 63L) / 64L).toInt() + 1)
        val lowMask = if (l == 0) 0L else (1L shl l) - 1L
        val maxHigh = if (n > 0) (vals[n - 1] ushr l) + n.toLong() + 1L else 1L
        val highWords = LongArray(((maxHigh + 63L) / 64L).toInt() + 1)
        val sel = ArrayList<Long>()
        for (i in 0 until n) {
            val v = vals[i]
            if (l > 0) {
                val lv = v and lowMask
                val bp = i.toLong() * l.toLong()
                val w = (bp ushr 6).toInt()
                val off = (bp and 63L).toInt()
                lowWords[w] = lowWords[w] or (lv shl off)
                if (off + l > 64) lowWords[w + 1] = lowWords[w + 1] or (lv ushr (64 - off))
            }
            val pos = (v ushr l) + i.toLong()
            highWords[(pos ushr 6).toInt()] = highWords[(pos ushr 6).toInt()] or (1L shl (pos and 63L).toInt())
            if ((i and 255) == 0) sel.add(pos)
        }
        val buf = ByteBuffer.allocate(32 + sel.size * 4 + lowWords.size * 8 + highWords.size * 8)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(n.toLong())
        buf.putLong(u)
        buf.putInt(l)
        buf.putInt(sel.size)
        buf.putInt(lowWords.size)
        buf.putInt(highWords.size)
        for (p in sel) buf.putInt(p.toInt())
        for (w in lowWords) buf.putLong(w)
        for (w in highWords) buf.putLong(w)
        return buf.array()
    }

    private fun writeVocabV2(file: File, lexOrder: List<Pair<String, Int>>) {
        val lut = charArrayOf('あ', 'い')
        val data = ByteArrayOutputStream().apply {
            write(1); write(0); write(0); write(1); write(1)
        }.toByteArray()
        val permBytes = ByteArray((lexOrder.size * 21 + 7) / 8 + 4)
        for ((idx, pair) in lexOrder.withIndex()) {
            val id = pair.second
            val bp = idx * 21
            val bytePos = bp ushr 3
            val bitOff = bp and 7
            val shifted = id.toLong() shl bitOff
            for (k in 0 until 4) {
                permBytes[bytePos + k] =
                    (permBytes[bytePos + k].toInt() or ((shifted ushr (k * 8)).toInt() and 0xFF)).toByte()
            }
        }
        val total = 24 + lut.size * 2 + 2 * 4 + data.size + permBytes.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(lexOrder.size)
        buf.putInt(lut.size)
        buf.putInt(1)
        buf.putInt(data.size)
        buf.putInt(permBytes.size)
        buf.putInt(0)
        for (ch in lut) buf.putShort(ch.code.toShort())
        buf.putInt(0)
        buf.putInt(data.size)
        buf.put(data)
        buf.put(permBytes)
        file.writeBytes(buf.array())
    }

    private fun writeUniV2(file: File, uni: LongArray) {
        val starts = ArrayList<Long>()
        val vals = ArrayList<Long>()
        for (i in uni.indices) {
            if (i == 0 || uni[i] != uni[i - 1]) {
                starts.add(i.toLong())
                vals.add(uni[i])
            }
        }
        starts.add(uni.size.toLong())
        val revVals = LongArray(vals.size) { vals[vals.size - 1 - it] }
        val s0a = writeEFBytes(longArrayOf())
        val s0b = writeEFBytes(longArrayOf())
        val s1a = writeEFBytes(starts.toLongArray())
        val s1b = writeEFBytes(revVals)
        val buf = ByteBuffer.allocate(40 + s0a.size + s0b.size + s1a.size + s1b.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(uni.size)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(0)
        buf.putInt(s0a.size)
        buf.putInt(s0b.size)
        buf.putInt(uni.size)
        buf.putInt(vals.size)
        buf.putInt(s1a.size)
        buf.putInt(s1b.size)
        buf.put(s0a)
        buf.put(s0b)
        buf.put(s1a)
        buf.put(s1b)
        file.writeBytes(buf.array())
    }

    private fun writeBlockSparseU64(file: File, vals: LongArray) {
        val n = vals.size
        val numBlock = (n + 63) / 64
        val data = ByteArrayOutputStream()
        val offs = IntArray(numBlock + 1)
        for (b in 0 until numBlock) {
            offs[b] = data.size()
            val s = b * 64
            val e = minOf(s + 64, n)
            var mask = 0L
            var maxV = 0L
            val nonZero = ArrayList<Long>()
            for (i in s until e) {
                if (vals[i] != 0L) {
                    mask = mask or (1L shl (i - s))
                    nonZero.add(vals[i])
                    if (vals[i] > maxV) maxV = vals[i]
                }
            }
            if (nonZero.isEmpty()) {
                data.write(0xFF)
            } else {
                var bw = 1
                while (bw < 64 && (1L shl bw) <= maxV) bw++
                data.write(bw)
                data.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(mask).array())
                val pay = ByteArray((nonZero.size * bw + 7) / 8)
                for ((ri, v) in nonZero.withIndex()) {
                    val bp = ri * bw
                    for (k in 0 until bw) {
                        if (((v ushr k) and 1L) != 0L) {
                            val p = bp + k
                            pay[p ushr 3] = (pay[p ushr 3].toInt() or (1 shl (p and 7))).toByte()
                        }
                    }
                }
                data.write(pay)
            }
        }
        offs[numBlock] = data.size()
        val dataBytes = data.toByteArray()
        val buf = ByteBuffer.allocate(16 + (numBlock + 1) * 4 + dataBytes.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(n)
        buf.putInt(numBlock)
        buf.putInt(dataBytes.size)
        buf.putInt(0)
        for (o in offs) buf.putInt(o)
        buf.put(dataBytes)
        file.writeBytes(buf.array())
    }
}
