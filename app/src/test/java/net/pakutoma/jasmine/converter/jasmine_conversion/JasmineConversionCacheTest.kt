package net.pakutoma.jasmine.converter.jasmine_conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * LightGBM バッチ/木再開評価、後ろ向き Viterbi DP、および
 * 候補単位 3 分割キャッシュ（Left/Near/Far 生値再利用 + cwn/W2V + L1/L2 木再開）の 0-ULP ビット完全一致を検証するテスト。
 */
class JasmineConversionCacheTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun lightGbmBatchAndPartialResumeMatchRawScoreBitExact() {
        val modelFile = File(tmp.newFolder("lgbm_resume"), "model.txt")
        // Feature 0, 1: Part A (不変)
        // Feature 2, 3: Part B (可変)
        // Tree 0: 葉のみの木 (num_leaves=1)
        // Tree 1: Part A のみで葉確定する木 (L2 再開時トラバースゼロ)
        // Tree 2: 根は Part A、子に Part B を持つ木 (L2 再開時に途中ノードから再開)
        // Tree 3: 根が Part B の木 (missingType=2, default_left=0/1 の両方を含む)
        modelFile.writeText(
            """
            tree
            version=v3
            num_class=1
            num_tree_per_iteration=1
            max_feature_idx=3
            feature_names=mozc.la_gap local.log_uni rfar.pmi_max lr.pmi_max

            Tree=0
            num_leaves=1
            leaf_value=0.125

            Tree=1
            num_leaves=3
            num_cat=0
            split_feature=0 1
            split_gain=1 1
            threshold=10.0 2.5
            decision_type=2 10
            left_child=-1 -2
            right_child=1 -3
            leaf_value=0.5 -0.25 1.75

            Tree=2
            num_leaves=4
            num_cat=0
            split_feature=0 2 3
            split_gain=1 1 1
            threshold=0.0 1.5 -inf
            decision_type=10 8 10
            left_child=1 -1 -3
            right_child=2 -2 -4
            leaf_value=-1.1 2.2 3.3 -4.4

            Tree=3
            num_leaves=3
            num_cat=0
            split_feature=2 3
            split_gain=1 1
            threshold=inf 0.0
            decision_type=8 2
            left_child=1 -1
            right_child=-3 -2
            leaf_value=0.75 -0.625 0.3125
            end of trees
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )

        val model = LightGbmModel(modelFile)
        val plan = model.compilePartialPlan(booleanArrayOf(false, false, true, true))
        assertNotNull("simpleOnly small model must compile a PartialPlan", plan)

        val baseXs = arrayOf(
            doubleArrayOf(0.0, 2.5, 1.0, 0.0),
            doubleArrayOf(10.0, Double.NaN, Double.NaN, -1.0),
            doubleArrayOf(25.0, 3.0, 2.0, Double.NaN),
            doubleArrayOf(-5.0, 1.0, 1.5, 5.0),
        )
        val batchScores = DoubleArray(baseXs.size)
        model.rawScores(baseXs, batchScores)
        for (i in baseXs.indices) {
            assertBitExact("rawScores[$i]", model.rawScore(baseXs[i]), batchScores[i])
        }

        val fullIdxs = IntArray(baseXs.size) { it }
        val resumes = Array<ByteArray?>(baseXs.size) { ByteArray(model.treeCount) }
        val recScores = DoubleArray(baseXs.size)
        model.rawScoresAndRecordBatch(baseXs, fullIdxs, baseXs.size, plan!!, resumes, recScores)
        for (i in baseXs.indices) {
            assertBitExact("rawScoresAndRecordBatch[$i]", model.rawScore(baseXs[i]), recScores[i])
        }

        // Part A (0, 1) は完全固定し、Part B (2, 3) だけを極端値・NaN 込みで変更して L2 再開評価
        val updatedXs = arrayOf(
            doubleArrayOf(0.0, 2.5, Double.NaN, 10.0),
            doubleArrayOf(10.0, Double.NaN, 5.0, 0.0),
            doubleArrayOf(25.0, 3.0, Double.NEGATIVE_INFINITY, -0.0),
            doubleArrayOf(-5.0, 1.0, Double.POSITIVE_INFINITY, Double.NaN),
        )
        val resumeScores = DoubleArray(updatedXs.size)
        model.rawScoresFromResumeBatch(updatedXs, fullIdxs, updatedXs.size, resumes, resumeScores)
        for (i in updatedXs.indices) {
            assertBitExact("rawScoresFromResumeBatch[$i]", model.rawScore(updatedXs[i]), resumeScores[i])
        }
    }

    @Test
    fun lightGbmNonSimpleModelReturnsNullPlanAndMatchesRawScoreBitExact() {
        val modelFile = File(tmp.newFolder("lgbm_nonsimple"), "model.txt")
        // decision_type=6 => missingType=1 (zero-as-missing), defaultLeft=true => simpleOnly=false
        modelFile.writeText(
            """
            tree
            version=v3
            num_class=1
            num_tree_per_iteration=1
            max_feature_idx=1
            feature_names=mozc.la_gap rfar.pmi_max

            Tree=0
            num_leaves=3
            num_cat=0
            split_feature=0 1
            split_gain=1 1
            threshold=5.0 0.0
            decision_type=6 4
            left_child=-1 -2
            right_child=1 -3
            leaf_value=1.25 -0.75 0.5
            end of trees
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
        val model = LightGbmModel(modelFile)
        assertNull("zero-as-missing model must not produce a PartialPlan", model.compilePartialPlan(booleanArrayOf(false, true)))

        val xs = arrayOf(
            doubleArrayOf(0.0, 0.0),
            doubleArrayOf(Double.NaN, 1.0),
            doubleArrayOf(10.0, 1e-40),
            doubleArrayOf(10.0, -1.0),
        )
        val idxs = intArrayOf(1, 3)
        val out = DoubleArray(xs.size)
        model.rawScoresBatch(xs, idxs, idxs.size, out)
        for (idx in idxs) {
            assertBitExact("rawScoresBatch[$idx]", model.rawScore(xs[idx]), out[idx])
        }
    }

    @Test
    fun incrementalEditingWithCwnAndW2vMatchesUncachedBitExact() {
        val dir = tmp.newFolder("jasmine_cache_parity_full")
        writeRichMiniPackV2(dir, includeCwn = true, includeW2v = true)

        val featureNames = fullFeatureList()
        val modelFile = writeMultiTreeModel(dir, featureNames)
        val tables = JasmineConversionTables(dir)
        assertTrue("mini pack must enable cwn", tables.hasCwn)
        assertTrue("mini pack must enable vec_in", tables.hasVecIn)
        assertTrue("mini pack must enable vec_out", tables.hasVecOut)

        val model = LightGbmModel(modelFile)
        val cached = JasmineConversionDraftConverter(tables, model).also { it.decisionCacheEnabled = true }
        val uncached = JasmineConversionDraftConverter(tables, model).also { it.decisionCacheEnabled = false }
        val profiler = JasmineConversionPhaseProfiler().also { cached.phaseProfiler = it }

        val conn: (Int, Int) -> Int = { r, l -> ((r * 17 + l * 31) and 63) }

        fun assertStepBitExact(stepLabel: String, left: String, reading: String, words: List<JasmineConversionDraftConverter.Word>) {
            val cachedTraces = ArrayList<Pair<Int, Array<DoubleArray>>>()
            val uncachedTraces = ArrayList<Pair<Int, Array<DoubleArray>>>()
            val cRes = cached.convertNBest(left, reading, words, conn, nBest = 4) { j, x ->
                cachedTraces.add(j to Array(x.size) { x[it].copyOf() })
            }
            val uRes = uncached.convertNBest(left, reading, words, conn, nBest = 4) { j, x ->
                uncachedTraces.add(j to Array(x.size) { x[it].copyOf() })
            }
            assertEquals("$stepLabel: nBest surfaces", uRes.map { it.surface }, cRes.map { it.surface })
            assertEquals("$stepLabel: nBest word paths", uRes.map { it.words }, cRes.map { it.words })
            assertEquals("$stepLabel: trace count", uncachedTraces.size, cachedTraces.size)
            for (t in uncachedTraces.indices) {
                assertEquals("$stepLabel trace[$t].j", uncachedTraces[t].first, cachedTraces[t].first)
                val ux = uncachedTraces[t].second
                val cx = cachedTraces[t].second
                assertEquals("$stepLabel trace[$t].rows", ux.size, cx.size)
                for (r in ux.indices) {
                    assertEquals("$stepLabel trace[$t][$r].cols", ux[r].size, cx[r].size)
                    for (col in ux[r].indices) {
                        assertBitExact("$stepLabel trace[$t][$r][${featureNames[col]}]", ux[r][col], cx[r][col])
                    }
                }
            }
        }

        // 1) 逐次入力: pos=0 には同表記重複語("変換" occ=0,1) + 内容語/機能語候補を配置
        val basePos0 = listOf(
            word(0, 2, "変換", 1, 1, 100),
            word(0, 2, "変換", 2, 2, 130), // 同表記・別品詞 (occ=1)
            word(0, 2, "返還", 1, 1, 120),
            word(0, 2, "へん", 1, 1, 220),
            word(0, 1, "変", 1, 1, 190),
            word(1, 1, "換", 1, 1, 180),
        )
        // len=2: "へん"
        assertStepBitExact("inc-len2", "", "へん", basePos0)
        // len=3: "へんを" -> n1="" -> "を" (Left Hit / Near Miss)
        val step3 = basePos0 + listOf(
            word(2, 1, "を", 1, 1, 50),
            word(2, 1, "尾", 1, 1, 160),
        )
        assertStepBitExact("inc-len3", "", "へんを", step3)
        // len=4: "へんをか" -> n2="" -> "化"(r1) (Left Hit / Near Miss)
        val step4 = step3 + listOf(
            word(3, 1, "化", 1, 1, 40),
            word(3, 1, "か", 1, 1, 90),
        )
        assertStepBitExact("inc-len4", "", "へんをか", step4)
        // len=5: "へんをかえ" -> r2="東京" 追加 (pos=0 は n1/n2/alts 不変だが cwn r2 変化)
        val step5 = step4 + listOf(
            word(4, 1, "東京", 1, 1, 30),
            word(4, 1, "え", 1, 1, 140),
        )
        assertStepBitExact("inc-len5-cwn-r2", "", "へんをかえ", step5)
        // len=6: "へんをかえて" -> r1="化", r2="東京" 不変のまま r3="京都" 追加!
        // pos=0 は partA & cwnR12 がヒットしつつ cwnDecay / rctx / lrPool / lrDist が変化 => updateCwnLrDecayOnly + L2 木再開が発火!
        val step6 = step5 + listOf(
            word(5, 1, "京都", 1, 1, 25),
            word(5, 1, "て", 1, 1, 120),
        )
        assertStepBitExact("inc-len6-cwn-decay-and-l2", "", "へんをかえて", step6)
        // 同一入力再評価 -> L1 + cwn + cwnDec + rctx + lrPool + lrDist 全ヒットが発火!
        assertStepBitExact("inc-len6-repeat-l1", "", "へんをかえて", step6)
        // d0 入れ替わり（"返還" が最安コストになる）
        val step6SwapD0 = listOf(
            word(0, 2, "変換", 1, 1, 210),
            word(0, 2, "変換", 2, 2, 240),
            word(0, 2, "返還", 1, 1, 60),
            word(0, 2, "へん", 1, 1, 220),
            word(2, 1, "を", 1, 1, 50),
            word(2, 1, "尾", 1, 1, 160),
            word(3, 1, "化", 1, 1, 40),
            word(3, 1, "か", 1, 1, 90),
            word(4, 1, "東京", 1, 1, 30),
            word(5, 1, "京都", 1, 1, 25),
        )
        assertStepBitExact("inc-len6-swap-d0", "", "へんをかえて", step6SwapD0)

        // 2) バックスペース（len=6 -> len=4 -> len=3 へ縮退）
        assertStepBitExact("backspace-len4", "", "へんをか", step4)
        assertStepBitExact("backspace-len3", "", "へんを", step3)

        // 3) 途中編集（末尾を別語へ差し替え）
        val step4Edited = step3 + listOf(
            word(3, 1, "テスト", 1, 1, 45),
            word(3, 1, "て", 1, 1, 130),
        )
        assertStepBitExact("edited-len4", "", "へんをて", step4Edited)

        // 4) 左文脈の変更 ("" -> "東京" -> "変換" -> "")
        assertStepBitExact("left-tokyo", "東京", "へんをかえて", step6)
        assertStepBitExact("left-tokyo-repeat", "東京", "へんをかえて", step6)
        assertStepBitExact("left-henkan", "変換", "へんをかえて", step6)
        assertStepBitExact("left-empty-again", "", "へんをかえて", step6)

        // 5) clearDecisionCache() 後の再実行
        cached.clearDecisionCache()
        assertStepBitExact("after-clear", "東京", "へんをかえて", step6)

        // 全キャッシュ経路（Left / Near / cwn / cwnDecay / rctx / lrPool / lrDist / L1 / L2）が実際に発火していることを検証
        assertTrue("Left cache hit must occur", profiler.actualCandLeftHit > 0)
        assertTrue("Near cache hit must occur", profiler.actualCandPartAHit > 0)
        assertTrue("cwnR12 cache hit must occur", profiler.actualCandCwnHit > 0)
        assertTrue("cwnDecay cache hit must occur", profiler.actualCandCwnDecHit > 0)
        assertTrue("rctx cache hit must occur", profiler.actualCandRctxHit > 0)
        assertTrue("lrPool cache hit must occur", profiler.actualCandLrPoolHit > 0)
        assertTrue("lrDist cache hit must occur", profiler.actualCandLrDistHit > 0)
        assertTrue("L1 GBDT skip must occur", profiler.actualCandL1Hit > 0)
        assertTrue("L2 tree resume must occur", profiler.actualCandL2Hit > 0)
    }

    @Test
    fun emptySurfaceWordInLatticeMatchesUncachedAndDoesNotCollideWithEos() {
        val dir = tmp.newFolder("jasmine_empty_surface_eos")
        writeRichMiniPackV2(dir, includeCwn = true, includeW2v = true)
        val featureNames = fullFeatureList()
        val modelFile = writeMultiTreeModel(dir, featureNames)
        val tables = JasmineConversionTables(dir)
        val model = LightGbmModel(modelFile)
        val cached = JasmineConversionDraftConverter(tables, model).also { it.decisionCacheEnabled = true }
        val uncached = JasmineConversionDraftConverter(tables, model).also { it.decisionCacheEnabled = false }
        val conn: (Int, Int) -> Int = { _, _ -> 10 }

        fun assertSame(label: String, reading: String, words: List<JasmineConversionDraftConverter.Word>) {
            val cTraces = ArrayList<Array<DoubleArray>>()
            val uTraces = ArrayList<Array<DoubleArray>>()
            val cRes = cached.convertNBest("", reading, words, conn, nBest = 4) { _, x ->
                cTraces.add(Array(x.size) { x[it].copyOf() })
            }
            val uRes = uncached.convertNBest("", reading, words, conn, nBest = 4) { _, x ->
                uTraces.add(Array(x.size) { x[it].copyOf() })
            }
            assertEquals("$label surfaces", uRes.map { it.surface }, cRes.map { it.surface })
            assertEquals("$label trace count", uTraces.size, cTraces.size)
            for (t in uTraces.indices) {
                for (r in uTraces[t].indices) {
                    for (col in uTraces[t][r].indices) {
                        assertBitExact("$label trace[$t][$r][${featureNames[col]}]", uTraces[t][r][col], cTraces[t][r][col])
                    }
                }
            }
        }

        // n1 が空表記の語("")＋その後ろに n2="東京" がある格子 → 本物の EOS へ遷移してもキャッシュ破損・ズレなし
        val withEmptyN1AndN2 = listOf(
            word(0, 2, "変換", 1, 1, 100),
            word(0, 2, "返還", 1, 1, 120),
            word(2, 1, "", 1, 1, 10),
            word(3, 1, "東京", 1, 1, 20),
        )
        val withEmptyN1AtEnd = listOf(
            word(0, 2, "変換", 1, 1, 100),
            word(0, 2, "返還", 1, 1, 120),
            word(2, 1, "", 1, 1, 10),
        )
        val trueEos = listOf(
            word(0, 2, "変換", 1, 1, 100),
            word(0, 2, "返還", 1, 1, 120),
        )
        assertSame("empty-n1-with-n2", "へんあえ", withEmptyN1AndN2)
        assertSame("empty-n1-at-end", "へんあ", withEmptyN1AtEnd)
        assertSame("true-eos", "へん", trueEos)
        assertSame("back-to-empty-n1-with-n2", "へんあえ", withEmptyN1AndN2)
    }

    @Test
    fun exceptionDuringConvertClearsDecisionCacheWithoutCorruption() {
        val dir = tmp.newFolder("jasmine_cache_exception")
        writeRichMiniPackV2(dir, includeCwn = true, includeW2v = true)
        val featureNames = fullFeatureList()
        val modelFile = writeMultiTreeModel(dir, featureNames)
        val tables = JasmineConversionTables(dir)
        val model = LightGbmModel(modelFile)
        val cached = JasmineConversionDraftConverter(tables, model).also { it.decisionCacheEnabled = true }
        val uncached = JasmineConversionDraftConverter(tables, model).also { it.decisionCacheEnabled = false }
        val conn: (Int, Int) -> Int = { r, l -> ((r * 13 + l * 7) and 31) }

        val words = listOf(
            word(0, 2, "変換", 1, 1, 100),
            word(0, 2, "返還", 1, 1, 110),
            word(2, 1, "を", 1, 1, 40),
            word(2, 1, "尾", 1, 1, 80),
            word(3, 1, "東京", 1, 1, 30),
        )

        // 1) 途中で例外が発生してもキャッシュが壊れたまま残らないことを確認
        var threw = false
        try {
            cached.convertNBest("東京", "へんをえ", words, conn, nBest = 4) { j, _ ->
                if (j == 0) throw IllegalStateException("simulated failure during convert")
            }
            fail("Expected exception was not thrown")
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)

        // 2) 例外直後の正常実行が uncached と全特徴量ビット完全一致することを確認
        val cTraces = ArrayList<Array<DoubleArray>>()
        val uTraces = ArrayList<Array<DoubleArray>>()
        val cRes = cached.convertNBest("東京", "へんをえ", words, conn, nBest = 4) { _, x ->
            cTraces.add(Array(x.size) { x[it].copyOf() })
        }
        val uRes = uncached.convertNBest("東京", "へんをえ", words, conn, nBest = 4) { _, x ->
            uTraces.add(Array(x.size) { x[it].copyOf() })
        }
        assertEquals(uRes.map { it.surface }, cRes.map { it.surface })
        assertEquals(uTraces.size, cTraces.size)
        for (t in uTraces.indices) {
            for (r in uTraces[t].indices) {
                for (col in uTraces[t][r].indices) {
                    assertBitExact("after-exception trace[$t][$r][${featureNames[col]}]", uTraces[t][r][col], cTraces[t][r][col])
                }
            }
        }
    }

    @Test
    fun backwardViterbiTieBreakMatchesStableIndexOrder() {
        val dir = tmp.newFolder("jasmine_viterbi_tiebreak")
        writeRichMiniPackV2(dir, includeCwn = false, includeW2v = false)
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
        val tables = JasmineConversionTables(dir)
        val model = LightGbmModel(modelFile)
        val cached = JasmineConversionDraftConverter(tables, model).also { it.decisionCacheEnabled = true }
        val uncached = JasmineConversionDraftConverter(tables, model).also { it.decisionCacheEnabled = false }

        // 同一 rid/lid・完全同点コストの複数語を並べて添字昇順 tie-break を検証
        val words = listOf(
            word(0, 1, "変換", 1, 1, 100),
            word(0, 1, "返還", 1, 1, 100),
            word(1, 1, "東京", 1, 1, 100),
            word(1, 1, "を", 1, 1, 100),
            word(1, 1, "化", 2, 1, 100),
        )
        val cRes = cached.convertNBest("", "あい", words, { _, _ -> 10 }, nBest = 4)
        val uRes = uncached.convertNBest("", "あい", words, { _, _ -> 10 }, nBest = 4)
        assertEquals(uRes.map { it.surface }, cRes.map { it.surface })
        assertEquals("変換東京", cRes[0].surface)
    }

    private fun word(start: Int, len: Int, surface: String, lid: Int, rid: Int, cost: Int) =
        JasmineConversionDraftConverter.Word(start, len, surface, lid, rid, cost)

    private fun fullFeatureList(): List<String> = listOf(
        // mozc (特別枠含む)
        "mozc.la_gap", "mozc.read_len", "mozc.surf_len", "mozc.same_span",
        "mozc.region_start", "mozc.n_cands", "mozc.n_left", "mozc.kanji", "mozc.kata", "mozc.hira",
        "mozc.cand_end", "mozc.d_cand_end",
        // local / cooc / lnear / right (Left + Near)
        "local.log_uni", "local.d_log_uni", "local.log_df", "local.bi_prev", "local.bi_next", "local.d_bi_next",
        "cooc.pmi_max", "cooc.d_pmi_max", "cooc.sppmi_decay_sum", "cooc.d_sppmi_decay_sum",
        "lnear.pmi_max", "lnear.sppmi_max",
        "right.pmi_max", "right.sppmi_max", "right.d_sppmi_max",
        // ngram / cngram / ralt / lag
        "ngram.lp_c", "ngram.lp_c_minus_d0", "ngram.lp_n1", "ngram.lp_mean", "ngram.d_lp_mean",
        "ngram.lp_c_safe", "ngram.lp_c_safe_minus_d0", "ngram.lp_mean_safe", "ngram.lp_n1_eos", "ngram.lp_chain_eos",
        "cngram.lp_first", "cngram.lp_word_mean", "cngram.lp_next_first", "cngram.lp_window_mean",
        "cngram.lp_next_first_eos", "cngram.lp_next_mean_eos",
        "ralt.lp_max", "ralt.clp_max", "ralt.pmi_max", "ralt.sppmi_max", "ralt.clp_max_full", "ralt.wlp_max",
        "ralt.cos_max", "ralt.cos_gain_z",
        "lag.la_no_wcost",
        // cbnd / ctype (Left + Near 合成)
        "cbnd.left_lp", "cbnd.right_lp", "cbnd.both_lp_sum", "cbnd.d_both_lp_sum",
        "cbnd.left_sppmi", "cbnd.right_sppmi", "cbnd.both_sppmi_sum",
        "ctype.all_kanji", "ctype.d_kanji", "ctype.l_same_script", "ctype.r_same_script", "ctype.alnum_split",
        // cwn (Left + Near + Far decay)
        "cwn.is_cw", "cwn.lp_c", "cwn.l_gain", "cwn.l_sppmi2", "cwn.l_sppmi3",
        "cwn.lp_r1_eos", "cwn.r_gain_eos", "cwn.r_sppmi_real", "cwn.bridge_sppmi3",
        "cwn.chain_lp_mean", "cwn.ctx_pll", "cwn.both_sppmi_sum",
        "cwn.lr_dir_sppmi_decay", "cwn.d_lr_dir_sppmi_decay",
        "cwn.ralt_lp_max", "cwn.ralt_sppmi_max",
        // W2V base + w2v2 (out / io / iodot: Left + Near + Far)
        "vec_w2v.cos_mean", "vec_w2v.cos_max", "vec_w2v.cos_prev", "vec_w2v.cos_next",
        "vec_w2v.rcos_mean", "vec_w2v.rcos_max", "vec_w2v.d_rcos_max",
        "vec_w2vo.cos_mean", "vec_w2vo.cos_max", "vec_w2vo.cos_prev", "vec_w2vo.cos_next",
        "vec_w2vo.rcos_mean", "vec_w2vo.rcos_max",
        "ralt.coso_max", "ralt.coso_gain_z",
        "lr.coso_max", "lr.coso_top2_sum", "lr.coso_pos_sum", "lr.coso_mean", "lr.coso_decay_mean", "lr.coso_near",
        "vec_w2vio.cos_mean", "vec_w2vio.cos_max", "vec_w2vio.cos_prev", "vec_w2vio.cos_next",
        "vec_w2vio.rcos_mean", "vec_w2vio.rcos_max",
        "ralt.cosio_max", "ralt.cosio_gain_z",
        "lr.cosio_max", "lr.cosio_top2_sum", "lr.cosio_pos_sum", "lr.cosio_mean", "lr.cosio_decay_mean", "lr.cosio_near",
        "vec_w2vid.dot_mean", "vec_w2vid.dot_max", "vec_w2vid.dot_prev", "vec_w2vid.dot_next",
        "vec_w2vid.rdot_mean", "vec_w2vid.rdot_max",
        "ralt.dotio_max", "ralt.dotio_gain_z",
        "lr.dotio_max", "lr.dotio_top2_sum", "lr.dotio_pos_sum", "lr.dotio_mean", "lr.dotio_decay_mean", "lr.dotio_near",
        // Part B (Far: rfar / lr pool / lr dist)
        "rfar.n_words", "rfar.pmi_max", "rfar.sppmi_max", "rfar.d_sppmi_max",
        "lr.n_words", "lr.pmi_max", "lr.d_pmi_max", "lr.d_pmi_max_zero",
        "lr.cos_max", "lr.cos_pos_sum", "lr.cos_mean", "lr.cos_decay_mean", "lr.cos_near",
        "lr.sppmi_max", "lr.sppmi_decay_sum", "lr.d_sppmi_decay_sum", "lr.fpmi_mean",
    )

    private fun writeMultiTreeModel(dir: File, featureNames: List<String>): File {
        val idxLaGap = featureNames.indexOf("mozc.la_gap")
        val idxCwnLpC = featureNames.indexOf("cwn.lp_c")
        val idxSameSpan = featureNames.indexOf("mozc.same_span")
        val idxCwnDec = featureNames.indexOf("cwn.lr_dir_sppmi_decay")
        val idxLrCoso = featureNames.indexOf("lr.coso_max")
        val idxRfarN = featureNames.indexOf("rfar.n_words")
        val modelFile = File(dir, "model.txt")
        modelFile.writeText(
            """
            tree
            version=v3
            num_class=1
            num_tree_per_iteration=1
            max_feature_idx=${featureNames.size - 1}
            feature_names=${featureNames.joinToString(" ")}

            Tree=0
            num_leaves=3
            num_cat=0
            split_feature=$idxLaGap $idxCwnLpC
            split_gain=1 1
            threshold=80.0 -5.0
            decision_type=10 10
            left_child=-1 -2
            right_child=1 -3
            leaf_value=1.2 -0.4 0.8

            Tree=1
            num_leaves=4
            num_cat=0
            split_feature=$idxSameSpan $idxCwnDec $idxLrCoso
            split_gain=1 1 1
            threshold=0.5 0.1 0.2
            decision_type=10 10 10
            left_child=1 -1 -3
            right_child=2 -2 -4
            leaf_value=0.3 -0.2 0.6 -0.1

            Tree=2
            num_leaves=3
            num_cat=0
            split_feature=$idxRfarN $idxLrCoso
            split_gain=1 1
            threshold=1.5 0.0
            decision_type=10 10
            left_child=-1 -2
            right_child=1 -3
            leaf_value=0.25 -0.15 0.45
            end of trees
            """.trimIndent() + "\n",
            Charsets.UTF_8,
        )
        return modelFile
    }

    private fun assertBitExact(label: String, expected: Double, actual: Double) {
        if (expected.isNaN() && actual.isNaN()) return
        assertEquals(
            "$label bit mismatch: expected=$expected actual=$actual",
            java.lang.Double.doubleToRawLongBits(expected),
            java.lang.Double.doubleToRawLongBits(actual),
        )
    }

    private fun writeRichMiniPackV2(dir: File, includeCwn: Boolean, includeW2v: Boolean) {
        val vocabWords = listOf("え", "か", "て", "へん", "を", "テスト", "京都", "化", "変", "変換", "尾", "換", "東京", "返還").sorted()
        val v = vocabWords.size
        val dim = if (includeW2v) 4 else 0
        val vecs = if (includeW2v) v else 0
        val meta = buildString {
            appendLine("pack_version=2")
            appendLine("V=$v")
            appendLine("N=1000")
            appendLine("vecs=$vecs")
            appendLine("char_total=0")
            appendLine("dim=$dim")
            appendLine("id_bits=21")
            appendLine("char_bits=16")
            appendLine("count_mode=log11")
            appendLine("w2v_mode=${if (includeW2v) "int8" else "none"}")
            appendLine("w2v_which=${if (includeW2v) "sym" else "none"}")
            appendLine("pair=0")
            if (includeCwn) {
                appendLine("log_max_cw2=2047")
                appendLine("log_max_cw3=2047")
                appendLine("cword_total=5000")
            }
        }
        File(dir, "meta.txt").writeText(meta, Charsets.UTF_8)
        writeVocabV2(File(dir, "vocab.fc"), vocabWords)
        val unis = LongArray(v) { i -> 200L - i * 10L }
        val dfs = LongArray(v) { i -> 150L - i * 8L }
        writeUniV2(File(dir, "uni.v2"), unis)
        writeBlockSparseU64(File(dir, "df.v2"), dfs)

        if (includeW2v) {
            writeSymInt8Vecs(dir, v, dim)
        }
        if (includeCwn) {
            writeMiniCwnTables(dir, vocabWords)
        }
    }

    /** 対称 1 本圧縮 (w2v_which=sym, int8) の小さな vec_in / vec_out を書き出す。 */
    private fun writeSymInt8Vecs(dir: File, v: Int, dim: Int) {
        val i8 = ByteArray(v * dim)
        val scales = ByteBuffer.allocate(v * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (id in 0 until v) {
            scales.putFloat(1.0f + (id % 3) * 0.25f)
            for (d in 0 until dim) {
                val signed = ((id * 29 + d * 43 + 17) % 180) - 90
                i8[id * dim + d] = (if (signed == 0) 11 else signed).toByte()
            }
        }
        File(dir, "vec_in.i8").writeBytes(i8)
        File(dir, "vec_in.scale").writeBytes(scales.array())
        val sign = ByteBuffer.allocate(dim * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (d in 0 until dim) sign.putFloat(if (d % 2 == 0) 1.0f else -1.0f)
        File(dir, "vec_sym.sign").writeBytes(sign.array())
    }

    /** 内容語 1/2/3-gram (cwn1 / cw1..cw3) の小さな実データ表を書き出す。 */
    private fun writeMiniCwnTables(dir: File, sortedVocab: List<String>) {
        val v = sortedVocab.size
        val bound = v + 2 // BOS=v, EOS=v+1
        val idOf = HashMap<String, Int>(v * 2).apply { sortedVocab.forEachIndexed { i, w -> put(w, i) } }
        val cwn1 = LongArray(bound) { i -> if (i < v) 80L + i * 5L else 200L }
        writeBlockSparseU64(File(dir, "cwn1.v2"), cwn1)

        val iHenkan = idOf.getValue("変換")
        val iHenkan2 = idOf.getValue("返還")
        val iKa = idOf.getValue("化")
        val iTokyo = idOf.getValue("東京")
        val iKyoto = idOf.getValue("京都")
        val iBos = v
        val iEos = v + 1

        // 2-gram ペア (a, b) と量子化カウントシンボル (1 or 2)
        val biPairs = listOf(
            (iBos to iHenkan) to 2,
            (iBos to iHenkan2) to 1,
            (iHenkan to iKa) to 2,
            (iHenkan to iTokyo) to 2,
            (iHenkan to iKyoto) to 2,
            (iHenkan to iEos) to 1,
            (iHenkan2 to iKa) to 1,
            (iHenkan2 to iTokyo) to 1,
            (iKa to iTokyo) to 2,
            (iTokyo to iHenkan) to 2,
            (iTokyo to iKyoto) to 2,
        ).sortedBy { it.first.first.toLong() * bound + it.first.second.toLong() }

        val cw1Off = LongArray(bound + 1)
        for ((pair, _) in biPairs) cw1Off[pair.first + 1]++
        for (i in 1..bound) cw1Off[i] += cw1Off[i - 1]
        File(dir, "cw1.off.ef").writeBytes(writeEFBytes(cw1Off))

        val biKeys = LongArray(biPairs.size) { idx ->
            val (a, b) = biPairs[idx].first
            a.toLong() * bound + b.toLong()
        }
        val biSyms = IntArray(biPairs.size) { biPairs[it].second }
        File(dir, "cw2.id.pef").writeBytes(writeSingleBlockPef(biKeys))
        File(dir, "cw2.cnt").writeBytes(writeSimpleHuffCount(biSyms))

        // 3-gram: (iHenkan, iKa) -> iTokyo, (iBos, iHenkan) -> iKa
        val biIndex = HashMap<Pair<Int, Int>, Int>()
        biPairs.forEachIndexed { idx, (pair, _) -> biIndex[pair] = idx }
        fun rankOf(a: Int, b: Int): Long = biIndex.getValue(a to b).toLong() - cw1Off[a]

        val triByAb = HashMap<Int, List<Pair<Long, Int>>>()
        triByAb[biIndex.getValue(iBos to iHenkan)] = listOf(rankOf(iHenkan, iKa) to 2)
        triByAb[biIndex.getValue(iHenkan to iKa)] = listOf(rankOf(iKa, iTokyo) to 2)

        val nBi = biPairs.size
        val cw2Child = LongArray(nBi + 1)
        val cw3Base = LongArray(nBi) { p -> p.toLong() * bound.toLong() }
        val triKeys = ArrayList<Long>()
        val triSyms = ArrayList<Int>()
        for (p in 0 until nBi) {
            cw2Child[p] = triKeys.size.toLong()
            val list = triByAb[p]?.sortedBy { it.first } ?: emptyList()
            for ((rk, sym) in list) {
                triKeys.add(cw3Base[p] + rk)
                triSyms.add(sym)
            }
        }
        cw2Child[nBi] = triKeys.size.toLong()
        File(dir, "cw2.child.ef").writeBytes(writeEFBytes(cw2Child))
        File(dir, "cw3.base.ef").writeBytes(writeEFBytes(cw3Base))
        File(dir, "cw3.id.pef").writeBytes(writeSingleBlockPef(triKeys.toLongArray()))
        File(dir, "cw3.cnt").writeBytes(writeSimpleHuffCount(triSyms.toIntArray()))
    }

    /** 1 ブロック (n <= 128) の Bitmap モード PEF (tag=0xFE) を書き出す。 */
    private fun writeSingleBlockPef(vals: LongArray): ByteArray {
        require(vals.isNotEmpty() && vals.size <= 128)
        val first = vals[0]
        val maxDelta = if (vals.size > 1) (vals.last() - first).toInt() else 1
        val bmLen = (maxDelta + 7) / 8
        val payload = ByteArray(1 + bmLen)
        payload[0] = 0xFE.toByte()
        for (i in 1 until vals.size) {
            val bitPos = (vals[i] - first - 1L).toInt()
            payload[1 + (bitPos ushr 3)] = (payload[1 + (bitPos ushr 3)].toInt() or (1 shl (bitPos and 7))).toByte()
        }
        val firstEf = writeEFBytes(longArrayOf(first))
        val offEf = writeEFBytes(longArrayOf(0L, payload.size.toLong()))
        val buf = ByteBuffer.allocate(32 + firstEf.size + offEf.size + payload.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(vals.size.toLong())
        buf.putLong(1L)
        buf.putLong(firstEf.size.toLong())
        buf.putLong(offEf.size.toLong())
        buf.put(firstEf)
        buf.put(offEf)
        buf.put(payload)
        return buf.array()
    }

    /** シンボル 1(code='0', len=1) / 2(code='1', len=1) の 2 値 Canonical Huffman 表を書き出す。 */
    private fun writeSimpleHuffCount(syms: IntArray): ByteArray {
        require(syms.size <= 64)
        val alpha = 4
        val codeLens = byteArrayOf(0, 1, 1, 0)
        val blkOff = writeEFBytes(longArrayOf(0L))
        val dataBytes = ByteArray(((syms.size + 7) / 8) + 8)
        for (i in syms.indices) {
            val bit = if (syms[i] == 2) 1 else 0
            if (bit != 0) {
                dataBytes[i ushr 3] = (dataBytes[i ushr 3].toInt() or (1 shl (7 - (i and 7)))).toByte()
            }
        }
        val buf = ByteBuffer.allocate(24 + alpha + blkOff.size + dataBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putLong(syms.size.toLong())
        buf.putInt(alpha)
        buf.putInt(0)
        buf.putLong(blkOff.size.toLong())
        buf.put(codeLens)
        buf.put(blkOff)
        buf.put(dataBytes)
        return buf.array()
    }

    private fun writeVocabV2(file: File, words: List<String>) {
        val sortedWords = words.sorted()
        val charSet = sortedWords.flatMap { it.toList() }.toSortedSet()
        val lut = charSet.toCharArray()
        val charToSym = HashMap<Char, Int>(lut.size * 2)
        lut.forEachIndexed { idx, ch -> charToSym[ch] = idx }

        val data = ByteArrayOutputStream()
        var prev = ""
        for ((idx, w) in sortedWords.withIndex()) {
            var lcp = 0
            if (idx > 0) {
                while (lcp < prev.length && lcp < w.length && prev[lcp] == w[lcp]) lcp++
                data.write(lcp)
            }
            val rem = w.length - lcp
            data.write(rem)
            for (k in lcp until w.length) {
                data.write(charToSym.getValue(w[k]))
            }
            prev = w
        }
        val dataBytes = data.toByteArray()
        val permBytes = ByteArray((sortedWords.size * 21 + 7) / 8 + 4)
        for (idx in sortedWords.indices) {
            val bp = idx * 21
            val bytePos = bp ushr 3
            val bitOff = bp and 7
            val shifted = idx.toLong() shl bitOff
            for (k in 0 until 4) {
                permBytes[bytePos + k] =
                    (permBytes[bytePos + k].toInt() or ((shifted ushr (k * 8)).toInt() and 0xFF)).toByte()
            }
        }
        val total = 24 + lut.size * 2 + 2 * 4 + dataBytes.size + permBytes.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(sortedWords.size)
        buf.putInt(lut.size)
        buf.putInt(1)
        buf.putInt(dataBytes.size)
        buf.putInt(permBytes.size)
        buf.putInt(0)
        for (ch in lut) buf.putShort(ch.code.toShort())
        buf.putInt(0)
        buf.putInt(dataBytes.size)
        buf.put(dataBytes)
        buf.put(permBytes)
        file.writeBytes(buf.array())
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
