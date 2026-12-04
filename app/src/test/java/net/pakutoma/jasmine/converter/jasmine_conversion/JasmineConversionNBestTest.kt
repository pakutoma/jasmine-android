package net.pakutoma.jasmine.converter.jasmine_conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class JasmineConversionNBestTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun convertNBestGeneratesRankedDeduplicatedCandidatesWithoutExtraInference() {
        val dir = tmp.newFolder("jasmine_nbest_model")
        writeMinimalPackV2(dir)
        // Feature 0 = mozc.la_gap (always 0.0 for Viterbi best, > 0 for runner-ups).
        // Tree scores smaller mozc.la_gap higher, with distinct scores for 3 buckets:
        //   la_gap <= 50   -> +2.0
        //   50 < la_gap <= 150 -> +1.0
        //   la_gap > 150   -> -1.0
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

        val tables = JasmineConversionTables(dir)
        val model = LightGbmModel(modelFile)
        val converter = JasmineConversionDraftConverter(tables, model)

        // Reading "あいう" (len 3):
        // pos 0..2: "合" (cost 100), "愛" (cost 200 -> la_gap=100), "藍" (cost 400 -> la_gap=300),
        //           duplicate surface "愛" with different POS (cost 210 -> la_gap=110)
        // pos 2..3: "う" (cost 10), "宇" (cost 110 -> la_gap=100)
        val words = listOf(
            JasmineConversionDraftConverter.Word(0, 2, "合", 1, 1, 100),
            JasmineConversionDraftConverter.Word(0, 2, "愛", 1, 1, 200),
            JasmineConversionDraftConverter.Word(0, 2, "愛", 2, 2, 210),
            JasmineConversionDraftConverter.Word(0, 2, "藍", 1, 1, 400),
            JasmineConversionDraftConverter.Word(2, 1, "う", 1, 1, 10),
            JasmineConversionDraftConverter.Word(2, 1, "宇", 1, 1, 120),
        )
        var traceCalls = 0
        val nBest = converter.convertNBest(
            left = "",
            reading = "あいう",
            words = words,
            connection = { _, _ -> 0 },
            nBest = 4,
            trace = { _, _ -> traceCalls++ },
        )

        // Decision points are only pos 0 and pos 2 (2 calls total; 1-edit expansion runs zero extra inference).
        assertEquals(2, traceCalls)
        assertEquals(4, nBest.size)
        // Rank 1 matches convert()
        val top1 = converter.convert("", "あいう", words, { _, _ -> 0 })
        assertEquals(top1, nBest[0].surface)
        assertEquals("合う", nBest[0].surface)
        // Rank 2..3 have margin = 1.0 ("愛う", "合宇"), Rank 4 has margin = 3.0 ("藍う"), duplicate "愛う" is deduplicated.
        assertEquals(listOf("合う", "愛う", "合宇", "藍う"), nBest.map { it.surface })
        assertEquals(listOf("合", "う"), nBest[0].words.map { it.surface })
    }

    @Test
    fun convertNBestStitchesTailGbdtOverrideIntoEarlierOneEditCandidates() {
        val converter = createKataOverrideConverter(tmp.newFolder("jasmine_nbest_stitch_same_rid"))

        // Reading "あいうえお" (len 5):
        // pos 0..2: "治" (cost 100, rid 10), "収" (cost 200, rid 10 -> la_gap=100, margin=1.0)
        // pos 2..4: "かな" (cost 10, lid 10, rid 20)
        // pos 4..5: "か" (cost 100, Mozc best, score=2.0),
        //           "カ" (cost 200, mozc.kata=1.0 -> score=6.0, GBDT overrides tail, margin=4.0)
        val words = listOf(
            JasmineConversionDraftConverter.Word(0, 2, "治", 1, 10, 100),
            JasmineConversionDraftConverter.Word(0, 2, "収", 1, 10, 200),
            JasmineConversionDraftConverter.Word(2, 2, "かな", 10, 20, 10),
            JasmineConversionDraftConverter.Word(4, 1, "か", 20, 30, 100),
            JasmineConversionDraftConverter.Word(4, 1, "カ", 20, 30, 200),
        )
        var traceCalls = 0
        val nBest = converter.convertNBest(
            left = "",
            reading = "あいうえお",
            words = words,
            connection = { _, _ -> 0 },
            nBest = 4,
            trace = { _, _ -> traceCalls++ },
        )

        // Decision points are only pos 0 and pos 4 (pos 2 has 1 candidate -> skipped; zero extra inference).
        assertEquals(2, traceCalls)
        val top1 = converter.convert("", "あいうえお", words, { _, _ -> 0 })
        assertEquals("治かなカ", top1)
        assertEquals(top1, nBest[0].surface)
        // Rank 2 ("収" at j=0) stitches top-1's GBDT-overridden tail ("かなカ") instead of Mozc's "かなか".
        assertEquals(listOf("治かなカ", "収かなカ", "治かなか"), nBest.map { it.surface })
        assertEquals(listOf("収", "かな", "カ"), nBest[1].words.map { it.surface })
    }

    @Test
    fun convertNBestProtectsRidMismatchAndReconvergesDownstream() {
        val converter = createKataOverrideConverter(tmp.newFolder("jasmine_nbest_rid_guard"))
        val connection: (Int, Int) -> Int = { rid, lid ->
            when {
                (rid == 10 && lid == 11) || (rid == 11 && lid == 10) -> 5000
                (rid == 20 && lid == 21) || (rid == 21 && lid == 20) -> 5000
                else -> 0
            }
        }

        // Case A: rid mismatch at j=0 (rid=11 != 10) blocks immediate stitching of "の",
        // but bridging word "を" (lid=11, rid=20) re-converges on rid=20 at pos 4 and inherits "カ".
        val reconvergeWords = listOf(
            JasmineConversionDraftConverter.Word(0, 2, "治", 1, 10, 100),
            JasmineConversionDraftConverter.Word(0, 2, "収", 1, 11, 200),
            JasmineConversionDraftConverter.Word(2, 2, "の", 10, 20, 10),
            JasmineConversionDraftConverter.Word(2, 2, "を", 11, 20, 10),
            JasmineConversionDraftConverter.Word(4, 1, "か", 20, 30, 100),
            JasmineConversionDraftConverter.Word(4, 1, "カ", 20, 30, 200),
        )
        val reconvergeNBest = converter.convertNBest(
            left = "",
            reading = "あいうえお",
            words = reconvergeWords,
            connection = connection,
            nBest = 4,
        )
        assertEquals("治のカ", reconvergeNBest[0].surface)
        assertEquals("収をカ", reconvergeNBest[1].surface)
        assertEquals(listOf("収", "を", "カ"), reconvergeNBest[1].words.map { it.surface })

        // Case B: bridging word "を" keeps a different rid (rid=21 != 20) at pos 4,
        // so it must NOT forcibly stitch incompatible "カ" (lid=20) and falls back to follow ("き").
        val noReconvergeWords = listOf(
            JasmineConversionDraftConverter.Word(0, 2, "治", 1, 10, 100),
            JasmineConversionDraftConverter.Word(0, 2, "収", 1, 11, 200),
            JasmineConversionDraftConverter.Word(2, 2, "の", 10, 20, 10),
            JasmineConversionDraftConverter.Word(2, 2, "を", 11, 21, 10),
            JasmineConversionDraftConverter.Word(4, 1, "か", 20, 30, 100),
            JasmineConversionDraftConverter.Word(4, 1, "カ", 20, 30, 200),
            JasmineConversionDraftConverter.Word(4, 1, "き", 21, 30, 100),
        )
        val noReconvergeNBest = converter.convertNBest(
            left = "",
            reading = "あいうえお",
            words = noReconvergeWords,
            connection = connection,
            nBest = 4,
        )
        assertEquals("治のカ", noReconvergeNBest[0].surface)
        assertEquals("収をき", noReconvergeNBest[1].surface)
        assertEquals(listOf("収", "を", "き"), noReconvergeNBest[1].words.map { it.surface })
    }

    @Test
    fun convertNBestHandlesBoundaryShiftReconvergenceAndFallback() {
        val converter = createKataOverrideConverter(tmp.newFolder("jasmine_nbest_boundary_shift"))
        val connection: (Int, Int) -> Int = { rid, lid ->
            if ((rid == 10 && lid != 10) || (rid == 15 && lid != 15) || (rid == 16 && lid != 16)) 5000 else 0
        }

        // Top-1 boundaries: [0..2 "あ", 2..4 "い", 4..5 "カ"] (GBDT overrides "か" -> "カ").
        // Case A: alt "甲"(0..3) -> next "乙"(3..4, rid=20) crosses boundary 2, skips pos 3 (not in top-1),
        //         then re-converges at pos 4 with matching rid=20 and inherits "カ" -> "甲乙カ".
        // Case B: alt "丙"(0..3) -> next "丁"(3..5) never hits a top-1 boundary before EOS,
        //         so it falls back to follow -> "丙丁".
        val words = listOf(
            JasmineConversionDraftConverter.Word(0, 2, "あ", 1, 10, 50),
            JasmineConversionDraftConverter.Word(2, 2, "い", 10, 20, 50),
            JasmineConversionDraftConverter.Word(0, 3, "甲", 1, 15, 100),
            JasmineConversionDraftConverter.Word(3, 1, "乙", 15, 20, 100),
            JasmineConversionDraftConverter.Word(0, 3, "丙", 1, 16, 110),
            JasmineConversionDraftConverter.Word(3, 2, "丁", 16, 30, 200),
            JasmineConversionDraftConverter.Word(4, 1, "か", 20, 30, 100),
            JasmineConversionDraftConverter.Word(4, 1, "カ", 20, 30, 200),
        )
        val nBest = converter.convertNBest(
            left = "",
            reading = "あいうえお",
            words = words,
            connection = connection,
            nBest = 4,
        )

        assertEquals("あいカ", nBest[0].surface)
        // "甲"(la=300, la_gap=100, margin=1.0) -> stitches "カ" at pos 4 -> "甲乙カ"
        assertEquals("甲乙カ", nBest[1].surface)
        assertEquals(listOf("甲", "乙", "カ"), nBest[1].words.map { it.surface })
        // "丙"(la=310, la_gap=110, margin=1.0, laGap=110) -> no boundary convergence -> fallback "丙丁"
        assertEquals("丙丁", nBest[2].surface)
        assertEquals(listOf("丙", "丁"), nBest[2].words.map { it.surface })
    }

    @Test
    fun convertNBestReturnsEmptyWhenNoCompletePathExists() {
        val dir = tmp.newFolder("jasmine_nbest_empty")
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
            num_leaves=1
            leaf_value=0.0
            end of trees
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
        val converter = JasmineConversionDraftConverter(JasmineConversionTables(dir), LightGbmModel(modelFile))
        // Gap at index 1..2 prevents reaching end of "あいう"
        val words = listOf(
            JasmineConversionDraftConverter.Word(0, 1, "あ", 1, 1, 100),
            JasmineConversionDraftConverter.Word(2, 1, "う", 1, 1, 100),
        )
        val result = converter.convertNBest("", "あいう", words, { _, _ -> 0 }, nBest = 4)
        assertTrue(result.isEmpty())
    }

    @Test
    fun runtimeReturnsNullWhenModelMissingOrReadingExceedsLimit() = kotlinx.coroutines.runBlocking {
        val emptyDir = tmp.newFolder("jasmine_missing_model")
        val runtime = JasmineConversionRuntime(emptyDir)
        try {
            assertEquals(false, runtime.isModelAvailable())
            val lattice = listOf(
                net.pakutoma.jasmine.converter.engine.KanaKanjiEngine.DraftLatticeWord(
                    start = 0,
                    readingLength = 2,
                    surface = "今日",
                    leftId = 1,
                    rightId = 1,
                    cost = 100,
                )
            )
            // Missing model -> returns null for fallback
            val missingOut = runtime.convertNBestFromLattice(
                lattice = lattice,
                connection = { _, _ -> 0 },
                left = "",
                reading = "きょう",
                nBest = 4,
            )
            assertEquals(null, missingOut)

            // Over MAX_READING -> returns null immediately without loading
            val longReading = "あ".repeat(JasmineConversionRuntime.MAX_READING + 1)
            val longOut = runtime.convertNBestFromLattice(
                lattice = lattice,
                connection = { _, _ -> 0 },
                left = "",
                reading = longReading,
                nBest = 4,
            )
            assertEquals(null, longOut)
        } finally {
            runtime.onDestroy()
        }
    }

    private fun createKataOverrideConverter(dir: File): JasmineConversionDraftConverter {
        writeMinimalPackV2(dir)
        val modelFile = File(dir, "model.txt")
        modelFile.writeText(
            """
            tree
            version=v3
            num_class=1
            num_tree_per_iteration=1
            max_feature_idx=1
            feature_names=mozc.la_gap mozc.kata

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

            Tree=1
            num_leaves=2
            num_cat=0
            split_feature=1
            split_gain=1
            threshold=0.5
            decision_type=2
            left_child=-1
            right_child=-2
            leaf_value=0.0 5.0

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
