package net.pakutoma.jasmine.converter.jasmine_conversion

/**
 * JasmineConversionTables / JasmineConversionDraftConverter のコンポーネント別レイテンシ内訳計測用軽量プロファイラ。
 * 本番推論では tables.profiler == null のためオーバーヘッドゼロ。
 */
class JasmineConversionProfiler {
    var vocabIdNs = 0L; var vocabIdCalls = 0L
    var uniDfCwn1Ns = 0L; var uniDfCwn1Calls = 0L
    var wngNs = 0L; var wngCalls = 0L
    var cwnNs = 0L; var cwnCalls = 0L
    var chrNs = 0L; var chrCalls = 0L
    var w2vNs = 0L; var w2vCalls = 0L
    var lgbmNs = 0L; var lgbmCalls = 0L

    fun reset() {
        vocabIdNs = 0L; vocabIdCalls = 0L
        uniDfCwn1Ns = 0L; uniDfCwn1Calls = 0L
        wngNs = 0L; wngCalls = 0L
        cwnNs = 0L; cwnCalls = 0L
        chrNs = 0L; chrCalls = 0L
        w2vNs = 0L; w2vCalls = 0L
        lgbmNs = 0L; lgbmCalls = 0L
    }

    fun formatBreakdown(totalNs: Long): String {
        val accounted = vocabIdNs + uniDfCwn1Ns + wngNs + cwnNs + chrNs + w2vNs + lgbmNs
        val otherNs = (totalNs - accounted).coerceAtLeast(0L)
        fun row(name: String, ns: Long, calls: Long): String {
            val ms = ns / 1e6
            val pct = if (totalNs > 0L) ns * 100.0 / totalNs else 0.0
            val usPerCall = if (calls > 0L) ns / 1e3 / calls else 0.0
            return "  %-12s %9.1f ms (%5.1f%%) | calls=%9d | %6.2f us/call".format(name, ms, pct, calls, usPerCall)
        }
        return buildString {
            appendLine(row("vocab.id", vocabIdNs, vocabIdCalls))
            appendLine(row("uni+df+cwn1", uniDfCwn1Ns, uniDfCwn1Calls))
            appendLine(row("wng", wngNs, wngCalls))
            appendLine(row("cwn", cwnNs, cwnCalls))
            appendLine(row("chr", chrNs, chrCalls))
            appendLine(row("w2v", w2vNs, w2vCalls))
            appendLine(row("lgbm", lgbmNs, lgbmCalls))
            appendLine("  %-12s %9.1f ms (%5.1f%%)".format("other", otherNs / 1e6, if (totalNs > 0L) otherNs * 100.0 / totalNs else 0.0))
            append("  %-12s %9.1f ms (100.0%%)".format("TOTAL", totalNs / 1e6))
        }
    }
}

/**
 * 粗粒度フェーズ別プロファイラ（判断点・ステップ単位の計測のみなので nanoTime オーバーヘッド極小）。
 * 候補単位キャッシュ（L1/L2/Full および Left/Near/Far 生値ヒット）の実測内訳も併せて集計する。
 */
class JasmineConversionPhaseProfiler {
    var dpNs = 0L
    var candsNs = 0L
    var featPreNs = 0L
    var featNearLocalNgChrNs = 0L
    var featNearCwnNs = 0L
    var featNearCtypeNs = 0L
    var featNearW2vNs = 0L
    var featFarW2vNs = 0L
    var featFarOtherNs = 0L
    var lgbmNs = 0L

    var calls = 0L
    // 実キャッシュヒット実績（候補単位）
    var actualCandTotal = 0L
    var actualCandL1Hit = 0L
    var actualCandL2Hit = 0L
    var actualCandLgbmFull = 0L
    var actualCandLeftHit = 0L
    var actualCandPartAHit = 0L
    var actualCandCwnHit = 0L
    var actualCandCwnDecHit = 0L
    var actualCandRctxHit = 0L
    var actualCandLrPoolHit = 0L
    var actualCandLrDistHit = 0L

    fun reset() {
        dpNs = 0L; candsNs = 0L; featPreNs = 0L
        featNearLocalNgChrNs = 0L; featNearCwnNs = 0L; featNearCtypeNs = 0L; featNearW2vNs = 0L
        featFarW2vNs = 0L; featFarOtherNs = 0L; lgbmNs = 0L
        calls = 0L
        actualCandTotal = 0L; actualCandL1Hit = 0L; actualCandL2Hit = 0L; actualCandLgbmFull = 0L
        actualCandLeftHit = 0L; actualCandPartAHit = 0L; actualCandCwnHit = 0L; actualCandCwnDecHit = 0L
        actualCandRctxHit = 0L; actualCandLrPoolHit = 0L; actualCandLrDistHit = 0L
    }

    fun formatBreakdown(totalNs: Long): String {
        val effTotal = totalNs.coerceAtLeast(1L)
        val featNearTotal = featNearLocalNgChrNs + featNearCwnNs + featNearCtypeNs + featNearW2vNs
        val featFarTotal = featFarW2vNs + featFarOtherNs
        val accounted = dpNs + candsNs + featPreNs + featNearTotal + featFarTotal + lgbmNs
        val loopOtherNs = (effTotal - accounted).coerceAtLeast(0L)
        fun row(name: String, ns: Long): String =
            "  %-22s %9.1f ms (%5.1f%%) | %6.3f ms/key".format(name, ns / 1e6, ns * 100.0 / effTotal, ns / 1e6 / calls.coerceAtLeast(1L))
        return buildString {
            appendLine(row("dp (viterbi+valid)", dpNs))
            appendLine(row("candidates (sort+rest)", candsNs))
            appendLine(row("feat.pre (mozc+cid+rct)", featPreNs))
            appendLine(row("feat.near.ng+chr+ralt", featNearLocalNgChrNs))
            appendLine(row("feat.near.cwn", featNearCwnNs))
            appendLine(row("feat.near.ctype", featNearCtypeNs))
            appendLine(row("feat.near.w2v", featNearW2vNs))
            appendLine(row("feat.far.w2v", featFarW2vNs))
            appendLine(row("feat.far.other(rfar/cw)", featFarOtherNs))
            appendLine(row("lgbm", lgbmNs))
            appendLine(row("loop+nbest+other", loopOtherNs))
            appendLine("  --- SUMMARY ---")
            appendLine(row("SUBTOTAL feat.near", featNearTotal))
            appendLine(row("SUBTOTAL feat.far", featFarTotal))
            appendLine(row("TOTAL", effTotal))
            val aTot = actualCandTotal.coerceAtLeast(1L)
            appendLine(
                "  CAND_ACTUAL total=%d: L1=%d (%.1f%%) L2=%d (%.1f%%) Full=%d (%.1f%%) | hit[left=%.1f%% near=%.1f%% cwn=%.1f%% cwnDec=%.1f%% rctx=%.1f%% lrPool=%.1f%% lrDist=%.1f%%]".format(
                    actualCandTotal,
                    actualCandL1Hit, actualCandL1Hit * 100.0 / aTot,
                    actualCandL2Hit, actualCandL2Hit * 100.0 / aTot,
                    actualCandLgbmFull, actualCandLgbmFull * 100.0 / aTot,
                    actualCandLeftHit * 100.0 / aTot,
                    actualCandPartAHit * 100.0 / aTot,
                    actualCandCwnHit * 100.0 / aTot,
                    actualCandCwnDecHit * 100.0 / aTot,
                    actualCandRctxHit * 100.0 / aTot,
                    actualCandLrPoolHit * 100.0 / aTot,
                    actualCandLrDistHit * 100.0 / aTot,
                )
            )
        }
    }
}
