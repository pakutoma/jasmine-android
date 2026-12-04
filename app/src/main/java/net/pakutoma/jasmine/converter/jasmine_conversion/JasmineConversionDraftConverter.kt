package net.pakutoma.jasmine.converter.jasmine_conversion

import java.io.File
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.sqrt

/**
 * JasmineConversion のオンデバイス推論エンジン（GBDT リランカー）。
 * モデルの feature_names に応じて必要な特徴量グループだけを計算する動的計画に対応し、
 * 異なる特徴量構成のモデルをそのままロード・推論できる。
 *
 * 文字数は参照実装と同じくコードポイントで数える (左文脈の区切り、文字の n-gram、表記の長さ)。
 *
 * スレッド安全性: 内部に打鍵跨ぎの候補キャッシュ・内積キャッシュ・DP 再利用バッファを保持するため
 * 単一ワーカースレッドからの逐次呼び出しを前提とする（スレッドセーフではない）。
 */
class JasmineConversionDraftConverter(private val tables: JasmineConversionTables, private val model: LightGbmModel) {

    data class Word(val start: Int, val len: Int, val surface: String, val lid: Int, val rid: Int, val cost: Int)

    /** 変換結果の 1 経路（全文表記と構成語列）。 */
    data class ConversionPath(val surface: String, val words: List<Word>)

    private class AltCandidate(val j: Int, val altWordId: Int, val margin: Double, val laGap: Int)

    private class DpResult(val g: IntArray, val next: IntArray, val validByStart: Array<IntArray>)

    /** rest = Mozc の続きの語 (文末まで)、alts = 後ろに来る語の上位 RIGHT_ALTERNATIVES 通りと、その次の語。 */
    private class Cand(
        val word: Int, val la: Int, val surface: String, val start: Int, val len: Int, val cost: Int, val n1: String, val n2: String,
        val n1Idx: Int, val n2Idx: Int,
        val rest: List<String>, val alts: List<Pair<String, String>>,
        val altFirstIdxs: IntArray, val altSecondIdxs: IntArray,
    )

    private class AltsEntry(
        val pairs: List<Pair<String, String>>,
        val firstIdxs: IntArray,
        val secondIdxs: IntArray,
    )

    private class CwnTailInfo(
        val r1Empty: Boolean,
        val r1EosId: Int,
        val r2EosId: Int,
        val nearRIds: IntArray,
        val nearRLen: Int,
    )

    private class SurfCharLp(
        val lps: DoubleArray,
        val sum: Double,
        val tailCtx: IntArray,
        val tailCtxKey: Long,
    )

    private data class CandKey(val surface: String, val len: Int, val occ: Int)

    private class CandEntry(
        nRawSlots: Int,
        nFeatures: Int,
    ) {
        var hasLeft: Boolean = false
        var leftLpC: Double = Double.NaN
        var leftLpCSafe: Double = 0.0
        var leftSurfChar: SurfCharLp? = null
        var cbndLastCp: Int = -1
        var cbndLeftLp: Double = Double.NaN
        var cbndLeftPmiZero: Double = Double.NaN
        var cbndLeftSppmi: Double = Double.NaN
        var ctypeClScript: Int = SCRIPT_NONE
        var ctypeLeftAlnum: Boolean = false
        var cwnLeftLpC: Double = 0.0
        var cwnLeftGain: Double = 0.0
        var cwnLeftSppmiMax: Double = 0.0

        var hasPartA: Boolean = false
        var n1: String = ""
        var n2: String = ""
        var alts: List<Pair<String, String>> = emptyList()

        var hasCbnd: Boolean = false
        var cbndNextCp: Int = Int.MIN_VALUE

        var hasCwnR12: Boolean = false
        var cwnR1Empty: Boolean = true
        var cwnR1EosId: Int = -1
        var cwnR2EosId: Int = -1

        var hasCwnDecay: Boolean = false
        var cwnNearRIds: IntArray = EMPTY_INT_ARRAY
        var cwnNearRLen: Int = -1
        var cwnAnyNear: Boolean = false
        var cwnIsCW: Boolean = false
        var cwnCwId: Int = -1
        var cwnCwC1: Double = 0.0
        var cwnLeftDecaySum: Double = 0.0

        var hasRctx: Boolean = false
        var rctx: ArrayList<String>? = null

        var hasLrPool: Boolean = false
        var lrctx: List<String>? = null

        var hasLrDist: Boolean = false
        var lrWords: List<String>? = null
        var lrW: DoubleArray? = null

        val raw: DoubleArray = DoubleArray(nRawSlots)

        var hasLastEval: Boolean = false
        val lastX: DoubleArray = DoubleArray(nFeatures)
        var lastScore: Double = 0.0
        var lgbmResume: ByteArray? = null
    }

    private class PosCache(
        val prefixWords: List<String>,
        val regionStart: Boolean,
    ) {
        val byCand = HashMap<CandKey, CandEntry>(32)
    }

    /** 1 回の convertNBest() 内で語単位の ID/ベクトル/文字ID/終端集約を共有する遅延確保キャッシュ。 */
    private inner class CallMemo(
        private val words: List<Word>,
        private val next: IntArray,
    ) {
        private val size = words.size
        private val wId = IntArray(size) { UNINIT_ID }
        private val wContent = ByteArray(size) // 0=uninit, 1=false, 2=true
        private var wCharIds: Array<IntArray?>? = null
        private var wInUnitState: ByteArray? = null
        private var wInUnit: Array<FloatArray?>? = null
        private var wOutUnitState: ByteArray? = null
        private var wOutUnit: Array<FloatArray?>? = null
        private var wOutRawState: ByteArray? = null
        private var wOutRaw: Array<FloatArray?>? = null
        private var wInRawState: ByteArray? = null
        private var wInRaw: Array<FloatArray?>? = null

        private var restMemo: Array<List<String>?>? = null
        private var rctxMemo: Array<ArrayList<String>?>? = null
        private var rctxIdxMemo: Array<IntArray?>? = null
        private var cwnTailMemo: Array<CwnTailInfo?>? = null

        // n1Idx ごとの右文脈ベクトル列＆平均（必要時のみ遅延確保）
        private var rvInUnitMemo: Array<List<FloatArray>?>? = null
        private var rvInUnitMeanState: ByteArray? = null
        private var rvInUnitMeanMemo: Array<FloatArray?>? = null
        private var rvOutUnitMemo: Array<List<FloatArray>?>? = null
        private var rvOutUnitMeanState: ByteArray? = null
        private var rvOutUnitMeanMemo: Array<FloatArray?>? = null
        private var rvOutRawMemo: Array<List<FloatArray>?>? = null
        private var rvOutRawMeanState: ByteArray? = null
        private var rvOutRawMeanMemo: Array<FloatArray?>? = null

        // (a1Idx, a2Idx) ごとの 2 語平均ベクトル（必要時のみ遅延確保）
        private var pairInUnitMean: HashMap<Long, FloatArray?>? = null
        private var pairOutUnitMean: HashMap<Long, FloatArray?>? = null
        private var pairOutRawMean: HashMap<Long, FloatArray?>? = null

        // 左文脈語など words 外の文字列用小規模メモ
        private val strId = HashMap<String, Int>(64)
        private var strInUnit: HashMap<String, FloatArray?>? = null
        private var strOutUnit: HashMap<String, FloatArray?>? = null
        private var strOutRaw: HashMap<String, FloatArray?>? = null

        val eosCharIdArr: IntArray by lazy(LazyThreadSafetyMode.NONE) { intArrayOf(tables.charId(EOS_CHAR)) }

        fun idOfWord(idx: Int): Int {
            if (idx < 0) return -1
            val cached = wId[idx]
            if (cached != UNINIT_ID) return cached
            val v = tables.id(words[idx].surface)
            wId[idx] = v
            return v
        }

        fun idOfStr(s: String): Int = strId.getOrPut(s) { tables.id(s) }

        fun isContentWord(idx: Int): Boolean {
            val st = wContent[idx].toInt()
            if (st != 0) return st == 2
            val res = content(words[idx].surface)
            wContent[idx] = if (res) 2 else 1
            return res
        }

        fun charIdsOfWord(idx: Int): IntArray {
            if (idx < 0) return EMPTY_INT_ARRAY
            val arrs = wCharIds ?: arrayOfNulls<IntArray>(size).also { wCharIds = it }
            val cached = arrs[idx]
            if (cached != null) return cached
            val arr = surfaceToCharIds(words[idx].surface)
            arrs[idx] = arr
            return arr
        }

        fun inUnitOfWord(idx: Int): FloatArray? {
            if (idx < 0) return null
            val stArr = wInUnitState ?: ByteArray(size).also { wInUnitState = it }
            val vArr = wInUnit ?: arrayOfNulls<FloatArray>(size).also { wInUnit = it }
            val st = stArr[idx].toInt()
            if (st != 0) return vArr[idx]
            val v = tables.vector(idOfWord(idx))
            vArr[idx] = v
            stArr[idx] = if (v != null) 2 else 1
            return v
        }

        fun outUnitOfWord(idx: Int): FloatArray? {
            if (idx < 0) return null
            val stArr = wOutUnitState ?: ByteArray(size).also { wOutUnitState = it }
            val vArr = wOutUnit ?: arrayOfNulls<FloatArray>(size).also { wOutUnit = it }
            val st = stArr[idx].toInt()
            if (st != 0) return vArr[idx]
            val v = tables.vectorOut(idOfWord(idx))
            vArr[idx] = v
            stArr[idx] = if (v != null) 2 else 1
            return v
        }

        fun outRawOfWord(idx: Int): FloatArray? {
            if (idx < 0) return null
            val stArr = wOutRawState ?: ByteArray(size).also { wOutRawState = it }
            val vArr = wOutRaw ?: arrayOfNulls<FloatArray>(size).also { wOutRaw = it }
            val st = stArr[idx].toInt()
            if (st != 0) return vArr[idx]
            val v = tables.vectorOutRaw(idOfWord(idx))
            vArr[idx] = v
            stArr[idx] = if (v != null) 2 else 1
            return v
        }

        fun inRawOfWord(idx: Int): FloatArray? {
            if (idx < 0) return null
            val stArr = wInRawState ?: ByteArray(size).also { wInRawState = it }
            val vArr = wInRaw ?: arrayOfNulls<FloatArray>(size).also { wInRaw = it }
            val st = stArr[idx].toInt()
            if (st != 0) return vArr[idx]
            val v = tables.vectorInRaw(idOfWord(idx))
            vArr[idx] = v
            stArr[idx] = if (v != null) 2 else 1
            return v
        }

        fun inUnitOfStr(s: String): FloatArray? =
            (strInUnit ?: HashMap<String, FloatArray?>(64).also { strInUnit = it }).getOrPut(s) { tables.vector(idOfStr(s)) }
        fun outUnitOfStr(s: String): FloatArray? =
            (strOutUnit ?: HashMap<String, FloatArray?>(64).also { strOutUnit = it }).getOrPut(s) { tables.vectorOut(idOfStr(s)) }
        fun outRawOfStr(s: String): FloatArray? =
            (strOutRaw ?: HashMap<String, FloatArray?>(64).also { strOutRaw = it }).getOrPut(s) { tables.vectorOutRaw(idOfStr(s)) }

        fun restFrom(n1Idx: Int): List<String> {
            if (n1Idx < 0) return emptyList()
            val arr = restMemo ?: arrayOfNulls<List<String>>(size).also { restMemo = it }
            val cached = arr[n1Idx]
            if (cached != null) return cached
            val out = ArrayList<String>()
            var k = n1Idx
            while (k >= 0) { out.add(words[k].surface); k = next[k] }
            arr[n1Idx] = out
            return out
        }

        fun rctxFrom(n1Idx: Int): ArrayList<String> {
            if (n1Idx < 0) return EMPTY_STR_ARRAYLIST
            val rArr = rctxMemo ?: arrayOfNulls<ArrayList<String>>(size).also { rctxMemo = it }
            val cached = rArr[n1Idx]
            if (cached != null) return cached
            val iArr = rctxIdxMemo ?: arrayOfNulls<IntArray>(size).also { rctxIdxMemo = it }
            val lst = ArrayList<String>()
            val idxTmp = IntArray(MAX_CONTEXT)
            var cnt = 0
            var k = n1Idx
            while (k >= 0) {
                if (isContentWord(k)) {
                    lst.add(words[k].surface)
                    idxTmp[cnt++] = k
                    if (cnt == MAX_CONTEXT) break
                }
                k = next[k]
            }
            rArr[n1Idx] = lst
            iArr[n1Idx] = idxTmp.copyOf(cnt)
            return lst
        }

        fun rctxWordIdxsFrom(n1Idx: Int): IntArray {
            if (n1Idx < 0) return EMPTY_INT_ARRAY
            val iArr = rctxIdxMemo
            if (iArr != null) {
                val cached = iArr[n1Idx]
                if (cached != null) return cached
            }
            rctxFrom(n1Idx)
            return rctxIdxMemo!![n1Idx]!!
        }

        fun rvInUnit(n1Idx: Int): List<FloatArray> {
            if (n1Idx < 0) return emptyList()
            val arr = rvInUnitMemo ?: arrayOfNulls<List<FloatArray>>(size).also { rvInUnitMemo = it }
            val cached = arr[n1Idx]
            if (cached != null) return cached
            val idxs = rctxWordIdxsFrom(n1Idx)
            val out = ArrayList<FloatArray>(idxs.size)
            for (idx in idxs) inUnitOfWord(idx)?.let { out.add(it) }
            arr[n1Idx] = out
            return out
        }

        fun rvInUnitMean(n1Idx: Int): FloatArray? {
            if (n1Idx < 0) return null
            val stArr = rvInUnitMeanState ?: ByteArray(size).also { rvInUnitMeanState = it }
            val mArr = rvInUnitMeanMemo ?: arrayOfNulls<FloatArray>(size).also { rvInUnitMeanMemo = it }
            if (stArr[n1Idx].toInt() != 0) return mArr[n1Idx]
            val m = meanUnit(rvInUnit(n1Idx))
            mArr[n1Idx] = m
            stArr[n1Idx] = if (m != null) 2 else 1
            return m
        }

        fun rvOutUnit(n1Idx: Int): List<FloatArray> {
            if (n1Idx < 0) return emptyList()
            val arr = rvOutUnitMemo ?: arrayOfNulls<List<FloatArray>>(size).also { rvOutUnitMemo = it }
            val cached = arr[n1Idx]
            if (cached != null) return cached
            val idxs = rctxWordIdxsFrom(n1Idx)
            val out = ArrayList<FloatArray>(idxs.size)
            for (idx in idxs) outUnitOfWord(idx)?.let { out.add(it) }
            arr[n1Idx] = out
            return out
        }

        fun rvOutUnitMean(n1Idx: Int): FloatArray? {
            if (n1Idx < 0) return null
            val stArr = rvOutUnitMeanState ?: ByteArray(size).also { rvOutUnitMeanState = it }
            val mArr = rvOutUnitMeanMemo ?: arrayOfNulls<FloatArray>(size).also { rvOutUnitMeanMemo = it }
            if (stArr[n1Idx].toInt() != 0) return mArr[n1Idx]
            val m = meanUnit(rvOutUnit(n1Idx))
            mArr[n1Idx] = m
            stArr[n1Idx] = if (m != null) 2 else 1
            return m
        }

        fun rvOutRaw(n1Idx: Int): List<FloatArray> {
            if (n1Idx < 0) return emptyList()
            val arr = rvOutRawMemo ?: arrayOfNulls<List<FloatArray>>(size).also { rvOutRawMemo = it }
            val cached = arr[n1Idx]
            if (cached != null) return cached
            val idxs = rctxWordIdxsFrom(n1Idx)
            val out = ArrayList<FloatArray>(idxs.size)
            for (idx in idxs) outRawOfWord(idx)?.let { out.add(it) }
            arr[n1Idx] = out
            return out
        }

        fun rvOutRawMean(n1Idx: Int): FloatArray? {
            if (n1Idx < 0) return null
            val stArr = rvOutRawMeanState ?: ByteArray(size).also { rvOutRawMeanState = it }
            val mArr = rvOutRawMeanMemo ?: arrayOfNulls<FloatArray>(size).also { rvOutRawMeanMemo = it }
            if (stArr[n1Idx].toInt() != 0) return mArr[n1Idx]
            val m = meanRaw(rvOutRaw(n1Idx), tables.dim)
            mArr[n1Idx] = m
            stArr[n1Idx] = if (m != null) 2 else 1
            return m
        }

        fun pairInUnitMean(a1Idx: Int, a2Idx: Int): FloatArray? {
            if (a1Idx < 0 && a2Idx < 0) return null
            val map = pairInUnitMean ?: HashMap<Long, FloatArray?>(64).also { pairInUnitMean = it }
            val key = (a1Idx.toLong() shl 32) or (a2Idx.toLong() and 0xFFFFFFFFL)
            return map.getOrPut(key) {
                val v1 = if (a1Idx >= 0) inUnitOfWord(a1Idx) else null
                val v2 = if (a2Idx >= 0) inUnitOfWord(a2Idx) else null
                when {
                    v1 != null && v2 != null -> meanUnit2(v1, v2)
                    v1 != null -> meanUnit1(v1)
                    v2 != null -> meanUnit1(v2)
                    else -> null
                }
            }
        }

        fun pairOutUnitMean(a1Idx: Int, a2Idx: Int): FloatArray? {
            if (a1Idx < 0 && a2Idx < 0) return null
            val map = pairOutUnitMean ?: HashMap<Long, FloatArray?>(64).also { pairOutUnitMean = it }
            val key = (a1Idx.toLong() shl 32) or (a2Idx.toLong() and 0xFFFFFFFFL)
            return map.getOrPut(key) {
                val v1 = if (a1Idx >= 0) outUnitOfWord(a1Idx) else null
                val v2 = if (a2Idx >= 0) outUnitOfWord(a2Idx) else null
                when {
                    v1 != null && v2 != null -> meanUnit2(v1, v2)
                    v1 != null -> meanUnit1(v1)
                    v2 != null -> meanUnit1(v2)
                    else -> null
                }
            }
        }

        fun pairOutRawMean(a1Idx: Int, a2Idx: Int): FloatArray? {
            if (a1Idx < 0 && a2Idx < 0) return null
            val map = pairOutRawMean ?: HashMap<Long, FloatArray?>(64).also { pairOutRawMean = it }
            val key = (a1Idx.toLong() shl 32) or (a2Idx.toLong() and 0xFFFFFFFFL)
            return map.getOrPut(key) {
                val v1 = if (a1Idx >= 0) outRawOfWord(a1Idx) else null
                val v2 = if (a2Idx >= 0) outRawOfWord(a2Idx) else null
                when {
                    v1 != null && v2 != null -> meanRaw2(v1, v2, tables.dim)
                    v1 != null -> v1
                    v2 != null -> v2
                    else -> null
                }
            }
        }

        fun cwnTailFrom(n1Idx: Int): CwnTailInfo {
            if (n1Idx < 0) return EMPTY_CWN_TAIL
            val arr = cwnTailMemo ?: arrayOfNulls<CwnTailInfo>(size).also { cwnTailMemo = it }
            val cached = arr[n1Idx]
            if (cached != null) return cached
            var r1Str = ""
            var r2Str = ""
            val seenR = if (needCwnLrDecay) HashSet<String>() else null
            val nrIds = if (needCwnLrDecay) IntArray(8) else EMPTY_INT_ARRAY
            var nrLen = 0
            var k = n1Idx
            while (k >= 0) {
                val rw = JasmineConversionTables.normWord(words[k].surface)
                if (isContentCword(rw)) {
                    if (r1Str.isEmpty()) r1Str = rw else if (r2Str.isEmpty()) r2Str = rw
                    if (seenR != null && nrLen < 8 && seenR.add(rw)) {
                        nrIds[nrLen++] = tables.cwnId(rw)
                    } else if (seenR == null && r2Str.isNotEmpty()) {
                        break
                    }
                }
                k = next[k]
            }
            val info = if (r1Str.isNotEmpty()) {
                CwnTailInfo(
                    r1Empty = false,
                    r1EosId = tables.cwnId(r1Str),
                    r2EosId = if (r2Str.isNotEmpty()) tables.cwnId(r2Str) else tables.EOS,
                    nearRIds = nrIds,
                    nearRLen = nrLen,
                )
            } else {
                CwnTailInfo(
                    r1Empty = true,
                    r1EosId = tables.EOS,
                    r2EosId = -1,
                    nearRIds = nrIds,
                    nearRLen = nrLen,
                )
            }
            arr[n1Idx] = info
            return info
        }
    }

    private val EMPTY_CWN_TAIL = CwnTailInfo(true, tables.EOS, -1, EMPTY_INT_ARRAY, 0)

    private val nFeatures: Int = model.featureNames.size

    // モデルが実際に参照する特徴量グループだけを実行するためのフラグ
    private val needLocal: Boolean
    private val needCooc: Boolean
    private val needLnear: Boolean
    private val needRight: Boolean
    private val needVecW2v: Boolean
    private val needVecW2vLeft: Boolean
    private val needVecW2vRight: Boolean
    private val needVecW2vPrev: Boolean
    private val needVecW2vNext: Boolean
    private val needNgram: Boolean
    private val needCngram: Boolean
    private val needRfar: Boolean
    private val needRalt: Boolean
    private val needRaltLp: Boolean
    private val needRaltClp: Boolean
    private val needRaltPmi: Boolean
    private val needRaltCos: Boolean
    private val needLag: Boolean
    private val needLrN: Boolean
    private val needLrPmi: Boolean
    private val needLrCos: Boolean
    private val needCbnd: Boolean
    private val needMitCandEnd: Boolean
    private val needMitPmi: Boolean
    private val needMitCooc: Boolean
    private val needMitLnear: Boolean
    private val needMitRight: Boolean
    private val needMitRfar: Boolean
    private val needMitNg: Boolean
    private val needMitRaltSppmi: Boolean
    private val needMitRaltClp: Boolean
    private val needMitRaltWlp: Boolean
    private val needMitNgSafeC: Boolean
    private val needMitNgSafeN1: Boolean
    private val needMitNgSafeN2: Boolean
    private val needMitCng: Boolean
    private val needMitLrp: Boolean
    private val needMitCb: Boolean
    private val needMitW2v: Boolean
    private val needMitW2vRalt: Boolean
    private val needMitW2vDistMean: Boolean
    private val needMitW2vDistDecay: Boolean
    private val needMitW2vDist: Boolean
    private val needMitW2vNear: Boolean
    private val needCwn: Boolean
    private val needCwnLrDecay: Boolean
    private val needCwnRaltLp: Boolean
    private val needCwnRaltSppmi: Boolean
    private val needCwnR2: Boolean
    private val needCtype: Boolean
    private val needW2vOut: Boolean
    private val needW2vIO: Boolean
    private val needW2vID: Boolean
    private val needW2v2Pool: Boolean
    private val needW2v2Dist: Boolean
    private val partBLgbmPlan: LightGbmModel.PartialPlan?

    // 候補単体生値キャッシュ → 最終特徴量行列組み立て用コンパイル済みプラン
    private val rawSlot: Map<String, Int>
    private val nRawSlots: Int
    private val directRawSrc: IntArray
    private val directFeatDst: IntArray
    private val diffRawSrc: IntArray
    private val diffFeatDst: IntArray
    private val partACols: IntArray
    private val partBCols: IntArray
    private val slotLaGap: Int
    private val slotSameSpan: Int
    private val slotNCands: Int
    private val slotLagLaNoWcost: Int
    private val slotLrDPmiMaxZero: Int
    private val rawSlotLrPmiMax: Int

    init {
        require(nFeatures > 0) { "model has no feature_names" }
        val unknown = model.featureNames.filter { it !in SUPPORTED_FEATURES }
        require(unknown.isEmpty()) { "unsupported model features (${unknown.size}): ${unknown.take(10)}" }
        val map = HashMap<String, Int>(nFeatures * 2)
        model.featureNames.forEachIndexed { idx, name -> map[name] = idx }

        fun anyOf(vararg names: String): Boolean = names.any { it in map }
        fun anyPrefix(prefix: String): Boolean = map.keys.any { it.startsWith(prefix) }
        fun anyIn(set: Set<String>): Boolean = map.keys.any { it in set }

        needLocal = anyPrefix("local.")
        needCooc = anyIn(COOC_BASE_COLS)
        needLnear = anyIn(LNEAR_BASE_COLS)
        needRight = anyIn(RIGHT_BASE_COLS)
        needVecW2vLeft = anyOf("vec_w2v.cos_mean", "vec_w2v.d_cos_mean", "vec_w2v.cos_max", "vec_w2v.d_cos_max")
        needVecW2vRight = anyOf("vec_w2v.rcos_mean", "vec_w2v.d_rcos_mean", "vec_w2v.rcos_max", "vec_w2v.d_rcos_max")
        needVecW2vPrev = anyOf("vec_w2v.cos_prev", "vec_w2v.d_cos_prev")
        needVecW2vNext = anyOf("vec_w2v.cos_next", "vec_w2v.d_cos_next")
        needVecW2v = needVecW2vLeft || needVecW2vRight || needVecW2vPrev || needVecW2vNext
        needNgram = anyIn(NGRAM_BASE_COLS)
        needCngram = anyIn(CNGRAM_BASE_COLS)
        needRfar = anyIn(RFAR_BASE_COLS)
        needRaltLp = anyOf("ralt.lp_max", "ralt.d_lp_max", "ralt.lp_gain")
        needRaltClp = anyOf("ralt.clp_max", "ralt.d_clp_max", "ralt.clp_gain")
        needRaltPmi = anyOf("ralt.pmi_max", "ralt.d_pmi_max", "ralt.pmi_gain")
        needRaltCos = anyOf("ralt.cos_max", "ralt.d_cos_max", "ralt.cos_gain")
        needRalt = needRaltLp || needRaltClp || needRaltPmi || needRaltCos
        needLag = "lag.la_no_wcost" in map
        needLrN = "lr.n_words" in map
        needLrPmi = anyIn(LR_PMI_COLS)
        needLrCos = anyIn(LR_COS_BASE_COLS)
        needCbnd = anyIn(CBND_BASE_COLS)
        needMitCandEnd = anyOf("mozc.cand_end", "mozc.d_cand_end")
        needMitCooc = anyOf("cooc.sppmi_max", "cooc.d_sppmi_max", "cooc.sppmi_mean", "cooc.d_sppmi_mean", "cooc.sppmi_decay_sum", "cooc.d_sppmi_decay_sum")
        needMitLnear = anyOf("lnear.sppmi_max", "lnear.d_sppmi_max")
        needMitRight = anyOf("right.sppmi_max", "right.d_sppmi_max")
        needMitRfar = anyOf("rfar.sppmi_max", "rfar.d_sppmi_max", "rfar.sppmi_mean", "rfar.d_sppmi_mean", "rfar.sppmi_decay_sum", "rfar.d_sppmi_decay_sum")
        needMitPmi = needMitCooc || needMitLnear || needMitRight || needMitRfar
        needMitRaltSppmi = anyOf("ralt.sppmi_max", "ralt.d_sppmi_max", "ralt.sppmi_gain")
        needMitRaltClp = anyOf("ralt.clp_max_full", "ralt.d_clp_max_full", "ralt.clp_gain_z")
        needMitRaltWlp = anyOf("ralt.wlp_max", "ralt.d_wlp_max", "ralt.lp_max_eos", "ralt.d_lp_max_eos", "ralt.lp_gain_z")
        needMitNgSafeC = anyOf("ngram.lp_c_safe", "ngram.lp_c_safe_minus_d0")
        needMitNgSafeN2 = anyOf("ngram.lp_mean_safe", "ngram.d_lp_mean_safe", "ngram.lp_chain_eos", "ngram.d_lp_chain_eos")
        needMitNgSafeN1 = needMitNgSafeN2 || anyOf("ngram.lp_n1_eos", "ngram.d_lp_n1_eos", "ngram.log_tri_n1_eos", "ngram.d_log_tri_n1_eos")
        needMitNg = needMitRaltSppmi || needMitRaltClp || needMitRaltWlp || needMitNgSafeC || needMitNgSafeN1
        needMitCng = anyIn(MIT_CNG_COLS)
        needMitLrp = anyIn(MIT_LRP_COLS)
        needMitCb = anyIn(MIT_CB_COLS)
        needMitW2vRalt = "ralt.cos_gain_z" in map
        needMitW2vDistMean = anyOf("lr.cos_mean", "lr.d_cos_mean")
        needMitW2vDistDecay = anyOf("lr.cos_decay_mean", "lr.d_cos_decay_mean")
        needMitW2vDist = needMitW2vDistMean || needMitW2vDistDecay
        needMitW2vNear = anyOf("lr.cos_near", "lr.d_cos_near")
        needMitW2v = needMitW2vRalt || needMitW2vDist || needMitW2vNear
        needCwn = anyPrefix("cwn.")
        needCwnLrDecay = anyOf("cwn.lr_dir_sppmi_decay", "cwn.d_lr_dir_sppmi_decay")
        needCwnRaltLp = anyOf("cwn.ralt_lp_max", "cwn.d_ralt_lp_max", "cwn.ralt_lp_gain")
        needCwnRaltSppmi = anyOf("cwn.ralt_sppmi_max", "cwn.d_ralt_sppmi_max", "cwn.ralt_sppmi_gain")
        needCwnR2 = anyOf("cwn.chain_lp_mean", "cwn.d_chain_lp_mean", "cwn.ctx_pll", "cwn.d_ctx_pll")
        needCtype = anyPrefix("ctype.")
        needW2vOut = anyIn(W2V_OUT_COLS)
        needW2vIO = anyIn(W2V_IO_COLS)
        needW2vID = anyIn(W2V_ID_COLS)
        needW2v2Pool = anyOf(
            "lr.coso_max", "lr.d_coso_max", "lr.coso_top2_sum", "lr.d_coso_top2_sum", "lr.coso_pos_sum", "lr.d_coso_pos_sum",
            "lr.cosio_max", "lr.d_cosio_max", "lr.cosio_top2_sum", "lr.d_cosio_top2_sum", "lr.cosio_pos_sum", "lr.d_cosio_pos_sum",
            "lr.dotio_max", "lr.d_dotio_max", "lr.dotio_top2_sum", "lr.d_dotio_top2_sum", "lr.dotio_pos_sum", "lr.d_dotio_pos_sum",
        )
        needW2v2Dist = anyOf(
            "lr.coso_mean", "lr.d_coso_mean", "lr.coso_decay_mean", "lr.d_coso_decay_mean",
            "lr.cosio_mean", "lr.d_cosio_mean", "lr.cosio_decay_mean", "lr.d_cosio_decay_mean",
            "lr.dotio_mean", "lr.d_dotio_mean", "lr.dotio_decay_mean", "lr.d_dotio_decay_mean",
        )

        if (needCwn) require(tables.hasCwn) { "model requires cwn features but packed tables lack cwn (cw1..cw3 / cwn1)" }
        if (needVecW2v || needRaltCos || needLrCos || needMitW2v || needW2vIO || needW2vID) {
            require(tables.hasVecIn) { "model requires vec_in features but packed tables lack vec_in" }
        }
        if (needW2vOut || needW2vIO || needW2vID) {
            require(tables.hasVecOut) { "model requires vec_out features but packed tables lack vec_out" }
        }
        val partBMask = BooleanArray(nFeatures) { idx -> isPartBFeature(model.featureNames[idx]) }
        partBLgbmPlan = model.compilePartialPlan(partBMask)

        val pAList = ArrayList<Int>(nFeatures)
        val pBList = ArrayList<Int>(32)
        for (idx in 0 until nFeatures) {
            if (partBMask[idx]) pBList.add(idx) else pAList.add(idx)
        }
        partACols = pAList.toIntArray()
        partBCols = pBList.toIntArray()

        slotLaGap = map["mozc.la_gap"] ?: -1
        slotSameSpan = map["mozc.same_span"] ?: -1
        slotNCands = map["mozc.n_cands"] ?: -1
        slotLagLaNoWcost = map["lag.la_no_wcost"] ?: -1
        slotLrDPmiMaxZero = map["lr.d_pmi_max_zero"] ?: -1

        val rMap = HashMap<String, Int>(nFeatures * 2)
        fun ensureRaw(rawName: String): Int = rMap.getOrPut(rawName) { rMap.size }
        val dSrc = ArrayList<Int>(nFeatures)
        val dDst = ArrayList<Int>(nFeatures)
        val fSrc = ArrayList<Int>(nFeatures)
        val fDst = ArrayList<Int>(nFeatures)

        for ((featName, fIdx) in map) {
            when (featName) {
                "mozc.la_gap", "mozc.same_span", "mozc.n_cands", "lag.la_no_wcost" -> Unit
                "lr.d_pmi_max_zero" -> { ensureRaw("lr.pmi_max") }
                "ngram.lp_c_minus_d0" -> { fSrc.add(ensureRaw("ngram.lp_c")); fDst.add(fIdx) }
                "ngram.lp_c_safe_minus_d0" -> { fSrc.add(ensureRaw("ngram.lp_c_safe")); fDst.add(fIdx) }
                "ctype.d_kanji" -> { fSrc.add(ensureRaw("ctype._kanji")); fDst.add(fIdx) }
                "ctype.d_kata" -> { fSrc.add(ensureRaw("ctype._kata")); fDst.add(fIdx) }
                "ctype.d_hira" -> { fSrc.add(ensureRaw("ctype._hira")); fDst.add(fIdx) }
                else -> {
                    val dPos = featName.indexOf(".d_")
                    if (dPos >= 0) {
                        val rawName = featName.substring(0, dPos) + "." + featName.substring(dPos + 3)
                        fSrc.add(ensureRaw(rawName))
                        fDst.add(fIdx)
                    } else {
                        dSrc.add(ensureRaw(featName))
                        dDst.add(fIdx)
                    }
                }
            }
        }
        rawSlot = rMap
        nRawSlots = rMap.size
        directRawSrc = dSrc.toIntArray()
        directFeatDst = dDst.toIntArray()
        diffRawSrc = fSrc.toIntArray()
        diffFeatDst = fDst.toIntArray()
        rawSlotLrPmiMax = rMap["lr.pmi_max"] ?: -1
    }

    /** 左文脈の区切りの結果 (確定のたびに変わる。キー入力の間は同じ文字列が続くので 1 つだけ覚える)。 */
    private var lastLeft: String? = null
    private var lastLeftWords: List<String> = emptyList()
    private var lastLeftCWords: List<String> = emptyList()

    /** 打鍵をまたぐ候補単位キャッシュ (Left/Near/Far 生値再利用 + 候補単位 L1/L2 木再開)。テストでの ON/OFF 比較用に切替可。 */
    internal var decisionCacheEnabled: Boolean = true
    private var decisionCacheLeft: String? = null
    private val posCandCache = LinkedHashMap<Int, PosCache>(64, 0.75f, true)
    private var totalCandEntries: Int = 0

    // 語 ID ペアの 256 次元 W2V 内積ダイレクトマップキャッシュ（ゼロアロケーション・0-ULP 完全一致、Far 文脈 62% Miss 時の部分一致再利用に必須）
    private val dotCacheKeys = LongArray(DOT_CACHE_SIZE)
    private val dotCacheVals = FloatArray(DOT_CACHE_SIZE)

    fun clearDecisionCache() {
        posCandCache.clear()
        totalCandEntries = 0
        decisionCacheLeft = null
        dotCacheKeys.fill(0L)
    }

    private fun equalIntPrefix(a: IntArray, b: IntArray, len: Int): Boolean {
        for (i in 0 until len) if (a[i] != b[i]) return false
        return true
    }

    private fun sameDoubleVal(a: Double, b: Double): Boolean =
        a == b || (a.isNaN() && b.isNaN())

    // 後ろ向き Viterbi DP の rid/lid 二重グルーピング用再利用バッファ（ゼロアロケーション・単一ワーカースレッド前提）
    private var dpStamp: Int = 0
    private val dpLidStamp = IntArray(DP_POS_ID_LIMIT)
    private val dpLidSlot = IntArray(DP_POS_ID_LIMIT)
    private val dpRidStamp = IntArray(DP_POS_ID_LIMIT)
    private val dpRidBest = IntArray(DP_POS_ID_LIMIT)
    private val dpRidArg = IntArray(DP_POS_ID_LIMIT)
    private var dpRepLid = IntArray(64)
    private var dpRepTail = IntArray(64)
    private var dpRepIdx = IntArray(64)

    private fun nextDpStamp(): Int {
        val s = dpStamp + 1
        if (s == Int.MAX_VALUE) {
            dpLidStamp.fill(0)
            dpRidStamp.fill(0)
            dpStamp = 1
            return 1
        }
        dpStamp = s
        return s
    }

    /** 計測時のみセットする粗粒度フェーズプロファイラ (通常 null)。 */
    internal var phaseProfiler: JasmineConversionPhaseProfiler? = null

    /**
     * reading の格子 words を左文脈 left のもとで変換した表記。words は jasmine の刈り込み前の格子の語 (KanaKanjiEngine.getDraftLatticeWords)。
     * 文末まで届く経路がなければ null。trace は判断の点ごとの (経路の頭の長さ, 特徴量) を受け取る (Go との突き合わせ用)。
     */
    fun convert(
        left: String, reading: String, words: List<Word>, connection: (Int, Int) -> Int,
        trace: ((Int, Array<DoubleArray>) -> Unit)? = null,
    ): String? = convertNBest(left, reading, words, connection, nBest = 1, trace = trace).firstOrNull()?.surface

    /**
     * プリミティブ CSR ＋ rid/lid 二重グルーピングで後ろ向き Viterbi DP と位置別有効語表を構築する。
     * 同点 tie-break は元の添字昇順を厳密維持し、100% 等価。
     */
    private fun computeBackwardViterbi(n: Int, words: List<Word>, connection: (Int, Int) -> Int): DpResult {
        val size = words.size
        val startOff = IntArray(n + 2)
        val endOff = IntArray(n + 2)
        var validWordCount = 0
        for (i in 0 until size) {
            val w = words[i]
            val endPos = w.start + w.len
            if (endPos <= n) {
                startOff[w.start + 1]++
                endOff[endPos + 1]++
                validWordCount++
            }
        }
        for (p in 1..n + 1) {
            startOff[p] += startOff[p - 1]
            endOff[p] += endOff[p - 1]
        }
        val startIds = IntArray(validWordCount)
        val endIds = IntArray(validWordCount)
        val startCursor = startOff.copyOf()
        val endCursor = endOff.copyOf()
        for (i in 0 until size) {
            val w = words[i]
            val endPos = w.start + w.len
            if (endPos <= n) {
                startIds[startCursor[w.start]++] = i
                endIds[endCursor[endPos]++] = i
            }
        }

        val g = IntArray(size) { Int.MAX_VALUE }
        val next = IntArray(size) { -1 }
        val lidStampArr = dpLidStamp
        val lidSlotArr = dpLidSlot
        val ridStampArr = dpRidStamp
        val ridBestArr = dpRidBest
        val ridArgArr = dpRidArg

        // e == n (EOS 遷移)
        if (n >= 1) {
            val eLo = endOff[n]
            val eHi = endOff[n + 1]
            if (eLo < eHi) {
                val stamp = nextDpStamp()
                var overflowRid: HashMap<Int, Int>? = null
                for (ei in eLo until eHi) {
                    val i = endIds[ei]
                    val rid = words[i].rid
                    if (rid in 0 until DP_POS_ID_LIMIT) {
                        if (ridStampArr[rid] != stamp) {
                            ridStampArr[rid] = stamp
                            ridBestArr[rid] = connection(rid, 0)
                        }
                        g[i] = ridBestArr[rid]
                    } else {
                        val map = overflowRid ?: HashMap<Int, Int>().also { overflowRid = it }
                        g[i] = map.getOrPut(rid) { connection(rid, 0) }
                    }
                }
            }
        }

        for (e in (n - 1) downTo 1) {
            val eLo = endOff[e]
            val eHi = endOff[e + 1]
            if (eLo >= eHi) continue
            val sLo = startOff[e]
            val sHi = startOff[e + 1]
            if (sLo >= sHi) continue

            val stamp = nextDpStamp()
            var nReps = 0
            var overflowLid: HashMap<Int, Int>? = null
            for (si in sLo until sHi) {
                val j = startIds[si]
                val gj = g[j]
                if (gj == Int.MAX_VALUE) continue
                val wj = words[j]
                val lid = wj.lid
                val tail = wj.cost + gj
                val slot: Int
                if (lid in 0 until DP_POS_ID_LIMIT) {
                    if (lidStampArr[lid] == stamp) {
                        slot = lidSlotArr[lid]
                        if (tail < dpRepTail[slot]) {
                            dpRepTail[slot] = tail
                            dpRepIdx[slot] = j
                        }
                        continue
                    }
                    slot = nReps++
                    if (slot >= dpRepLid.size) {
                        val newCap = dpRepLid.size * 2
                        dpRepLid = dpRepLid.copyOf(newCap)
                        dpRepTail = dpRepTail.copyOf(newCap)
                        dpRepIdx = dpRepIdx.copyOf(newCap)
                    }
                    lidStampArr[lid] = stamp
                    lidSlotArr[lid] = slot
                } else {
                    val map = overflowLid ?: HashMap<Int, Int>().also { overflowLid = it }
                    val existing = map[lid]
                    if (existing != null) {
                        if (tail < dpRepTail[existing]) {
                            dpRepTail[existing] = tail
                            dpRepIdx[existing] = j
                        }
                        continue
                    }
                    slot = nReps++
                    if (slot >= dpRepLid.size) {
                        val newCap = dpRepLid.size * 2
                        dpRepLid = dpRepLid.copyOf(newCap)
                        dpRepTail = dpRepTail.copyOf(newCap)
                        dpRepIdx = dpRepIdx.copyOf(newCap)
                    }
                    map[lid] = slot
                }
                dpRepLid[slot] = lid
                dpRepTail[slot] = tail
                dpRepIdx[slot] = j
            }
            if (nReps == 0) continue

            val repLid = dpRepLid
            val repTail = dpRepTail
            val repIdx = dpRepIdx
            var overflowRid: HashMap<Int, Long>? = null
            for (ei in eLo until eHi) {
                val i = endIds[ei]
                val rid = words[i].rid
                if (rid in 0 until DP_POS_ID_LIMIT) {
                    if (ridStampArr[rid] != stamp) {
                        var best = Int.MAX_VALUE
                        var arg = -1
                        for (u in 0 until nReps) {
                            val c = connection(rid, repLid[u]) + repTail[u]
                            val idx = repIdx[u]
                            if (c < best || (c == best && idx < arg)) {
                                best = c
                                arg = idx
                            }
                        }
                        ridStampArr[rid] = stamp
                        ridBestArr[rid] = best
                        ridArgArr[rid] = arg
                    }
                    g[i] = ridBestArr[rid]
                    next[i] = ridArgArr[rid]
                } else {
                    val map = overflowRid ?: HashMap<Int, Long>().also { overflowRid = it }
                    val packed = map.getOrPut(rid) {
                        var best = Int.MAX_VALUE
                        var arg = -1
                        for (u in 0 until nReps) {
                            val c = connection(rid, repLid[u]) + repTail[u]
                            val idx = repIdx[u]
                            if (c < best || (c == best && idx < arg)) {
                                best = c
                                arg = idx
                            }
                        }
                        (best.toLong() shl 32) or (arg.toLong() and 0xFFFFFFFFL)
                    }
                    g[i] = (packed ushr 32).toInt()
                    next[i] = packed.toInt()
                }
            }
        }

        val validByStart = Array(n + 1) { p ->
            val lo = startOff[p]
            val hi = startOff[p + 1]
            var cnt = 0
            for (si in lo until hi) if (g[startIds[si]] != Int.MAX_VALUE) cnt++
            val arr = IntArray(cnt)
            var wIdx = 0
            for (si in lo until hi) {
                val id = startIds[si]
                if (g[id] != Int.MAX_VALUE) arr[wIdx++] = id
            }
            arr
        }
        return DpResult(g, next, validByStart)
    }

    private fun assembleFeatures(
        entries: Array<CandEntry>,
        cands: List<Cand>,
        d0: Int,
        lrctxEmpty: Boolean,
    ): Array<DoubleArray> {
        val k = cands.size
        val x = Array(k) { DoubleArray(nFeatures) }
        val rawD0 = entries[d0].raw
        val dSrc = directRawSrc
        val dDst = directFeatDst
        val fSrc = diffRawSrc
        val fDst = diffFeatDst
        val laD0 = cands[d0].la
        val laD0D = laD0.toDouble()
        val lenD0 = cands[d0].len
        val costD0 = cands[d0].cost
        val kD = k.toDouble()
        val sLaGap = slotLaGap
        val sSameSpan = slotSameSpan
        val sNCands = slotNCands
        val sLag = slotLagLaNoWcost
        val sLrZero = slotLrDPmiMaxZero
        val rLrPmiMax = rawSlotLrPmiMax
        val d0PmiMaxNz = if (sLrZero >= 0 && !lrctxEmpty && rLrPmiMax >= 0) nz(rawD0[rLrPmiMax]) else 0.0

        for (i in 0 until k) {
            val row = x[i]
            val raw = entries[i].raw
            for (u in dSrc.indices) row[dDst[u]] = raw[dSrc[u]]
            for (u in fSrc.indices) {
                val s = fSrc[u]
                row[fDst[u]] = raw[s] - rawD0[s]
            }
            val c = cands[i]
            if (sLaGap >= 0) row[sLaGap] = c.la.toDouble() - laD0D
            if (sSameSpan >= 0) row[sSameSpan] = if (c.len == lenD0) 1.0 else 0.0
            if (sNCands >= 0) row[sNCands] = kD
            if (sLag >= 0) row[sLag] = (c.la - laD0).toDouble() - (c.cost - costD0).toDouble()
            if (sLrZero >= 0) {
                row[sLrZero] = if (lrctxEmpty) Double.NaN else nz(raw[rLrPmiMax]) - d0PmiMaxNz
            }
            // 学習の特徴量は float32 で LightGBM に渡している
            for (col in row.indices) row[col] = row[col].toFloat().toDouble()
        }
        return x
    }

    private fun evalLgbmPerCandidate(
        entries: Array<CandEntry>,
        x: Array<DoubleArray>,
        scoreBuf: DoubleArray,
        useCache: Boolean,
    ) {
        val k = entries.size
        val pr = tables.profiler
        val pp = phaseProfiler
        val plan = partBLgbmPlan
        if (!useCache) {
            if (pr == null && pp == null) {
                model.rawScores(x, scoreBuf)
            } else {
                val t0 = System.nanoTime()
                model.rawScores(x, scoreBuf)
                val dt = System.nanoTime() - t0
                if (pr != null) { pr.lgbmNs += dt; pr.lgbmCalls += k.toLong() }
                if (pp != null) { pp.lgbmNs += dt; pp.actualCandTotal += k.toLong(); pp.actualCandLgbmFull += k.toLong() }
            }
            return
        }

        val resumeIdxs = IntArray(k)
        val fullIdxs = IntArray(k)
        val resumesArr = arrayOfNulls<ByteArray>(k)
        var nResume = 0
        var nFull = 0
        var nL1 = 0
        val pACols = partACols
        val pBCols = partBCols

        for (i in 0 until k) {
            val e = entries[i]
            if (e.hasLastEval) {
                val row = x[i]
                val prevRow = e.lastX
                var partASame = true
                for (u in pACols.indices) {
                    val col = pACols[u]
                    if (!sameDoubleVal(row[col], prevRow[col])) {
                        partASame = false
                        break
                    }
                }
                if (partASame) {
                    var partBSame = true
                    for (u in pBCols.indices) {
                        val col = pBCols[u]
                        if (!sameDoubleVal(row[col], prevRow[col])) {
                            partBSame = false
                            break
                        }
                    }
                    if (partBSame) {
                        scoreBuf[i] = e.lastScore
                        nL1++
                        continue
                    }
                    val res = e.lgbmResume
                    if (res != null) {
                        resumesArr[i] = res
                        resumeIdxs[nResume++] = i
                        continue
                    }
                }
            }
            if (plan != null) {
                val res = e.lgbmResume ?: ByteArray(model.treeCount).also { e.lgbmResume = it }
                resumesArr[i] = res
            }
            fullIdxs[nFull++] = i
        }

        if (pp != null) {
            pp.actualCandTotal += k.toLong()
            pp.actualCandL1Hit += nL1.toLong()
            pp.actualCandL2Hit += nResume.toLong()
            pp.actualCandLgbmFull += nFull.toLong()
        }

        if (nResume > 0 || nFull > 0) {
            val t0 = if (pr != null || pp != null) System.nanoTime() else 0L
            if (nResume > 0) {
                model.rawScoresFromResumeBatch(x, resumeIdxs, nResume, resumesArr, scoreBuf)
            }
            if (nFull > 0) {
                if (plan != null) {
                    model.rawScoresAndRecordBatch(x, fullIdxs, nFull, plan, resumesArr, scoreBuf)
                } else {
                    model.rawScoresBatch(x, fullIdxs, nFull, scoreBuf)
                }
            }
            if (pr != null || pp != null) {
                val dt = System.nanoTime() - t0
                if (pr != null) {
                    pr.lgbmNs += dt
                    pr.lgbmCalls += (nResume + nFull).toLong()
                }
                if (pp != null) pp.lgbmNs += dt
            }
            for (m in 0 until nResume) {
                val idx = resumeIdxs[m]
                val e = entries[idx]
                e.lastScore = scoreBuf[idx]
                System.arraycopy(x[idx], 0, e.lastX, 0, nFeatures)
                e.hasLastEval = true
            }
            for (m in 0 until nFull) {
                val idx = fullIdxs[m]
                val e = entries[idx]
                e.lastScore = scoreBuf[idx]
                System.arraycopy(x[idx], 0, e.lastX, 0, nFeatures)
                e.hasLastEval = true
            }
        }
    }

    /**
     * reading の格子 words を左文脈 left のもとで変換し、上位 [nBest] 件の全文変換経路を返す。
     * 1 位は現行 Greedy 推論と完全一致し、2〜[nBest] 位は各決定点で算出済みの LightGBM スコア差と
     * 後ろ向き Viterbi (`follow`)・1 位確定語列への suffix stitching を再利用した 1-edit 展開
     * （追加推論ゼロ）で重複排除して生成する。
     */
    fun convertNBest(
        left: String, reading: String, words: List<Word>, connection: (Int, Int) -> Int,
        nBest: Int = 4,
        trace: ((Int, Array<DoubleArray>) -> Unit)? = null,
    ): List<ConversionPath> {
        if (nBest <= 0) return emptyList()
        val pp = phaseProfiler
        if (pp != null) pp.calls++
        val tDp0 = if (pp != null) System.nanoTime() else 0L
        val n = reading.length
        val dp = computeBackwardViterbi(n, words, connection)
        val g = dp.g
        val next = dp.next
        val validByStart = dp.validByStart
        val altsCache = HashMap<Long, AltsEntry>()
        val memo = CallMemo(words, next)
        if (pp != null) pp.dpNs += System.nanoTime() - tDp0

        fun la(r: Int, i: Int): Int = connection(r, words[i].lid) + words[i].cost + g[i]

        /** 安定挿入ソート (元の sortedBy と完全に同順: 同点 la の tie-break 順を維持)。 */
        fun sortByLaStable(src: IntArray, r: Int): Pair<IntArray, IntArray> {
            val m = src.size
            val ids = src.copyOf()
            val las = IntArray(m) { la(r, ids[it]) }
            for (a in 1 until m) {
                val id = ids[a]
                val lv = las[a]
                var b = a - 1
                while (b >= 0 && las[b] > lv) {
                    ids[b + 1] = ids[b]
                    las[b + 1] = las[b]
                    b--
                }
                ids[b + 1] = id
                las[b + 1] = lv
            }
            return ids to las
        }

        fun getAlts(endPos: Int, rid: Int): AltsEntry {
            if (endPos >= n) return EMPTY_ALTS_ENTRY
            val key = (endPos.toLong() shl 32) or (rid.toLong() and 0xFFFFFFFFL)
            return altsCache.getOrPut(key) {
                val valid = validByStart[endPos]
                if (valid.isEmpty()) return@getOrPut EMPTY_ALTS_ENTRY
                val (sorted, _) = sortByLaStable(valid, rid)
                val alts = ArrayList<Pair<String, String>>(RIGHT_ALTERNATIVES)
                val fIdxs = IntArray(RIGHT_ALTERNATIVES)
                val sIdxs = IntArray(RIGHT_ALTERNATIVES)
                for (a in sorted) {
                    val na = next[a]
                    val p = words[a].surface to (if (na >= 0) words[na].surface else "")
                    if (p !in alts) {
                        val slot = alts.size
                        alts.add(p)
                        fIdxs[slot] = a
                        sIdxs[slot] = na
                        if (alts.size == RIGHT_ALTERNATIVES) break
                    }
                }
                AltsEntry(alts, fIdxs.copyOf(alts.size), sIdxs.copyOf(alts.size))
            }
        }

        fun candidates(prev: Int, pos: Int): List<Cand> {
            val valid = validByStart[pos]
            if (valid.isEmpty()) return emptyList()
            val r = if (prev < 0) 0 else words[prev].rid
            val (sorted, las) = sortByLaStable(valid, r)
            val lim = minOf(sorted.size, MAX_CANDIDATES)
            val out = ArrayList<Cand>(lim)
            for (idx in 0 until lim) {
                val i = sorted[idx]
                val w = words[i]
                val n1 = next[i]
                val n2 = if (n1 >= 0) next[n1] else -1
                val rest = memo.restFrom(n1)
                val altsEntry = getAlts(w.start + w.len, w.rid)
                out.add(
                    Cand(
                        i, las[idx], w.surface, w.start, w.len, w.cost,
                        if (n1 >= 0) words[n1].surface else "", if (n2 >= 0) words[n2].surface else "",
                        n1, n2,
                        rest, altsEntry.pairs, altsEntry.firstIdxs, altsEntry.secondIdxs,
                    )
                )
            }
            return out
        }

        fun follow(i: Int): MutableList<Int> {
            val out = ArrayList<Int>()
            var k = i
            while (k >= 0) { out.add(k); k = next[k] }
            return out
        }

        val tFirst0 = if (pp != null) System.nanoTime() else 0L
        val first = candidates(-1, 0)
        if (pp != null) pp.candsNs += System.nanoTime() - tFirst0
        if (first.isEmpty()) return emptyList()
        var path: MutableList<Int> = follow(first[0].word)

        val (leftWords, leftCWords) = segmentLeftCached(left)
        val ctx = leftWords.filter { content(it) }.takeLast(MAX_CONTEXT)
        val scoreBuf = DoubleArray(MAX_CANDIDATES)
        val oneEditAlts = if (nBest > 1) ArrayList<AltCandidate>() else null
        val useCache = decisionCacheEnabled
        if (useCache && left != decisionCacheLeft) {
            posCandCache.clear()
            totalCandEntries = 0
            decisionCacheLeft = left
        }
        val needRctxsGlobal = needVecW2vRight || needRfar || needMitRfar || needW2vOut || needW2vIO || needW2vID
        val needLrPoolGlobal = needLrN || needLrPmi || (tables.hasVecIn && needLrCos) || (tables.hasVecOut && needW2v2Pool)
        val needLrDistGlobal = needMitLrp || (tables.hasVecIn && needMitW2vDist) || (tables.hasVecOut && needW2v2Dist)
        val needCbndGlobal = needCbnd || needMitCb
        val needCwnGlobal = tables.hasCwn && needCwn
        var j = 0
        try {
            while (j < path.size) {
                val prev = if (j > 0) path[j - 1] else -1
                val pos = if (prev >= 0) words[prev].start + words[prev].len else 0
                val cands = if (j == 0) {
                    first
                } else {
                    val tc0 = if (pp != null) System.nanoTime() else 0L
                    val c = candidates(prev, pos)
                    if (pp != null) pp.candsNs += System.nanoTime() - tc0
                    c
                }
                if (cands.size >= 2) {
                    val kCands = cands.size
                    val headSurfaces = path.subList(0, j).map { words[it].surface }
                    val prefixCtx = headSurfaces.filter { content(it) }
                    val ctxAll = (ctx + prefixCtx.filter { it !in ctx }).takeLast(MAX_CONTEXT)
                    val d0 = argminLa(cands)

                    val regionStart = j == 0
                    val entries = resolveCandEntries(useCache, pos, headSurfaces, regionStart, cands)
                    val d0Len = cands[d0].len
                    val d0N1 = cands[d0].n1

                    val curCwnTails = if (needCwnGlobal) Array(kCands) { memo.cwnTailFrom(cands[it].n1Idx) } else null
                    var cwnAnyNear = false
                    if (needCwnGlobal && needCwnLrDecay && curCwnTails != null) {
                        cwnAnyNear = leftCWords.isNotEmpty()
                        if (!cwnAnyNear) {
                            for (w in headSurfaces) {
                                if (isContentCword(JasmineConversionTables.normWord(w))) {
                                    cwnAnyNear = true
                                    break
                                }
                            }
                        }
                        if (!cwnAnyNear) {
                            for (i in 0 until kCands) {
                                if (curCwnTails[i].nearRLen > 0) {
                                    cwnAnyNear = true
                                    break
                                }
                            }
                        }
                    }
                    val curRctxs = if (needRctxsGlobal) Array(kCands) { memo.rctxFrom(cands[it].n1Idx) } else null
                    val curLrctx = if (needLrPoolGlobal) buildLrCtx(ctx, prefixCtx, cands[d0]) else emptyList()
                    var curLrWords: List<String> = emptyList()
                    var curLrW: DoubleArray = EMPTY_DOUBLE_ARRAY
                    if (needLrDistGlobal) {
                        val (ws, weights) = buildLrDistPool(ctx, prefixCtx, cands[d0])
                        curLrWords = ws
                        curLrW = weights
                    }

                    val leftMissBuf = IntArray(kCands); var nLeftMiss = 0
                    val partAMissBuf = IntArray(kCands); var nPartAMiss = 0
                    val cbndMissBuf = IntArray(kCands); var nCbndMiss = 0
                    val cbndNextCps = if (needCbndGlobal) IntArray(kCands) else EMPTY_INT_ARRAY
                    val cwnFullMissBuf = IntArray(kCands); var nCwnFullMiss = 0
                    val cwnDecayMissBuf = IntArray(kCands); var nCwnDecayMiss = 0
                    val rctxMissBuf = IntArray(kCands); var nRctxMiss = 0
                    val lrPoolMissBuf = IntArray(kCands); var nLrPoolMiss = 0
                    val lrDistMissBuf = IntArray(kCands); var nLrDistMiss = 0

                    for (i in 0 until kCands) {
                        val c = cands[i]
                        val e = entries[i]
                        if (!e.hasLeft) {
                            leftMissBuf[nLeftMiss++] = i
                        } else if (pp != null) {
                            pp.actualCandLeftHit++
                        }
                        val partAHit = e.hasPartA && e.n1 == c.n1 && e.n2 == c.n2 && e.alts == c.alts
                        if (!partAHit) {
                            partAMissBuf[nPartAMiss++] = i
                        } else if (pp != null) {
                            pp.actualCandPartAHit++
                        }

                        if (needCbndGlobal) {
                            val nextCp = if (c.surface.isEmpty()) {
                                -1
                            } else {
                                val nxtRaw = if (c.len == d0Len) d0N1 else c.n1
                                if (nxtRaw.isEmpty()) EOS_CHAR else numClassCp(firstCodePoint(nxtRaw))
                            }
                            cbndNextCps[i] = nextCp
                            if (!e.hasCbnd || e.cbndNextCp != nextCp) {
                                cbndMissBuf[nCbndMiss++] = i
                            }
                        }

                        if (curCwnTails != null) {
                            val tl = curCwnTails[i]
                            val cwnR12Hit = partAHit && e.hasCwnR12 &&
                                e.cwnR1Empty == tl.r1Empty && e.cwnR1EosId == tl.r1EosId && e.cwnR2EosId == tl.r2EosId
                            if (!cwnR12Hit) {
                                cwnFullMissBuf[nCwnFullMiss++] = i
                            } else {
                                if (pp != null) pp.actualCandCwnHit++
                                if (needCwnLrDecay) {
                                    val decHit = e.hasCwnDecay && e.cwnAnyNear == cwnAnyNear &&
                                        e.cwnNearRLen == tl.nearRLen && equalIntPrefix(tl.nearRIds, e.cwnNearRIds, tl.nearRLen)
                                    if (!decHit) {
                                        cwnDecayMissBuf[nCwnDecayMiss++] = i
                                    } else if (pp != null) {
                                        pp.actualCandCwnDecHit++
                                    }
                                }
                            }
                        }

                        if (curRctxs != null) {
                            if (!e.hasRctx || e.rctx != curRctxs[i]) {
                                rctxMissBuf[nRctxMiss++] = i
                            } else if (pp != null) {
                                pp.actualCandRctxHit++
                            }
                        }

                        if (needLrPoolGlobal) {
                            if (!e.hasLrPool || e.lrctx != curLrctx) {
                                lrPoolMissBuf[nLrPoolMiss++] = i
                            } else if (pp != null) {
                                pp.actualCandLrPoolHit++
                            }
                        }

                        if (needLrDistGlobal) {
                            if (!e.hasLrDist || e.lrWords != curLrWords || e.lrW == null || !e.lrW!!.contentEquals(curLrW)) {
                                lrDistMissBuf[nLrDistMiss++] = i
                            } else if (pp != null) {
                                pp.actualCandLrDistHit++
                            }
                        }
                    }

                    if (nLeftMiss > 0 || nPartAMiss > 0 || nCbndMiss > 0 || nCwnFullMiss > 0 || nCwnDecayMiss > 0 || nRctxMiss > 0 || nLrPoolMiss > 0 || nLrDistMiss > 0) {
                        val leftMissIdxs = if (nLeftMiss > 0) leftMissBuf.copyOf(nLeftMiss) else EMPTY_INT_ARRAY
                        val partAMissIdxs = if (nPartAMiss > 0) partAMissBuf.copyOf(nPartAMiss) else EMPTY_INT_ARRAY
                        val cbndMissIdxs = if (nCbndMiss > 0) cbndMissBuf.copyOf(nCbndMiss) else EMPTY_INT_ARRAY
                        val cwnFullMissIdxs = if (nCwnFullMiss > 0) cwnFullMissBuf.copyOf(nCwnFullMiss) else EMPTY_INT_ARRAY
                        val cwnDecayMissIdxs = if (nCwnDecayMiss > 0) cwnDecayMissBuf.copyOf(nCwnDecayMiss) else EMPTY_INT_ARRAY
                        val rctxMissIdxs = if (nRctxMiss > 0) rctxMissBuf.copyOf(nRctxMiss) else EMPTY_INT_ARRAY
                        val lrPoolMissIdxs = if (nLrPoolMiss > 0) lrPoolMissBuf.copyOf(nLrPoolMiss) else EMPTY_INT_ARRAY
                        val lrDistMissIdxs = if (nLrDistMiss > 0) lrDistMissBuf.copyOf(nLrDistMiss) else EMPTY_INT_ARRAY
                        computeRawSubsets(
                            entries = entries,
                            memo = memo,
                            ctxAll = ctxAll,
                            prev = if (prev >= 0) words[prev].surface else null,
                            prevIdx = prev,
                            cands = cands,
                            d0Len = d0Len,
                            d0N1 = d0N1,
                            regionStart = regionStart,
                            leftWords = leftWords,
                            leftCWords = leftCWords,
                            leftText = left,
                            prefixWords = headSurfaces,
                            leftMissIdxs = leftMissIdxs,
                            partAMissIdxs = partAMissIdxs,
                            cbndMissIdxs = cbndMissIdxs,
                            cwnFullMissIdxs = cwnFullMissIdxs,
                            cwnDecayMissIdxs = cwnDecayMissIdxs,
                            rctxMissIdxs = rctxMissIdxs,
                            lrPoolMissIdxs = lrPoolMissIdxs,
                            lrDistMissIdxs = lrDistMissIdxs,
                            cwnTails = curCwnTails,
                            cwnAnyNear = cwnAnyNear,
                            curRctxs = curRctxs,
                            curLrctx = curLrctx,
                            curLrWords = curLrWords,
                            curLrW = curLrW,
                        )
                        commitCandCacheKeys(
                            entries = entries,
                            cands = cands,
                            leftMissIdxs = leftMissIdxs,
                            partAMissIdxs = partAMissIdxs,
                            cbndMissIdxs = cbndMissIdxs,
                            cbndNextCps = cbndNextCps,
                            cwnFullMissIdxs = cwnFullMissIdxs,
                            cwnDecayMissIdxs = cwnDecayMissIdxs,
                            cwnTails = curCwnTails,
                            cwnAnyNear = cwnAnyNear,
                            rctxMissIdxs = rctxMissIdxs,
                            curRctxs = curRctxs,
                            lrPoolMissIdxs = lrPoolMissIdxs,
                            curLrctx = curLrctx,
                            lrDistMissIdxs = lrDistMissIdxs,
                            curLrWords = curLrWords,
                            curLrW = curLrW,
                        )
                    }

                    val x = assembleFeatures(entries, cands, d0, lrctxEmpty = curLrctx.isEmpty())
                    trace?.invoke(j, x)
                    evalLgbmPerCandidate(entries, x, scoreBuf, useCache)

                    var best = 0
                    var bestScore = Double.NEGATIVE_INFINITY
                    val d0Score = scoreBuf[d0]
                    for (k in cands.indices) {
                        val s = scoreBuf[k]
                        if (s > bestScore) { bestScore = s; best = k }
                    }
                    val chosen = if (best != d0 && bestScore - d0Score > TAU) best else d0
                    val chosenScore = scoreBuf[chosen]
                    if (oneEditAlts != null) {
                        val d0La = cands[d0].la
                        for (k in cands.indices) {
                            if (k == chosen) continue
                            oneEditAlts.add(
                                AltCandidate(
                                    j = j,
                                    altWordId = cands[k].word,
                                    margin = chosenScore - scoreBuf[k],
                                    laGap = cands[k].la - d0La,
                                )
                            )
                        }
                    }
                    if (chosen != d0) {
                        path = (path.subList(0, j) + follow(cands[best].word)).toMutableList()
                    }
                }
                j++
            }
        } catch (t: Throwable) {
            // 計算途中の例外/エラーで部分更新されたキャッシュが残らないよう全体を破棄する
            if (useCache) clearDecisionCache()
            throw t
        }

        val results = ArrayList<ConversionPath>(nBest)
        val seen = HashSet<String>(nBest * 2)
        val top1Surface = path.joinToString("") { words[it].surface }
        seen.add(top1Surface)
        results.add(ConversionPath(top1Surface, path.map { words[it] }))

        if (oneEditAlts != null && oneEditAlts.isNotEmpty() && results.size < nBest) {
            val pathIndexByStart = IntArray(n + 1) { -1 }
            for (m in path.indices) {
                val startPos = words[path[m]].start
                if (startPos in 0..n) {
                    pathIndexByStart[startPos] = m
                }
            }
            oneEditAlts.sortWith(compareBy<AltCandidate> { it.margin }.thenBy { it.laGap })
            for (alt in oneEditAlts) {
                if (results.size >= nBest) break
                val altPath = ArrayList<Int>(path.size + 2)
                for (p in 0 until alt.j) {
                    altPath.add(path[p])
                }
                var cur = alt.altWordId
                while (cur >= 0) {
                    altPath.add(cur)
                    val w = words[cur]
                    val endPos = w.start + w.len
                    if (endPos in 0 until n) {
                        val m = pathIndexByStart[endPos]
                        if (m > alt.j && w.rid == words[path[m - 1]].rid) {
                            for (p in m until path.size) {
                                altPath.add(path[p])
                            }
                            break
                        }
                    }
                    cur = next[cur]
                }
                val surface = altPath.joinToString("") { words[it].surface }
                if (seen.add(surface)) {
                    results.add(ConversionPath(surface, altPath.map { words[it] }))
                }
            }
        }
        return results
    }

    private fun argminLa(cands: List<Cand>): Int {
        var d0 = 0
        for (k in cands.indices) if (cands[k].la < cands[d0].la) d0 = k
        return d0
    }

    // ------------------------------------------------------------ 左文脈の区切り (単語・内容語セグメンテーション)

    private fun segmentLeftCached(left: String): Pair<List<String>, List<String>> {
        if (left == lastLeft) return lastLeftWords to lastLeftCWords
        val words = segment(left)
        val cwords = if (needCwn) segmentCwords(left) else emptyList()
        lastLeft = left
        lastLeftWords = words
        lastLeftCWords = cwords
        return words to cwords
    }

    /** 表記だけの 1-gram Viterbi で語に区切る (数字は 0 にまとめた表記で区切って返す)。 */
    fun segment(text: String): List<String> {
        val nt = JasmineConversionTables.numClass(text)
        if (nt.isEmpty()) return emptyList()
        val cps = toCodePoints(nt)
        val n = cps.size
        val bmpOnly = (nt.length == n)
        val best = DoubleArray(n + 1) { Double.POSITIVE_INFINITY }
        best[0] = 0.0
        val back = IntArray(n + 1)
        val unkCost = tables.unkSegCost
        for (i in 0 until n) {
            val bi = best[i]
            if (bi == Double.POSITIVE_INFINITY) continue
            val maxL = minOf(SEG_MAX_LEN, n - i)
            for (len in 1..maxL) {
                val sub = if (bmpOnly) nt.substring(i, i + len) else String(cps, i, len)
                var c = tables.segCostOrNaN(sub)
                if (c.isNaN()) {
                    if (len > 1) continue
                    c = unkCost
                }
                if (bi + c < best[i + len]) {
                    best[i + len] = bi + c
                    back[i + len] = i
                }
            }
        }
        val out = ArrayList<String>()
        var i = n
        while (i > 0) {
            val b = back[i]
            out.add(if (bmpOnly) nt.substring(b, i) else String(cps, b, i - b))
            i = b
        }
        out.reverse()
        return out
    }

    /** cword.go の cwordSegModel と同一の左文脈内容語抽出 (SEG_MAX_LEN=32, normWord, 英字ランまとめ)。 */
    private fun segmentCwords(text: String): List<String> {
        val nt = JasmineConversionTables.normWord(text)
        if (nt.isEmpty()) return emptyList()
        val cps = toCodePoints(nt)
        val n = cps.size
        val bmpOnly = (nt.length == n)
        val best = DoubleArray(n + 1) { Double.POSITIVE_INFINITY }
        best[0] = 0.0
        val back = IntArray(n + 1)
        val unkCost = tables.unkSegCost
        for (i in 0 until n) {
            val bi = best[i]
            if (bi == Double.POSITIVE_INFINITY) continue
            val maxL = minOf(CWORD_SEG_MAX_LEN, n - i)
            for (len in 1..maxL) {
                val sub = if (bmpOnly) nt.substring(i, i + len) else String(cps, i, len)
                var c = tables.segCostOrNaN(sub)
                if (c.isNaN()) {
                    if (len > 1) continue
                    c = unkCost
                }
                if (bi + c < best[i + len]) {
                    best[i + len] = bi + c
                    back[i + len] = i
                }
            }
            if (isAsciiLatin(cps[i])) {
                var j = i + 1
                while (j < n && (isAsciiLatin(cps[j]) || cps[j] == '0'.code)) j++
                if (j > i + 1 && bi + unkCost < best[j]) {
                    best[j] = bi + unkCost
                    back[j] = i
                }
            }
        }
        val seg = ArrayList<String>()
        var i = n
        while (i > 0) {
            val b = back[i]
            val tok = if (bmpOnly) nt.substring(b, i) else String(cps, b, i - b)
            if (isContentCword(tok)) seg.add(tok)
            i = b
        }
        seg.reverse()
        return seg
    }

    // ------------------------------------------------------------ 特徴量 (候補単体生値キャッシュ + 差分組み立て)

    private fun resolveCandEntries(
        useCache: Boolean,
        pos: Int,
        headSurfaces: List<String>,
        regionStart: Boolean,
        cands: List<Cand>,
    ): Array<CandEntry> {
        val k = cands.size
        if (!useCache) return Array(k) { CandEntry(nRawSlots, nFeatures) }
        var pc = posCandCache[pos]
        if (pc == null || pc.regionStart != regionStart || pc.prefixWords != headSurfaces) {
            if (pc != null) {
                totalCandEntries -= pc.byCand.size
            }
            pc = PosCache(headSurfaces.toList(), regionStart)
            posCandCache[pos] = pc
            while (posCandCache.size > MAX_DECISION_CACHE_ENTRIES) {
                if (!evictOldestPosExcept(pos)) break
            }
        }
        val byCand = pc.byCand
        if (byCand.size >= MAX_CANDS_PER_POS) {
            totalCandEntries -= byCand.size
            byCand.clear()
        }
        return Array(k) { i ->
            val c = cands[i]
            var occ = 0
            for (p in 0 until i) {
                val cp = cands[p]
                if (cp.len == c.len && cp.surface == c.surface) occ++
            }
            val key = CandKey(c.surface, c.len, occ)
            byCand[key] ?: run {
                while (totalCandEntries >= MAX_TOTAL_CAND_ENTRIES) {
                    if (!evictOldestPosExcept(pos)) break
                }
                CandEntry(nRawSlots, nFeatures).also {
                    byCand[key] = it
                    totalCandEntries++
                }
            }
        }
    }

    /** 現在使用中の [keepPos] 以外で最も古い位置キャッシュを 1 件破棄する。 */
    private fun evictOldestPosExcept(keepPos: Int): Boolean {
        val iter = posCandCache.entries.iterator()
        while (iter.hasNext()) {
            val e = iter.next()
            if (e.key != keepPos) {
                totalCandEntries -= e.value.byCand.size
                iter.remove()
                return true
            }
        }
        return false
    }

    /** computeRawSubsets の正常完了後にのみ各キャッシュサブブロックのキーと計算済みフラグを確定する。 */
    private fun commitCandCacheKeys(
        entries: Array<CandEntry>,
        cands: List<Cand>,
        leftMissIdxs: IntArray,
        partAMissIdxs: IntArray,
        cbndMissIdxs: IntArray,
        cbndNextCps: IntArray,
        cwnFullMissIdxs: IntArray,
        cwnDecayMissIdxs: IntArray,
        cwnTails: Array<CwnTailInfo>?,
        cwnAnyNear: Boolean,
        rctxMissIdxs: IntArray,
        curRctxs: Array<ArrayList<String>>?,
        lrPoolMissIdxs: IntArray,
        curLrctx: List<String>,
        lrDistMissIdxs: IntArray,
        curLrWords: List<String>,
        curLrW: DoubleArray,
    ) {
        for (i in leftMissIdxs) {
            entries[i].hasLeft = true
        }
        for (i in partAMissIdxs) {
            val e = entries[i]
            val c = cands[i]
            e.n1 = c.n1
            e.n2 = c.n2
            e.alts = c.alts
            e.hasPartA = true
        }
        for (i in cbndMissIdxs) {
            val e = entries[i]
            e.cbndNextCp = cbndNextCps[i]
            e.hasCbnd = true
        }
        if (cwnTails != null) {
            for (i in cwnFullMissIdxs) {
                val e = entries[i]
                val tl = cwnTails[i]
                e.cwnR1Empty = tl.r1Empty
                e.cwnR1EosId = tl.r1EosId
                e.cwnR2EosId = tl.r2EosId
                e.hasCwnR12 = true
                if (needCwnLrDecay) {
                    e.cwnNearRIds = tl.nearRIds
                    e.cwnNearRLen = tl.nearRLen
                    e.cwnAnyNear = cwnAnyNear
                    e.hasCwnDecay = true
                }
            }
            for (i in cwnDecayMissIdxs) {
                val e = entries[i]
                val tl = cwnTails[i]
                e.cwnNearRIds = tl.nearRIds
                e.cwnNearRLen = tl.nearRLen
                e.cwnAnyNear = cwnAnyNear
                e.hasCwnDecay = true
            }
        }
        if (curRctxs != null) {
            for (i in rctxMissIdxs) {
                val e = entries[i]
                e.rctx = curRctxs[i]
                e.hasRctx = true
            }
        }
        for (i in lrPoolMissIdxs) {
            val e = entries[i]
            e.lrctx = curLrctx
            e.hasLrPool = true
        }
        for (i in lrDistMissIdxs) {
            val e = entries[i]
            e.lrWords = curLrWords
            e.lrW = curLrW
            e.hasLrDist = true
        }
    }

    private fun writeRaw(raws: Array<DoubleArray>, idxs: IntArray, name: String, values: DoubleArray) {
        val slot = rawSlot[name] ?: return
        for (u in idxs.indices) raws[idxs[u]][slot] = values[u]
    }

    private fun computeRawSubsets(
        entries: Array<CandEntry>,
        memo: CallMemo,
        ctxAll: List<String>,
        prev: String?,
        prevIdx: Int,
        cands: List<Cand>,
        d0Len: Int,
        d0N1: String,
        regionStart: Boolean,
        leftWords: List<String>,
        leftCWords: List<String>,
        leftText: String,
        prefixWords: List<String>,
        leftMissIdxs: IntArray,
        partAMissIdxs: IntArray,
        cbndMissIdxs: IntArray,
        cwnFullMissIdxs: IntArray,
        cwnDecayMissIdxs: IntArray,
        rctxMissIdxs: IntArray,
        lrPoolMissIdxs: IntArray,
        lrDistMissIdxs: IntArray,
        cwnTails: Array<CwnTailInfo>?,
        cwnAnyNear: Boolean,
        curRctxs: Array<ArrayList<String>>?,
        curLrctx: List<String>,
        curLrWords: List<String>,
        curLrW: DoubleArray,
    ) {
        val pp = phaseProfiler
        val tFeatPre0 = if (pp != null) System.nanoTime() else 0L
        val t = tables
        val k = cands.size
        val raws = Array(k) { entries[it].raw }
        val hasLeft = leftMissIdxs.isNotEmpty()
        val hasNear = partAMissIdxs.isNotEmpty()
        val hasRctx = rctxMissIdxs.isNotEmpty()
        val hasLrPool = lrPoolMissIdxs.isNotEmpty()
        val hasLrDist = lrDistMissIdxs.isNotEmpty()

        // 共通基本量（対象候補分のみ計算）
        val needCidHere = hasLeft || hasNear || hasRctx || hasLrPool || hasLrDist
        val cid = if (needCidHere) IntArray(k) { memo.idOfWord(cands[it].word) } else EMPTY_INT_ARRAY
        val needDf = needLocal || needCooc || needLnear || needRight || needRfar || needRaltPmi || needLrPmi || needMitPmi || needMitLrp || needMitRaltSppmi
        val needDfHere = needDf && (hasLeft || hasNear || (hasRctx && (needRfar || needMitRfar)) || (hasLrPool && needLrPmi) || (hasLrDist && needMitLrp))
        val df = if (needDfHere) DoubleArray(k) { if (cid[it] >= 0) t.df(cid[it]).toDouble() else 0.0 } else EMPTY_DOUBLE_ARRAY
        val nDoc = t.N.toDouble()

        val nearLeft = if (hasLeft || hasNear) {
            val leftChain = (leftWords + prefixWords).filter { it.isNotEmpty() }
            if (leftChain.size > 2) leftChain.takeLast(2) else leftChain
        } else emptyList()

        val needChain = (hasLeft || hasNear) && (needNgram || needRaltLp || needMitRaltWlp || needMitNgSafeC || needMitNgSafeN1)
        var cPrev2 = t.BOS
        var cPrev1 = t.BOS
        if (needChain) {
            val lwSz = leftWords.size
            val pwSz = prefixWords.size
            cPrev1 = when {
                pwSz >= 1 -> memo.idOfStr(prefixWords[pwSz - 1])
                lwSz >= 1 -> memo.idOfStr(leftWords[lwSz - 1])
                else -> t.BOS
            }
            cPrev2 = when {
                pwSz >= 2 -> memo.idOfStr(prefixWords[pwSz - 2])
                pwSz == 1 && lwSz >= 1 -> memo.idOfStr(leftWords[lwSz - 1])
                pwSz == 0 && lwSz >= 2 -> memo.idOfStr(leftWords[lwSz - 2])
                else -> t.BOS
            }
        }
        val needCharCtx = needCngram || needRaltClp || needMitRaltClp || needMitCng
        val tNear1 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featPreNs += tNear1 - tFeatPre0

        // ---- Left のみ特徴量 (候補初回のみ計算・約 90% ヒット) ----
        if (hasLeft) {
            computeLeftRawSubset(
                entries = entries,
                raws = raws,
                idxs = leftMissIdxs,
                memo = memo,
                ctxAll = ctxAll,
                nearLeft = nearLeft,
                prev = prev,
                prevIdx = prevIdx,
                cands = cands,
                cid = cid,
                df = df,
                nDoc = nDoc,
                regionStart = regionStart,
                leftCWords = leftCWords,
                leftText = leftText,
                prefixWords = prefixWords,
                cPrev2 = cPrev2,
                cPrev1 = cPrev1,
                needCharCtx = needCharCtx,
            )
        }

        // ---- Near のみ: local.bi_next / right.* ----
        if (hasNear && (needLocal || needRight)) {
            emitNearLocalRightFeatures(raws, partAMissIdxs, memo, cands, cid, df, nDoc)
        }

        val tW2vBase0 = if (pp != null) System.nanoTime() else 0L
        val farW2vBefore = pp?.featFarW2vNs ?: 0L
        if (pp != null) pp.featNearLocalNgChrNs += tW2vBase0 - tNear1
        fun getOutUnit(w: String): FloatArray? = memo.outUnitOfStr(w)
        fun getOutRaw(w: String): FloatArray? = memo.outRawOfStr(w)

        val needCvInUnit = t.hasVecIn && (
            (hasLeft && (needVecW2vLeft || needVecW2vPrev || needW2vIO)) ||
                (hasNear && (needVecW2vNext || needRaltCos || needMitW2vRalt || needMitW2vNear || needW2vIO)) ||
                (hasRctx && (needVecW2vRight || needW2vIO)) ||
                (hasLrPool && (needLrCos || needW2vIO)) ||
                (hasLrDist && (needMitW2vDist || needW2vIO))
            )
        val cvInUnit: Array<FloatArray?> = if (needCvInUnit) Array(k) { memo.inUnitOfWord(cands[it].word) } else emptyArray()

        // ---- vec_w2v (12) ----
        val doW2vLeft = hasLeft && needVecW2vLeft
        val doW2vRight = hasRctx && needVecW2vRight
        val doW2vPrev = hasLeft && needVecW2vPrev
        val doW2vNext = hasNear && needVecW2vNext
        if (t.hasVecIn && (doW2vLeft || doW2vRight || doW2vPrev || doW2vNext)) {
            emitVecW2vBaseFeatures(
                raws = raws, leftIdxs = leftMissIdxs, nearIdxs = partAMissIdxs, rctxIdxs = rctxMissIdxs,
                memo = memo, cands = cands, cid = cid, cvInUnit = cvInUnit,
                ctxAll = ctxAll, nearLeft = nearLeft,
                doW2vLeft = doW2vLeft, doW2vRight = doW2vRight, doW2vPrev = doW2vPrev, doW2vNext = doW2vNext,
            )
        }

        val tNg0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featNearW2vNs += (tNg0 - tW2vBase0) - (pp.featFarW2vNs - farW2vBefore)
        val charCtx = if (hasNear && needCharCtx) CharLpContext(memo, partAMissIdxs.size) else null

        // ---- ngram / cngram (Near 分のみ、Left 値は entries から再利用) ----
        if (hasNear && (needNgram || needCngram)) {
            emitNgramAndCngramFeatures(raws, entries, partAMissIdxs, memo, cands, cid, cPrev1, charCtx)
        }

        // ---- rfar (11) ----
        val tRfar0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featNearLocalNgChrNs += tRfar0 - tNg0
        if (hasRctx && needRfar && curRctxs != null) {
            emitRfarFeatures(raws, rctxMissIdxs, cid, df, nDoc, curRctxs)
        }

        // ---- ralt (12) ----
        val tRalt0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featFarOtherNs += tRalt0 - tRfar0
        if (hasNear && needRalt) {
            emitRaltFeatures(raws, entries, partAMissIdxs, memo, cands, cid, df, nDoc, cvInUnit, cPrev1, charCtx)
        }

        // ---- lr.* (pool) + cbnd.* ----
        val tLrPool0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featNearLocalNgChrNs += tLrPool0 - tRalt0
        if (hasLrPool && (needLrN || needLrPmi)) {
            emitLrPmiPoolFeatures(raws, lrPoolMissIdxs, cid, df, nDoc, curLrctx)
        }
        val tLrCos0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featFarOtherNs += tLrCos0 - tLrPool0
        if (hasLrPool && t.hasVecIn && needLrCos) {
            emitLrCosPoolFeatures(raws, lrPoolMissIdxs, memo, cid, cvInUnit, curLrctx)
        }

        val tCbnd0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featFarW2vNs += tCbnd0 - tLrCos0
        if (cbndMissIdxs.isNotEmpty() && (needCbnd || needMitCb)) {
            emitCbndRightFeatures(raws, entries, cbndMissIdxs, cands, d0Len, d0N1)
        }

        // ---- mitFeatures (cand_end, right/rfar pmi, ng, cng) ----
        if (hasNear && needMitCandEnd) {
            writeRaw(raws, partAMissIdxs, "mozc.cand_end", DoubleArray(partAMissIdxs.size) { if (cands[partAMissIdxs[it]].n1.isEmpty()) 1.0 else 0.0 })
        }
        if ((hasNear && needMitRight) || (hasRctx && needMitRfar)) {
            emitMitPmiRightFeatures(raws, partAMissIdxs, rctxMissIdxs, cands, cid, df, nDoc, curRctxs)
        }
        if (hasNear && needMitNg) {
            emitMitNgFeatures(raws, entries, partAMissIdxs, memo, cands, cid, df, nDoc, cPrev1, charCtx)
        }
        if (hasNear && needMitCng) {
            emitMitCngFeatures(raws, entries, partAMissIdxs, cands, charCtx!!)
        }

        // 距離減衰プール (mitLRP / mitW2V / w2v2)
        val tLrDist0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featNearLocalNgChrNs += tLrDist0 - tCbnd0
        if (hasLrDist && needMitLrp) {
            emitMitLrpFeatures(raws, lrDistMissIdxs, cid, df, nDoc, curLrWords, curLrW)
        }

        val tMitW2v0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featFarOtherNs += tMitW2v0 - tLrDist0
        val doMitW2vRalt = hasNear && needMitW2vRalt
        val doMitW2vDist = hasLrDist && needMitW2vDist
        val doMitW2vNear = hasNear && needMitW2vNear
        if (t.hasVecIn && (doMitW2vRalt || doMitW2vDist || doMitW2vNear)) {
            emitMitW2vFeatures(
                raws = raws, nearIdxs = partAMissIdxs, lrDistIdxs = lrDistMissIdxs,
                memo = memo, cands = cands, cvInUnit = cvInUnit,
                nearLeft = nearLeft, lrWords = curLrWords, lrW = curLrW,
                doMitW2vRalt = doMitW2vRalt, doMitW2vDist = doMitW2vDist, doMitW2vNear = doMitW2vNear,
            )
        }

        // ---- cwn (Near + Far decay、Left 値は entries から再利用) ----
        val tCwn0 = if (pp != null) System.nanoTime() else 0L
        val farOtherBeforeCwn = pp?.featFarOtherNs ?: 0L
        if (pp != null) pp.featNearW2vNs += tCwn0 - tMitW2v0
        if (t.hasCwn && needCwn && cwnTails != null) {
            if (cwnFullMissIdxs.isNotEmpty()) {
                emitCwordRightFeatures(raws, entries, cwnFullMissIdxs, cands, cwnTails, cwnAnyNear, leftCWords, prefixWords)
            }
            if (needCwnLrDecay && cwnDecayMissIdxs.isNotEmpty()) {
                updateCwnLrDecayOnly(raws, entries, cwnDecayMissIdxs, cwnTails, cwnAnyNear)
            }
        }
        val tCtype0 = if (pp != null) System.nanoTime() else 0L
        if (pp != null) pp.featNearCwnNs += (tCtype0 - tCwn0) - (pp.featFarOtherNs - farOtherBeforeCwn)

        // ---- ctype (Near の右境界 6 列のみ) ----
        if (hasNear && needCtype) {
            emitCtypeRightFeatures(raws, entries, partAMissIdxs, cands)
        }
        val tW2v20 = if (pp != null) System.nanoTime() else 0L
        val farW2vBefore2 = pp?.featFarW2vNs ?: 0L
        if (pp != null) pp.featNearCtypeNs += tW2v20 - tCtype0

        // ---- w2v2: w2v_out (27) / w2v_io (27) / w2v_iodot (27) ----
        val needW2v2Here = hasLeft || hasNear || hasRctx || hasLrPool || hasLrDist
        if (needW2v2Here && t.hasVecIn && t.hasVecOut && (needW2vOut || needW2vIO || needW2vID)) {
            val lrW32 = if (hasLrDist) FloatArray(curLrW.size) { curLrW[it].toFloat() } else FloatArray(0)
            if (needW2vOut) {
                val cvOut = Array(k) { memo.outUnitOfWord(cands[it].word) }
                emitW2v2Block(
                    raws, memo, cands, cid, ctxAll, nearLeft, curLrctx, curLrWords, lrW32,
                    cvOut, ::getOutUnit, useRaw = false, modeOutUnit = true, dotTag = DOT_TAG_OUT_OUT,
                    vecPrefix = "vec_w2vo", statKey = "cos", raltKey = "coso", lrKey = "coso",
                    leftIdxs = leftMissIdxs, nearIdxs = partAMissIdxs, rctxIdxs = rctxMissIdxs, lrPoolIdxs = lrPoolMissIdxs, lrDistIdxs = lrDistMissIdxs,
                )
            }
            if (needW2vIO) {
                emitW2v2Block(
                    raws, memo, cands, cid, ctxAll, nearLeft, curLrctx, curLrWords, lrW32,
                    cvInUnit, ::getOutUnit, useRaw = false, modeOutUnit = true, dotTag = DOT_TAG_IN_OUT,
                    vecPrefix = "vec_w2vio", statKey = "cos", raltKey = "cosio", lrKey = "cosio",
                    leftIdxs = leftMissIdxs, nearIdxs = partAMissIdxs, rctxIdxs = rctxMissIdxs, lrPoolIdxs = lrPoolMissIdxs, lrDistIdxs = lrDistMissIdxs,
                )
            }
            if (needW2vID) {
                val cvInRaw = Array(k) { memo.inRawOfWord(cands[it].word) }
                emitW2v2Block(
                    raws, memo, cands, cid, ctxAll, nearLeft, curLrctx, curLrWords, lrW32,
                    cvInRaw, ::getOutRaw, useRaw = true, modeOutUnit = false, dotTag = DOT_TAG_INRAW_OUTRAW,
                    vecPrefix = "vec_w2vid", statKey = "dot", raltKey = "dotio", lrKey = "dotio",
                    leftIdxs = leftMissIdxs, nearIdxs = partAMissIdxs, rctxIdxs = rctxMissIdxs, lrPoolIdxs = lrPoolMissIdxs, lrDistIdxs = lrDistMissIdxs,
                )
            }
        }
        if (pp != null) pp.featNearW2vNs += (System.nanoTime() - tW2v20) - (pp.featFarW2vNs - farW2vBefore2)
    }

    /**
     * Left のみ依存する生値特徴量と中間値（leftLpC / leftLpCSafe / leftSurfChar / cbndLeft / ctypeLeft / cwnLeft）を
     * 候補初回のみ計算して CandEntry へ格納する（同じ PosCache 内で ~90% ヒット）。
     */
    private fun computeLeftRawSubset(
        entries: Array<CandEntry>,
        raws: Array<DoubleArray>,
        idxs: IntArray,
        memo: CallMemo,
        ctxAll: List<String>,
        nearLeft: List<String>,
        prev: String?,
        prevIdx: Int,
        cands: List<Cand>,
        cid: IntArray,
        df: DoubleArray,
        nDoc: Double,
        regionStart: Boolean,
        leftCWords: List<String>,
        leftText: String,
        prefixWords: List<String>,
        cPrev2: Int,
        cPrev1: Int,
        needCharCtx: Boolean,
    ) {
        val t = tables
        val m = idxs.size

        // mozc (Left のみ 7 列)
        rawSlot["mozc.read_len"]?.let { s -> for (i in idxs) raws[i][s] = cands[i].len.toDouble() }
        rawSlot["mozc.surf_len"]?.let { s -> for (i in idxs) raws[i][s] = cpLen(cands[i].surface).toDouble() }
        rawSlot["mozc.region_start"]?.let { s -> val v = if (regionStart) 1.0 else 0.0; for (i in idxs) raws[i][s] = v }
        rawSlot["mozc.n_left"]?.let { s -> val v = ctxAll.size.toDouble(); for (i in idxs) raws[i][s] = v }
        rawSlot["mozc.kanji"]?.let { s -> for (i in idxs) raws[i][s] = if (cands[i].surface.any { c -> c in '一'..'鿿' }) 1.0 else 0.0 }
        rawSlot["mozc.kata"]?.let { s -> for (i in idxs) raws[i][s] = if (cands[i].surface.all { c -> c in '゠'..'ヿ' }) 1.0 else 0.0 }
        rawSlot["mozc.hira"]?.let { s -> for (i in idxs) raws[i][s] = if (cands[i].surface.all { c -> c in '぀'..'ゟ' }) 1.0 else 0.0 }

        // local (左 3 列)
        if (needLocal) {
            val prevId = if (prevIdx >= 0) memo.idOfWord(prevIdx) else if (prev == null) t.BOS else memo.idOfStr(prev)
            val lu = DoubleArray(m); val ld = DoubleArray(m); val lbp = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                val ci = cid[i]
                lu[u] = ln1p(if (ci >= 0) t.uni(ci).toDouble() else 0.0)
                ld[u] = ln1p(df[i])
                lbp[u] = ln1p(t.bigram(prevId, ci).toDouble())
            }
            writeRaw(raws, idxs, "local.log_uni", lu)
            writeRaw(raws, idxs, "local.log_df", ld)
            writeRaw(raws, idxs, "local.bi_prev", lbp)
        }

        // cooc (base + sppmi)
        if (needCooc) {
            val aid = IntArray(ctxAll.size) { t.id(ctxAll[it]) }
            val dfa = DoubleArray(aid.size) { if (aid[it] >= 0) t.df(aid[it]).toDouble() else 0.0 }
            val pmax = DoubleArray(m); val pmean = DoubleArray(m); val pmax2 = DoubleArray(m)
            val npairs = DoubleArray(m); val lnmax = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                var mx = Double.NaN; var sum = 0.0; var cnt = 0; var mx2 = Double.NaN; var np = 0; var nmax = 0.0
                for (x in aid.indices) {
                    val nn = t.pair(cid[i], aid[x]).toDouble()
                    if (nn > nmax) nmax = nn
                    if (nn > 0) np++
                    if (nn > 0 && df[i] > 0 && dfa[x] > 0) {
                        val p = ln(nn * nDoc / (df[i] * dfa[x]))
                        if (mx.isNaN() || p > mx) mx = p
                        sum += p; cnt++
                        if (nn >= 2 && (mx2.isNaN() || p > mx2)) mx2 = p
                    }
                }
                pmax[u] = mx; pmean[u] = if (cnt > 0) sum / cnt else Double.NaN; pmax2[u] = mx2
                npairs[u] = np.toDouble(); lnmax[u] = ln1p(nmax)
            }
            writeRaw(raws, idxs, "cooc.pmi_max", pmax)
            writeRaw(raws, idxs, "cooc.pmi_mean", pmean)
            writeRaw(raws, idxs, "cooc.pmi_max_n2", pmax2)
            writeRaw(raws, idxs, "cooc.n_pairs", npairs)
            writeRaw(raws, idxs, "cooc.log_n_max", lnmax)
        }
        if (needMitCooc) {
            val aLen = ctxAll.size
            val coocMax = DoubleArray(m); val coocMean = DoubleArray(m); val coocDecay = DoubleArray(m)
            if (aLen == 0) {
                for (u in 0 until m) { coocMax[u] = Double.NaN; coocMean[u] = Double.NaN; coocDecay[u] = Double.NaN }
            } else {
                for (u in 0 until m) {
                    val i = idxs[u]
                    var mx = 0.0; var sm = 0.0; var dsm = 0.0
                    for ((x, w) in ctxAll.withIndex()) {
                        val s = pairStats(cid[i], df[i], nDoc, w).first
                        if (s > mx) mx = s
                        sm += s
                        dsm += s / sqrt((aLen - x).toDouble())
                    }
                    coocMax[u] = mx; coocMean[u] = sm / aLen; coocDecay[u] = dsm
                }
            }
            writeRaw(raws, idxs, "cooc.sppmi_max", coocMax)
            writeRaw(raws, idxs, "cooc.sppmi_mean", coocMean)
            writeRaw(raws, idxs, "cooc.sppmi_decay_sum", coocDecay)
        }

        // lnear (base + sppmi)
        if (needLnear) {
            val lnearWords = nearLeft.filter { content(it) }
            val lnp = DoubleArray(m) { Double.NaN }; val lnn = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                for (w in lnearWords) {
                    val (p, nn) = pmi(cid[i], df[i], nDoc, w)
                    if (nn > 0) lnn[u] += 1.0
                    if (!p.isNaN() && (lnp[u].isNaN() || p > lnp[u])) lnp[u] = p
                }
            }
            writeRaw(raws, idxs, "lnear.pmi_max", lnp)
            writeRaw(raws, idxs, "lnear.n_pairs", lnn)
        }
        if (needMitLnear) {
            val lnearMax = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                var anyC = false; var mx = 0.0
                for (w in nearLeft) {
                    if (!content(w)) continue
                    anyC = true
                    val s = pairStats(cid[i], df[i], nDoc, w).first
                    if (s > mx) mx = s
                }
                lnearMax[u] = if (anyC) mx else Double.NaN
            }
            writeRaw(raws, idxs, "lnear.sppmi_max", lnearMax)
        }

        // ngram 左 (lp_c / log_tri_c / lp_c_safe)
        if (needNgram) {
            val lpC = DoubleArray(m); val logTriC = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                val v = wordLogpVal(cPrev2, cPrev1, cid[i])
                entries[i].leftLpC = v
                lpC[u] = v
                logTriC[u] = ln1p(maxOf(lastTriCount, 0.0))
            }
            writeRaw(raws, idxs, "ngram.lp_c", lpC)
            writeRaw(raws, idxs, "ngram.log_tri_c", logTriC)
        }
        if (needMitRaltWlp || needMitNgSafeC || needMitNgSafeN2) {
            val lpcS = if (needMitNgSafeC) DoubleArray(m) else DoubleArray(0)
            for (u in 0 until m) {
                val i = idxs[u]
                val v = wordLogpSafeVal(cPrev2, cPrev1, cid[i])
                entries[i].leftLpCSafe = v
                if (needMitNgSafeC) lpcS[u] = v
            }
            if (needMitNgSafeC) writeRaw(raws, idxs, "ngram.lp_c_safe", lpcS)
        }

        // cngram 左 (CandEntry.leftSurfChar へ直接キャッシュし surfChar ダイレクトマップを廃止)
        if (needCharCtx) {
            val charCtxIds = buildCharCtxIdsFast(leftText, prefixWords)
            val wordMean = if (needCngram) DoubleArray(m) else DoubleArray(0)
            for (u in 0 until m) {
                val i = idxs[u]
                val sIds = memo.charIdsOfWord(cands[i].word)
                val lps = charLogpIds(charCtxIds, sIds, EMPTY_INT_ARRAY)
                var sum = 0.0
                for (v in lps) sum += v
                val tCtx = concatTailCtx(charCtxIds, sIds)
                val surf = SurfCharLp(lps, sum, tCtx, packTailCtx(tCtx))
                entries[i].leftSurfChar = surf
                if (needCngram) {
                    wordMean[u] = if (lps.isNotEmpty()) sum / lps.size else Double.NaN
                }
            }
            if (needCngram) writeRaw(raws, idxs, "cngram.lp_word_mean", wordMean)
        }

        // cbnd 左
        if (needCbnd || needMitCb) {
            emitCbndLeftFeatures(raws, entries, idxs, cands, leftText, prefixWords)
        }

        // ctype 左
        if (needCtype) {
            emitCtypeLeftFeatures(raws, entries, idxs, cands, leftText, prefixWords)
        }

        // cwn 左
        if (t.hasCwn && needCwn) {
            emitCwordLeftFeatures(raws, entries, idxs, cands, leftCWords, prefixWords)
        }
    }

    private fun emitCbndLeftFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        cands: List<Cand>,
        leftText: String,
        prefixWords: List<String>,
    ) {
        val m = idxs.size
        val prevLast = lastCodePointNumClass(leftText, prefixWords)
        val leftLP = if (needCbnd) DoubleArray(m) else DoubleArray(0)
        val leftRevLP = if (needCbnd) DoubleArray(m) else DoubleArray(0)
        val leftPMI = if (needCbnd) DoubleArray(m) else DoubleArray(0)
        val leftPMIZero = if (needCbnd) DoubleArray(m) else DoubleArray(0)
        val leftSppmi = if (needMitCb) DoubleArray(m) else DoubleArray(0)
        for (u in 0 until m) {
            val i = idxs[u]
            val c = cands[i]
            val e = entries[i]
            if (c.surface.isEmpty()) {
                e.cbndLastCp = -1
                if (needCbnd) {
                    leftLP[u] = Double.NaN; leftRevLP[u] = Double.NaN; leftPMI[u] = Double.NaN; leftPMIZero[u] = Double.NaN
                    e.cbndLeftLp = Double.NaN; e.cbndLeftPmiZero = Double.NaN
                }
                if (needMitCb) {
                    leftSppmi[u] = Double.NaN; e.cbndLeftSppmi = Double.NaN
                }
            } else {
                val cf = numClassCp(firstCodePoint(c.surface))
                e.cbndLastCp = numClassCp(lastCodePoint(c.surface))
                if (needCbnd) {
                    val ls = charPairStats(prevLast, cf)
                    leftLP[u] = ls[0]; leftRevLP[u] = ls[1]; leftPMI[u] = ls[2]; leftPMIZero[u] = ls[3]
                    e.cbndLeftLp = ls[0]; e.cbndLeftPmiZero = ls[3]
                }
                if (needMitCb) {
                    val s = charSppmi(prevLast, cf)
                    leftSppmi[u] = s; e.cbndLeftSppmi = s
                }
            }
        }
        if (needCbnd) {
            writeRaw(raws, idxs, "cbnd.left_lp", leftLP)
            writeRaw(raws, idxs, "cbnd.left_rev_lp", leftRevLP)
            writeRaw(raws, idxs, "cbnd.left_pmi", leftPMI)
            writeRaw(raws, idxs, "cbnd.left_pmi_zero", leftPMIZero)
        }
        if (needMitCb) {
            writeRaw(raws, idxs, "cbnd.left_sppmi", leftSppmi)
        }
    }

    private fun emitCtypeLeftFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        cands: List<Cand>,
        leftText: String,
        prefixWords: List<String>,
    ) {
        val m = idxs.size
        val prevLastCp = lastCodePointRaw(leftText, prefixWords)
        val prevLastScript = if (prevLastCp >= 0) runeScript(prevLastCp) else SCRIPT_NONE
        val ckKanji = DoubleArray(m); val ckKata = DoubleArray(m); val ckHira = DoubleArray(m)
        val allKanji = DoubleArray(m); val kanjiHira = DoubleArray(m)
        val hasKata = DoubleArray(m); val hasLatin = DoubleArray(m); val hasDigit = DoubleArray(m); val hasSym = DoubleArray(m)
        val kanjiRatio = DoubleArray(m); val hiraRatio = DoubleArray(m); val kataRatio = DoubleArray(m); val nScripts = DoubleArray(m)
        val lSame = DoubleArray(m); val lKK = DoubleArray(m); val lHH = DoubleArray(m); val lTaTa = DoubleArray(m); val lHK = DoubleArray(m)
        for (u in 0 until m) {
            val i = idxs[u]
            val s = cands[i].surface
            ckKanji[u] = if (s.any { it in '一'..'鿿' }) 1.0 else 0.0
            ckKata[u] = if (s.all { it in '゠'..'ヿ' }) 1.0 else 0.0
            ckHira[u] = if (s.all { it in '぀'..'ゟ' }) 1.0 else 0.0
            var nRunes = 0; var nKanji = 0; var nHira = 0; var nKata = 0; var nLatin = 0; var nDigit = 0; var nSym = 0
            val seen = BooleanArray(7)
            var cfScript = SCRIPT_NONE; var clScript = SCRIPT_NONE
            var idx = 0
            while (idx < s.length) {
                val cp = s.codePointAt(idx)
                idx += Character.charCount(cp)
                val sc = runeScript(cp)
                if (nRunes == 0) cfScript = sc
                clScript = sc
                nRunes++
                seen[sc] = true
                when (sc) {
                    SCRIPT_KANJI -> nKanji++
                    SCRIPT_HIRA -> nHira++
                    SCRIPT_KATA -> nKata++
                    SCRIPT_LATIN -> nLatin++
                    SCRIPT_DIGIT -> nDigit++
                    SCRIPT_SYM -> nSym++
                }
            }
            if (nRunes > 0) {
                val denom = nRunes.toDouble()
                allKanji[u] = if (nKanji == nRunes) 1.0 else 0.0
                kanjiHira[u] = if (nKanji > 0 && nHira > 0 && nKanji + nHira == nRunes) 1.0 else 0.0
                hasKata[u] = if (nKata > 0) 1.0 else 0.0
                hasLatin[u] = if (nLatin > 0) 1.0 else 0.0
                hasDigit[u] = if (nDigit > 0) 1.0 else 0.0
                hasSym[u] = if (nSym > 0) 1.0 else 0.0
                kanjiRatio[u] = nKanji / denom
                hiraRatio[u] = nHira / denom
                kataRatio[u] = nKata / denom
                var ns = 0
                for (sc in SCRIPT_KANJI..SCRIPT_SYM) if (seen[sc]) ns++
                nScripts[u] = ns.toDouble()
            }
            lSame[u] = if (prevLastScript > SCRIPT_NONE && prevLastScript == cfScript) 1.0 else 0.0
            lKK[u] = if (prevLastScript == SCRIPT_KANJI && cfScript == SCRIPT_KANJI) 1.0 else 0.0
            lHH[u] = if (prevLastScript == SCRIPT_HIRA && cfScript == SCRIPT_HIRA) 1.0 else 0.0
            lTaTa[u] = if (prevLastScript == SCRIPT_KATA && cfScript == SCRIPT_KATA) 1.0 else 0.0
            lHK[u] = if (prevLastScript == SCRIPT_HIRA && cfScript == SCRIPT_KANJI) 1.0 else 0.0
            entries[i].ctypeClScript = clScript
            entries[i].ctypeLeftAlnum = prevLastScript == cfScript && (cfScript == SCRIPT_LATIN || cfScript == SCRIPT_DIGIT)
        }
        writeRaw(raws, idxs, "ctype._kanji", ckKanji)
        writeRaw(raws, idxs, "ctype._kata", ckKata)
        writeRaw(raws, idxs, "ctype._hira", ckHira)
        writeRaw(raws, idxs, "ctype.all_kanji", allKanji)
        writeRaw(raws, idxs, "ctype.kanji_hira", kanjiHira)
        writeRaw(raws, idxs, "ctype.has_kata", hasKata)
        writeRaw(raws, idxs, "ctype.has_latin", hasLatin)
        writeRaw(raws, idxs, "ctype.has_digit", hasDigit)
        writeRaw(raws, idxs, "ctype.has_sym", hasSym)
        writeRaw(raws, idxs, "ctype.kanji_ratio", kanjiRatio)
        writeRaw(raws, idxs, "ctype.hira_ratio", hiraRatio)
        writeRaw(raws, idxs, "ctype.kata_ratio", kataRatio)
        writeRaw(raws, idxs, "ctype.n_scripts", nScripts)
        writeRaw(raws, idxs, "ctype.l_same_script", lSame)
        writeRaw(raws, idxs, "ctype.l_kanji_kanji", lKK)
        writeRaw(raws, idxs, "ctype.l_hira_hira", lHH)
        writeRaw(raws, idxs, "ctype.l_kata_kata", lTaTa)
        writeRaw(raws, idxs, "ctype.l_hira_kanji", lHK)
    }

    private fun emitCwordLeftFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        cands: List<Cand>,
        leftCWords: List<String>,
        prefixWords: List<String>,
    ) {
        val t = tables
        val m = idxs.size
        val leftCW = ArrayList(leftCWords)
        for (w in prefixWords) {
            val nw = JasmineConversionTables.normWord(w)
            if (isContentCword(nw)) leftCW.add(nw)
        }
        val p2 = if (leftCW.size >= 2) leftCW[leftCW.size - 2] else JasmineConversionTables.CWN_BOS_TOK
        val p1 = if (leftCW.isNotEmpty()) leftCW[leftCW.size - 1] else JasmineConversionTables.CWN_BOS_TOK
        val p2Id = t.cwnId(p2)
        val p1Id = t.cwnId(p1)
        val c1P1 = t.cwn1Count(p1Id).toDouble()
        val tot = t.cwnTotal.toDouble()

        val nearLIds = IntArray(8)
        val nearLC1 = DoubleArray(8)
        var nearLLen = 0
        if (needCwnLrDecay) {
            val seenL = HashSet<String>()
            for (i in leftCW.size - 1 downTo 0) {
                val lw = leftCW[i]
                if (seenL.add(lw)) {
                    val id = t.cwnId(lw)
                    nearLIds[nearLLen] = id
                    nearLC1[nearLLen] = t.cwn1Count(id).toDouble()
                    nearLLen++
                    if (nearLLen == 8) break
                }
            }
        }

        val vIsCW = DoubleArray(m); val vLGain = DoubleArray(m)
        val vLSppmi2 = DoubleArray(m); val vLSppmi3 = DoubleArray(m)
        val vLogBiLC = DoubleArray(m); val vLogTriLC = DoubleArray(m)
        val lpCSlot = rawSlot["cwn.lp_c"] ?: -1

        for (u in 0 until m) {
            val i = idxs[u]
            val e = entries[i]
            val cwi = JasmineConversionTables.normWord(cands[i].surface)
            val isContent = isContentCword(cwi)
            val cidI = if (isContent) t.cwnId(cwi) else -1
            val c1Cw = if (isContent) t.cwn1Count(cidI).toDouble() else 0.0
            e.cwnIsCW = isContent
            e.cwnCwId = cidI
            e.cwnCwC1 = c1Cw
            if (isContent) {
                vIsCW[u] = 1.0
                val lpC = cwordLogp2Id(p2Id, p1Id, cidI)
                val lc123 = triBuf[0].toDouble()
                val lc12 = triBuf[1].toDouble()
                val lc23 = triBuf[2].toDouble()
                val uniLP = if (c1Cw > 0.0 && tot > 0.0) 2.0 * BACKOFF + ln(c1Cw / tot) else FLOOR
                val lGain = lpC - uniLP
                val lSppmi2 = cwordSppmiFrom(lc23, c1P1, c1Cw, tot)
                val lSppmi3 = cwordSppmiFrom(lc123, lc12, c1Cw, tot)
                e.cwnLeftLpC = lpC
                e.cwnLeftGain = lGain
                e.cwnLeftSppmiMax = maxOf(lSppmi2, lSppmi3)
                if (lpCSlot >= 0) raws[i][lpCSlot] = lpC
                vLGain[u] = lGain; vLSppmi2[u] = lSppmi2; vLSppmi3[u] = lSppmi3
                vLogBiLC[u] = ln1p(lc23); vLogTriLC[u] = ln1p(lc123)
                if (needCwnLrDecay) {
                    var sum = 0.0
                    for (idx in 0 until nearLLen) {
                        val c12 = t.cwn2Count(nearLIds[idx], cidI).toDouble()
                        if (c12 > 0.0) {
                            sum += cwordSppmiFrom(c12, nearLC1[idx], c1Cw, tot) / sqrt((idx + 1).toDouble())
                        }
                    }
                    e.cwnLeftDecaySum = sum
                }
            } else {
                e.cwnLeftLpC = 0.0; e.cwnLeftGain = 0.0; e.cwnLeftSppmiMax = 0.0; e.cwnLeftDecaySum = 0.0
            }
        }
        writeRaw(raws, idxs, "cwn.is_cw", vIsCW)
        writeRaw(raws, idxs, "cwn.l_gain", vLGain)
        writeRaw(raws, idxs, "cwn.l_sppmi2", vLSppmi2)
        writeRaw(raws, idxs, "cwn.l_sppmi3", vLSppmi3)
        writeRaw(raws, idxs, "cwn.log_bi_lc", vLogBiLC)
        writeRaw(raws, idxs, "cwn.log_tri_lc", vLogTriLC)
    }

    private inner class CharLpContext(
        private val memo: CallMemo,
        k: Int,
    ) {
        private val localTailCharMemo = HashMap<Long, HashMap<Long, DoubleArray>>(k * 2)
        private val localEosMemo = HashMap<Long, DoubleArray>(k * 2)

        fun tailCharLps(surf: SurfCharLp, a1Idx: Int, a2Idx: Int): DoubleArray {
            if (a1Idx < 0 && a2Idx < 0) return EMPTY_DOUBLE_ARRAY
            val pairKey = (a1Idx.toLong() shl 32) or (a2Idx.toLong() and 0xFFFFFFFFL)
            val inner = localTailCharMemo.getOrPut(surf.tailCtxKey) { HashMap(8) }
            return inner.getOrPut(pairKey) {
                charLogpIds(surf.tailCtx, memo.charIdsOfWord(a1Idx), memo.charIdsOfWord(a2Idx))
            }
        }

        fun eosTailLps(surf: SurfCharLp): DoubleArray {
            return localEosMemo.getOrPut(surf.tailCtxKey) {
                charLogpIds(surf.tailCtx, memo.eosCharIdArr, EMPTY_INT_ARRAY)
            }
        }

        fun windowMeanAndSum(surf: SurfCharLp, tail: DoubleArray): Double {
            val totalLen = surf.lps.size + tail.size
            if (totalLen == 0) return Double.NaN
            var s = surf.sum
            for (v in tail) s += v
            return s / totalLen
        }

        fun windowSum(surf: SurfCharLp, tail: DoubleArray): Double {
            var s = surf.sum
            for (v in tail) s += v
            return s
        }
    }

    private fun emitNearLocalRightFeatures(
        raws: Array<DoubleArray>,
        idxs: IntArray,
        memo: CallMemo,
        cands: List<Cand>,
        cid: IntArray,
        df: DoubleArray,
        nDoc: Double,
    ) {
        val t = tables
        val m = idxs.size
        if (needLocal) {
            val lbn = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                val c = cands[i]
                val n1i = if (c.n1.isEmpty()) t.EOS else memo.idOfWord(c.n1Idx)
                lbn[u] = ln1p(t.bigram(cid[i], n1i).toDouble())
            }
            writeRaw(raws, idxs, "local.bi_next", lbn)
        }
        if (needRight) {
            val rp = DoubleArray(m) { Double.NaN }
            val rn = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                val rw = listOf(cands[i].n1, cands[i].n2).filter { it.isNotEmpty() && content(it) }
                for (w in rw) {
                    val (p, nn) = pmi(cid[i], df[i], nDoc, w)
                    if (nn > 0) rn[u] += 1.0
                    if (!p.isNaN() && (rp[u].isNaN() || p > rp[u])) rp[u] = p
                }
            }
            writeRaw(raws, idxs, "right.pmi_max", rp)
            writeRaw(raws, idxs, "right.n_pairs", rn)
        }
    }

    private fun emitVecW2vBaseFeatures(
        raws: Array<DoubleArray>,
        leftIdxs: IntArray,
        nearIdxs: IntArray,
        rctxIdxs: IntArray,
        memo: CallMemo,
        cands: List<Cand>,
        cid: IntArray,
        cvInUnit: Array<FloatArray?>,
        ctxAll: List<String>,
        nearLeft: List<String>,
        doW2vLeft: Boolean,
        doW2vRight: Boolean,
        doW2vPrev: Boolean,
        doW2vNext: Boolean,
    ) {
        val pp = phaseProfiler
        if (doW2vLeft || doW2vPrev) {
            val mL = leftIdxs.size
            val needCosMax = doW2vLeft && ("vec_w2v.cos_max" in rawSlot)
            val needCosMean = doW2vLeft && ("vec_w2v.cos_mean" in rawSlot)
            val xv: List<FloatArray>
            val xvIds: IntArray
            if (doW2vLeft) {
                val lst = ArrayList<FloatArray>(ctxAll.size)
                val idTmp = IntArray(ctxAll.size)
                var cnt = 0
                for (w in ctxAll) {
                    val v = memo.inUnitOfStr(w) ?: continue
                    lst.add(v)
                    idTmp[cnt++] = memo.idOfStr(w)
                }
                xv = lst
                xvIds = idTmp
            } else {
                xv = emptyList()
                xvIds = EMPTY_INT_ARRAY
            }
            val mMean = if (needCosMean) meanUnit(xv) else null
            val prevMean = if (doW2vPrev && nearLeft.isNotEmpty()) meanUnit(nearLeft.mapNotNull { memo.inUnitOfStr(it) }) else null
            val cmean = if (needCosMean) DoubleArray(mL) { Double.NaN } else DoubleArray(0)
            val cmax = if (needCosMax) DoubleArray(mL) { Double.NaN } else DoubleArray(0)
            val cprev = if (doW2vPrev) DoubleArray(mL) { Double.NaN } else DoubleArray(0)
            for (u in 0 until mL) {
                val i = leftIdxs[u]
                val c = cvInUnit[i] ?: continue
                val cidI = cid[i]
                if (xv.isNotEmpty()) {
                    if (mMean != null) cmean[u] = dot(c, mMean).toDouble()
                    if (needCosMax) {
                        var best = Float.NEGATIVE_INFINITY
                        for (xi in xv.indices) best = maxOf(best, dotCached(DOT_TAG_IN_IN, cidI, xvIds[xi], c, xv[xi]))
                        cmax[u] = best.toDouble()
                    }
                }
                if (prevMean != null) cprev[u] = dot(c, prevMean).toDouble()
            }
            if (needCosMean) writeRaw(raws, leftIdxs, "vec_w2v.cos_mean", cmean)
            if (needCosMax) writeRaw(raws, leftIdxs, "vec_w2v.cos_max", cmax)
            if (doW2vPrev) writeRaw(raws, leftIdxs, "vec_w2v.cos_prev", cprev)
        }
        if (doW2vNext) {
            val mN = nearIdxs.size
            val cnext = DoubleArray(mN) { Double.NaN }
            for (u in 0 until mN) {
                val i = nearIdxs[u]
                val c = cvInUnit[i] ?: continue
                val nm = memo.pairInUnitMean(cands[i].n1Idx, cands[i].n2Idx)
                if (nm != null) cnext[u] = dot(c, nm).toDouble()
            }
            writeRaw(raws, nearIdxs, "vec_w2v.cos_next", cnext)
        }
        if (doW2vRight) {
            val tWr0 = if (pp != null) System.nanoTime() else 0L
            val mR = rctxIdxs.size
            val needRcosMax = "vec_w2v.rcos_max" in rawSlot
            val needRcosMean = "vec_w2v.rcos_mean" in rawSlot
            val rcmean = if (needRcosMean) DoubleArray(mR) { Double.NaN } else DoubleArray(0)
            val rcmax = if (needRcosMax) DoubleArray(mR) { Double.NaN } else DoubleArray(0)
            for (u in 0 until mR) {
                val i = rctxIdxs[u]
                val c = cvInUnit[i] ?: continue
                val cidI = cid[i]
                val n1Idx = cands[i].n1Idx
                if (needRcosMean) {
                    val rm = memo.rvInUnitMean(n1Idx)
                    if (rm != null) rcmean[u] = dot(c, rm).toDouble()
                }
                if (needRcosMax) {
                    val rIdxs = memo.rctxWordIdxsFrom(n1Idx)
                    var best = Float.NEGATIVE_INFINITY
                    var anyR = false
                    for (wIdx in rIdxs) {
                        val x = memo.inUnitOfWord(wIdx) ?: continue
                        anyR = true
                        best = maxOf(best, dotCached(DOT_TAG_IN_IN, cidI, memo.idOfWord(wIdx), c, x))
                    }
                    if (anyR) rcmax[u] = best.toDouble()
                }
            }
            if (needRcosMean) writeRaw(raws, rctxIdxs, "vec_w2v.rcos_mean", rcmean)
            if (needRcosMax) writeRaw(raws, rctxIdxs, "vec_w2v.rcos_max", rcmax)
            if (pp != null) pp.featFarW2vNs += System.nanoTime() - tWr0
        }
    }

    private fun emitNgramAndCngramFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        memo: CallMemo,
        cands: List<Cand>,
        cid: IntArray,
        cPrev1: Int,
        charCtx: CharLpContext?,
    ) {
        val m = idxs.size
        if (needNgram) {
            val lpN1 = DoubleArray(m); val lpN2 = DoubleArray(m)
            val logTriN1 = DoubleArray(m); val logTriN2 = DoubleArray(m)
            val lpMean = DoubleArray(m); val nTerms = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                val c = cands[i]
                val ci = cid[i]
                val lpCVal = entries[i].leftLpC
                val n1Empty = c.n1.isEmpty()
                val n1c = if (n1Empty) -1 else memo.idOfWord(c.n1Idx)
                if (n1Empty) {
                    lpN1[u] = Double.NaN; logTriN1[u] = Double.NaN
                } else {
                    lpN1[u] = wordLogpVal(cPrev1, ci, n1c)
                    logTriN1[u] = ln1p(maxOf(lastTriCount, 0.0))
                }
                if (c.n2.isEmpty()) {
                    lpN2[u] = Double.NaN; logTriN2[u] = Double.NaN
                } else {
                    val n2c = memo.idOfWord(c.n2Idx)
                    lpN2[u] = wordLogpVal(ci, n1c, n2c)
                    logTriN2[u] = ln1p(maxOf(lastTriCount, 0.0))
                }
                var s = 0.0; var cnt = 0
                if (!lpCVal.isNaN()) { s += lpCVal; cnt++ }
                if (!lpN1[u].isNaN()) { s += lpN1[u]; cnt++ }
                if (!lpN2[u].isNaN()) { s += lpN2[u]; cnt++ }
                lpMean[u] = if (cnt == 0) Double.NaN else s / cnt
                nTerms[u] = cnt.toDouble()
            }
            writeRaw(raws, idxs, "ngram.lp_n1", lpN1)
            writeRaw(raws, idxs, "ngram.lp_n2", lpN2)
            writeRaw(raws, idxs, "ngram.lp_mean", lpMean)
            writeRaw(raws, idxs, "ngram.log_tri_n1", logTriN1)
            writeRaw(raws, idxs, "ngram.log_tri_n2", logTriN2)
            writeRaw(raws, idxs, "ngram.n_terms", nTerms)
        }
        if (needCngram) {
            val cc = charCtx!!
            val first = DoubleArray(m)
            val nextFirst = DoubleArray(m); val nextMean = DoubleArray(m)
            val winMean = DoubleArray(m); val winSum = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                val c = cands[i]
                val surf = entries[i].leftSurfChar!!
                val tail = cc.tailCharLps(surf, c.n1Idx, c.n2Idx)
                val sl = surf.lps.size
                first[u] = if (sl > 0) surf.lps[0] else if (tail.isNotEmpty()) tail[0] else Double.NaN
                nextFirst[u] = if (tail.isNotEmpty()) tail[0] else Double.NaN
                nextMean[u] = if (tail.isNotEmpty()) meanOf(tail) else Double.NaN
                val wSum = cc.windowSum(surf, tail)
                val totalLen = sl + tail.size
                winMean[u] = if (totalLen == 0) Double.NaN else wSum / totalLen
                winSum[u] = wSum
            }
            writeRaw(raws, idxs, "cngram.lp_first", first)
            writeRaw(raws, idxs, "cngram.lp_next_first", nextFirst)
            writeRaw(raws, idxs, "cngram.lp_next_mean", nextMean)
            writeRaw(raws, idxs, "cngram.lp_window_mean", winMean)
            writeRaw(raws, idxs, "cngram.lp_window_sum", winSum)
        }
    }

    private fun emitRfarFeatures(
        raws: Array<DoubleArray>,
        idxs: IntArray,
        cid: IntArray,
        df: DoubleArray,
        nDoc: Double,
        rctxs: Array<ArrayList<String>>,
    ) {
        val m = idxs.size
        val fmax = DoubleArray(m) { Double.NaN }; val fmean = DoubleArray(m) { Double.NaN }; val fmax2 = DoubleArray(m) { Double.NaN }
        val fpairs = DoubleArray(m); val flnmax = DoubleArray(m); val fwords = DoubleArray(m)
        for (u in 0 until m) {
            val i = idxs[u]
            val rctx = rctxs[i]
            fwords[u] = rctx.size.toDouble()
            var mx = Double.NaN; var sum = 0.0; var cnt = 0; var mx2 = Double.NaN; var np = 0; var nmax = 0.0
            for (w in rctx) {
                val (p, nn) = pmi(cid[i], df[i], nDoc, w)
                if (nn > nmax) nmax = nn
                if (nn > 0) np++
                if (!p.isNaN()) {
                    if (mx.isNaN() || p > mx) mx = p
                    sum += p; cnt++
                    if (nn >= 2 && (mx2.isNaN() || p > mx2)) mx2 = p
                }
            }
            fmax[u] = mx; fmean[u] = if (cnt > 0) sum / cnt else Double.NaN; fmax2[u] = mx2
            fpairs[u] = np.toDouble(); flnmax[u] = ln1p(nmax)
        }
        writeRaw(raws, idxs, "rfar.pmi_max", fmax)
        writeRaw(raws, idxs, "rfar.pmi_mean", fmean)
        writeRaw(raws, idxs, "rfar.pmi_max_n2", fmax2)
        writeRaw(raws, idxs, "rfar.n_pairs", fpairs)
        writeRaw(raws, idxs, "rfar.log_n_max", flnmax)
        writeRaw(raws, idxs, "rfar.n_words", fwords)
    }

    private fun emitRaltFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        memo: CallMemo,
        cands: List<Cand>,
        cid: IntArray,
        df: DoubleArray,
        nDoc: Double,
        cvInUnit: Array<FloatArray?>,
        cPrev1: Int,
        charCtx: CharLpContext?,
    ) {
        val t = tables
        val m = idxs.size
        val lpMax = DoubleArray(m) { Double.NaN }; val clpMax = DoubleArray(m) { Double.NaN }
        val apMax = DoubleArray(m) { Double.NaN }; val cosMax = DoubleArray(m) { Double.NaN }
        val lpGain = DoubleArray(m) { Double.NaN }; val clpGain = DoubleArray(m) { Double.NaN }
        val apGain = DoubleArray(m) { Double.NaN }; val cosGain = DoubleArray(m) { Double.NaN }
        for (u in 0 until m) {
            val i = idxs[u]
            val c = cands[i]
            if (c.alts.isEmpty()) continue
            val nAlts = c.alts.size
            val lps = if (needRaltLp) DoubleArray(nAlts) else null
            val clps = if (needRaltClp) DoubleArray(nAlts) else null
            val aps = if (needRaltPmi) DoubleArray(nAlts) else null
            val coses = if (needRaltCos && t.hasVecIn) DoubleArray(nAlts) { Double.NaN } else null
            val cvI = if (coses != null) cvInUnit[i] else null
            val surfLp = if (clps != null) entries[i].leftSurfChar!! else null
            for (x in 0 until nAlts) {
                val a = c.alts[x]
                val a1Idx = c.altFirstIdxs[x]
                val a2Idx = c.altSecondIdxs[x]
                if (lps != null) {
                    val a1 = memo.idOfWord(a1Idx)
                    val l1 = wordLogpVal(cPrev1, cid[i], a1)
                    val l2 = if (a.second.isEmpty()) Double.NaN else wordLogpVal(cid[i], a1, memo.idOfWord(a2Idx))
                    var s = 0.0; var cnt = 0
                    if (!l1.isNaN()) { s += l1; cnt++ }
                    if (!l2.isNaN()) { s += l2; cnt++ }
                    lps[x] = if (cnt == 0) Double.NaN else s / cnt
                }
                if (aps != null) {
                    var best = Double.NaN
                    if (a1Idx >= 0 && memo.isContentWord(a1Idx)) {
                        val p = pmi(cid[i], df[i], nDoc, a.first).first
                        if (!p.isNaN() && (best.isNaN() || p > best)) best = p
                    }
                    if (a2Idx >= 0 && memo.isContentWord(a2Idx)) {
                        val p = pmi(cid[i], df[i], nDoc, a.second).first
                        if (!p.isNaN() && (best.isNaN() || p > best)) best = p
                    }
                    aps[x] = best
                }
                if (coses != null && cvI != null) {
                    val pm = memo.pairInUnitMean(a1Idx, a2Idx)
                    if (pm != null) coses[x] = dot(cvI, pm).toDouble()
                }
                if (clps != null) {
                    clps[x] = charCtx!!.windowMeanAndSum(surfLp!!, charCtx.tailCharLps(surfLp, a1Idx, a2Idx))
                }
            }
            if (lps != null) { lpMax[u] = nanMax(lps); lpGain[u] = lpMax[u] - lps[0] }
            if (clps != null) {
                clpMax[u] = nanMax(clps)
                clpGain[u] = clpMax[u] - charCtx!!.windowMeanAndSum(surfLp!!, charCtx.tailCharLps(surfLp, c.n1Idx, c.n2Idx))
            }
            if (aps != null) { apMax[u] = nanMax(aps); apGain[u] = apMax[u] - aps[0] }
            if (coses != null) { cosMax[u] = nanMax(coses); cosGain[u] = cosMax[u] - coses[0] }
        }
        if (needRaltLp) { writeRaw(raws, idxs, "ralt.lp_max", lpMax); writeRaw(raws, idxs, "ralt.lp_gain", lpGain) }
        if (needRaltClp) { writeRaw(raws, idxs, "ralt.clp_max", clpMax); writeRaw(raws, idxs, "ralt.clp_gain", clpGain) }
        if (needRaltPmi) { writeRaw(raws, idxs, "ralt.pmi_max", apMax); writeRaw(raws, idxs, "ralt.pmi_gain", apGain) }
        if (needRaltCos && t.hasVecIn) { writeRaw(raws, idxs, "ralt.cos_max", cosMax); writeRaw(raws, idxs, "ralt.cos_gain", cosGain) }
    }

    private fun emitLrPmiPoolFeatures(
        raws: Array<DoubleArray>,
        idxs: IntArray,
        cid: IntArray,
        df: DoubleArray,
        nDoc: Double,
        lrctx: List<String>,
    ) {
        val m = idxs.size
        if (needLrN && !needLrPmi) {
            writeRaw(raws, idxs, "lr.n_words", DoubleArray(m) { lrctx.size.toDouble() })
            return
        }
        val mLen = lrctx.size
        val nWords = DoubleArray(m) { mLen.toDouble() }
        val pMax = DoubleArray(m); val p2nd = DoubleArray(m); val pPos2nd = DoubleArray(m)
        val pTop2 = DoubleArray(m); val pPosSum = DoubleArray(m)
        for (u in 0 until m) {
            val i = idxs[u]
            if (mLen == 0) {
                pMax[u] = Double.NaN; p2nd[u] = Double.NaN; pPos2nd[u] = Double.NaN
                pTop2[u] = Double.NaN; pPosSum[u] = Double.NaN
                continue
            }
            val valid = ArrayList<Double>(); val pos = ArrayList<Double>()
            for (w in lrctx) {
                val v = pmi(cid[i], df[i], nDoc, w).first
                if (!v.isNaN()) {
                    valid.add(v)
                    if (v > 0.0) pos.add(v)
                }
            }
            valid.sortDescending(); pos.sortDescending()
            pMax[u] = if (valid.size >= 1) valid[0] else Double.NaN
            p2nd[u] = if (valid.size >= 2) valid[1] else Double.NaN
            pPos2nd[u] = if (pos.size >= 2) pos[1] else 0.0
            for ((idx, v) in pos.withIndex()) {
                pPosSum[u] += v
                if (idx < 2) pTop2[u] += v
            }
        }
        writeRaw(raws, idxs, "lr.n_words", nWords)
        writeRaw(raws, idxs, "lr.pmi_max", pMax)
        writeRaw(raws, idxs, "lr.pmi_2nd", p2nd)
        writeRaw(raws, idxs, "lr.pmi_pos_2nd", pPos2nd)
        writeRaw(raws, idxs, "lr.pmi_top2_sum", pTop2)
        writeRaw(raws, idxs, "lr.pmi_pos_sum", pPosSum)
    }

    private fun emitLrCosPoolFeatures(
        raws: Array<DoubleArray>,
        idxs: IntArray,
        memo: CallMemo,
        cid: IntArray,
        cvInUnit: Array<FloatArray?>,
        lrctx: List<String>,
    ) {
        val m = idxs.size
        val pv = Array(lrctx.size) { memo.inUnitOfStr(lrctx[it]) }
        val pvIds = IntArray(lrctx.size) { memo.idOfStr(lrctx[it]) }
        val nVec = pv.count { it != null }
        val needPosSum = "lr.cos_pos_sum" in rawSlot
        val cMax = DoubleArray(m); val c2nd = DoubleArray(m); val cTop2 = DoubleArray(m); val cPosSum = DoubleArray(m)
        val posArr = if (needPosSum) DoubleArray(nVec) else DoubleArray(0)
        for (u in 0 until m) {
            val i = idxs[u]
            val cvI = cvInUnit[i]
            if (nVec == 0 || cvI == null) {
                cMax[u] = Double.NaN; c2nd[u] = Double.NaN; cTop2[u] = Double.NaN; cPosSum[u] = Double.NaN
                continue
            }
            val cidI = cid[i]
            var max1 = Double.NEGATIVE_INFINITY; var max2 = Double.NEGATIVE_INFINITY; var vCnt = 0
            var pos1 = 0.0; var pos2 = 0.0; var pCnt = 0
            for (pi in pv.indices) {
                val x = pv[pi] ?: continue
                val v = dotCached(DOT_TAG_IN_IN, cidI, pvIds[pi], cvI, x).toDouble()
                vCnt++
                if (v > max1) { max2 = max1; max1 = v } else if (v > max2) { max2 = v }
                if (v > 0.0) {
                    if (v > pos1) { pos2 = pos1; pos1 = v } else if (v > pos2) { pos2 = v }
                    if (needPosSum) posArr[pCnt] = v
                    pCnt++
                }
            }
            cMax[u] = if (vCnt >= 1) max1 else Double.NaN
            c2nd[u] = if (vCnt >= 2) max2 else Double.NaN
            cTop2[u] = pos1 + pos2
            if (needPosSum && pCnt > 0) {
                java.util.Arrays.sort(posArr, 0, pCnt)
                var ps = 0.0
                for (idx in pCnt - 1 downTo 0) ps += posArr[idx]
                cPosSum[u] = ps
            }
        }
        writeRaw(raws, idxs, "lr.cos_max", cMax)
        writeRaw(raws, idxs, "lr.cos_2nd", c2nd)
        writeRaw(raws, idxs, "lr.cos_top2_sum", cTop2)
        writeRaw(raws, idxs, "lr.cos_pos_sum", cPosSum)
    }

    private fun emitCbndRightFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        cands: List<Cand>,
        d0Len: Int,
        d0N1: String,
    ) {
        val m = idxs.size
        if (needCbnd) {
            val rightLP = DoubleArray(m); val rightRevLP = DoubleArray(m); val rightPMI = DoubleArray(m); val rightPMIZero = DoubleArray(m)
            val bothLP = DoubleArray(m); val bothPMI = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                val c = cands[i]
                val e = entries[i]
                val lLP = e.cbndLeftLp
                val lPMIZero = e.cbndLeftPmiZero
                if (c.surface.isEmpty()) {
                    rightLP[u] = Double.NaN; rightRevLP[u] = Double.NaN; rightPMI[u] = Double.NaN; rightPMIZero[u] = Double.NaN
                } else {
                    val cl = e.cbndLastCp
                    val nxtRaw = if (c.len == d0Len) d0N1 else c.n1
                    val rs = if (nxtRaw.isEmpty()) charPairStats(cl, EOS_CHAR) else charPairStats(cl, numClassCp(firstCodePoint(nxtRaw)))
                    rightLP[u] = rs[0]; rightRevLP[u] = rs[1]; rightPMI[u] = rs[2]; rightPMIZero[u] = rs[3]
                }
                bothLP[u] = lLP + rightLP[u]
                val okL = !lPMIZero.isNaN()
                val okR = !rightPMIZero[u].isNaN()
                bothPMI[u] = when {
                    okL && okR -> lPMIZero + rightPMIZero[u]
                    okL -> lPMIZero
                    okR -> rightPMIZero[u]
                    else -> Double.NaN
                }
            }
            writeRaw(raws, idxs, "cbnd.right_lp", rightLP)
            writeRaw(raws, idxs, "cbnd.right_rev_lp", rightRevLP)
            writeRaw(raws, idxs, "cbnd.right_pmi", rightPMI)
            writeRaw(raws, idxs, "cbnd.right_pmi_zero", rightPMIZero)
            writeRaw(raws, idxs, "cbnd.both_lp_sum", bothLP)
            writeRaw(raws, idxs, "cbnd.both_pmi_sum", bothPMI)
        }
        if (needMitCb) {
            val rightSppmi = DoubleArray(m); val bothSppmi = DoubleArray(m)
            for (u in 0 until m) {
                val i = idxs[u]
                val c = cands[i]
                val e = entries[i]
                if (c.surface.isEmpty()) {
                    rightSppmi[u] = Double.NaN; bothSppmi[u] = Double.NaN
                    continue
                }
                val cl = e.cbndLastCp
                val nxtRaw = if (c.len == d0Len) d0N1 else c.n1
                val rS = if (nxtRaw.isEmpty()) charSppmi(cl, EOS_CHAR) else charSppmi(cl, numClassCp(firstCodePoint(nxtRaw)))
                rightSppmi[u] = rS
                bothSppmi[u] = e.cbndLeftSppmi + rS
            }
            writeRaw(raws, idxs, "cbnd.right_sppmi", rightSppmi)
            writeRaw(raws, idxs, "cbnd.both_sppmi_sum", bothSppmi)
        }
    }

    private fun emitMitPmiRightFeatures(
        raws: Array<DoubleArray>,
        partAIdxs: IntArray,
        rctxIdxs: IntArray,
        cands: List<Cand>,
        cid: IntArray,
        df: DoubleArray,
        nDoc: Double,
        rctxs: Array<ArrayList<String>>?,
    ) {
        if (partAIdxs.isNotEmpty() && needMitRight) {
            val m = partAIdxs.size
            val rightMax = DoubleArray(m)
            for (u in 0 until m) {
                val i = partAIdxs[u]
                var anyC = false; var mx = 0.0
                val n1s = cands[i].n1; val n2s = cands[i].n2
                if (n1s.isNotEmpty() && content(n1s)) {
                    anyC = true
                    val s = pairStats(cid[i], df[i], nDoc, n1s).first
                    if (s > mx) mx = s
                }
                if (n2s.isNotEmpty() && content(n2s)) {
                    anyC = true
                    val s = pairStats(cid[i], df[i], nDoc, n2s).first
                    if (s > mx) mx = s
                }
                rightMax[u] = if (anyC) mx else Double.NaN
            }
            writeRaw(raws, partAIdxs, "right.sppmi_max", rightMax)
        }
        if (rctxIdxs.isNotEmpty() && needMitRfar && rctxs != null) {
            val m = rctxIdxs.size
            val rfarMax = DoubleArray(m); val rfarMean = DoubleArray(m); val rfarDecay = DoubleArray(m)
            for (u in 0 until m) {
                val i = rctxIdxs[u]
                val ws = rctxs[i]
                if (ws.isEmpty()) {
                    rfarMax[u] = Double.NaN; rfarMean[u] = Double.NaN; rfarDecay[u] = Double.NaN
                    continue
                }
                var mx = 0.0; var sm = 0.0; var dsm = 0.0
                for ((x, w) in ws.withIndex()) {
                    val s = pairStats(cid[i], df[i], nDoc, w).first
                    if (s > mx) mx = s
                    sm += s
                    dsm += s / sqrt((x + 1).toDouble())
                }
                rfarMax[u] = mx; rfarMean[u] = sm / ws.size; rfarDecay[u] = dsm
            }
            writeRaw(raws, rctxIdxs, "rfar.sppmi_max", rfarMax)
            writeRaw(raws, rctxIdxs, "rfar.sppmi_mean", rfarMean)
            writeRaw(raws, rctxIdxs, "rfar.sppmi_decay_sum", rfarDecay)
        }
    }

    private fun emitMitNgFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        memo: CallMemo,
        cands: List<Cand>,
        cid: IntArray,
        df: DoubleArray,
        nDoc: Double,
        cPrev1: Int,
        charCtx: CharLpContext?,
    ) {
        val t = tables
        val m = idxs.size
        val raltSppmiMax = if (needMitRaltSppmi) DoubleArray(m) else DoubleArray(0)
        val raltSppmiGain = if (needMitRaltSppmi) DoubleArray(m) else DoubleArray(0)
        val raltClpMaxFull = if (needMitRaltClp) DoubleArray(m) else DoubleArray(0)
        val raltClpGainZ = if (needMitRaltClp) DoubleArray(m) else DoubleArray(0)
        val raltWlpMax = if (needMitRaltWlp) DoubleArray(m) else DoubleArray(0)
        val raltLpMaxEos = if (needMitRaltWlp) DoubleArray(m) else DoubleArray(0)
        val raltLpGainZ = if (needMitRaltWlp) DoubleArray(m) else DoubleArray(0)
        val lpMeanS = if (needMitNgSafeN2) DoubleArray(m) else DoubleArray(0)
        val lpn1Eos = if (needMitNgSafeN1) DoubleArray(m) else DoubleArray(0)
        val lpChainEos = if (needMitNgSafeN2) DoubleArray(m) else DoubleArray(0)
        val logTriN1Eos = if (needMitNgSafeN1) DoubleArray(m) else DoubleArray(0)

        for (u in 0 until m) {
            val i = idxs[u]
            val c = cands[i]
            val ci = cid[i]
            val lpcSafe = entries[i].leftLpCSafe

            if (needMitRaltSppmi || needMitRaltClp || needMitRaltWlp) {
                val nAlts = c.alts.size
                val surfLp = if (needMitRaltClp) entries[i].leftSurfChar!! else null
                if (nAlts == 0) {
                    if (needMitRaltSppmi) { raltSppmiMax[u] = Double.NaN; raltSppmiGain[u] = 0.0 }
                    if (needMitRaltClp) {
                        raltClpMaxFull[u] = if (surfLp!!.lps.isNotEmpty()) surfLp.sum / surfLp.lps.size else FLOOR
                        raltClpGainZ[u] = 0.0
                    }
                    if (needMitRaltWlp) {
                        raltWlpMax[u] = lpcSafe
                        raltLpMaxEos[u] = wordLogpSafeVal(cPrev1, ci, t.EOS)
                        raltLpGainZ[u] = 0.0
                    }
                } else {
                    var hasAltContent = false
                    val aps = if (needMitRaltSppmi) DoubleArray(nAlts) else null
                    val cms = if (needMitRaltClp) DoubleArray(nAlts) else null
                    val wlps = if (needMitRaltWlp) DoubleArray(nAlts) else null
                    val lps = if (needMitRaltWlp) DoubleArray(nAlts) else null
                    for (idx in 0 until nAlts) {
                        val a = c.alts[idx]
                        val a1Idx = c.altFirstIdxs[idx]
                        val a2Idx = c.altSecondIdxs[idx]
                        if (aps != null) {
                            var bestS = 0.0
                            if (a1Idx >= 0 && memo.isContentWord(a1Idx)) {
                                hasAltContent = true
                                val s = pairStats(ci, df[i], nDoc, a.first).first
                                if (s > bestS) bestS = s
                            }
                            if (a2Idx >= 0 && memo.isContentWord(a2Idx)) {
                                hasAltContent = true
                                val s = pairStats(ci, df[i], nDoc, a.second).first
                                if (s > bestS) bestS = s
                            }
                            aps[idx] = bestS
                        }
                        if (cms != null) {
                            val tail = charCtx!!.tailCharLps(surfLp!!, a1Idx, a2Idx)
                            cms[idx] = if (surfLp.lps.size + tail.size > 0) charCtx.windowMeanAndSum(surfLp, tail) else FLOOR
                        }
                        if (wlps != null && lps != null) {
                            val n1 = memo.idOfWord(a1Idx)
                            val l1 = wordLogpSafeVal(cPrev1, ci, n1)
                            if (a.second.isNotEmpty()) {
                                val n2c = memo.idOfWord(a2Idx)
                                val l2 = wordLogpSafeVal(ci, n1, n2c)
                                wlps[idx] = (lpcSafe + l1 + l2) / 3.0
                                lps[idx] = (l1 + l2) / 2.0
                            } else {
                                wlps[idx] = (lpcSafe + l1) / 2.0
                                lps[idx] = l1
                            }
                        }
                    }
                    if (aps != null) {
                        if (hasAltContent) {
                            raltSppmiMax[u] = nanMax(aps)
                            raltSppmiGain[u] = raltSppmiMax[u] - aps[0]
                        } else {
                            raltSppmiMax[u] = Double.NaN
                            raltSppmiGain[u] = 0.0
                        }
                    }
                    if (cms != null) {
                        raltClpMaxFull[u] = nanMax(cms)
                        val tail0 = charCtx!!.tailCharLps(surfLp!!, c.n1Idx, c.n2Idx)
                        val total0 = surfLp.lps.size + tail0.size
                        val c0 = if (total0 > 0) charCtx.windowMeanAndSum(surfLp, tail0) else Double.NaN
                        raltClpGainZ[u] = if (total0 > 0 && !c0.isNaN() && !raltClpMaxFull[u].isNaN()) {
                            raltClpMaxFull[u] - c0
                        } else 0.0
                    }
                    if (wlps != null && lps != null) {
                        raltWlpMax[u] = nanMax(wlps)
                        raltLpMaxEos[u] = nanMax(lps)
                        raltLpGainZ[u] = raltLpMaxEos[u] - lps[0]
                    }
                }
            }

            if (needMitNgSafeN1) {
                if (c.n1.isNotEmpty()) {
                    val n1 = memo.idOfWord(c.n1Idx)
                    val l1E = wordLogpSafeVal(cPrev1, ci, n1)
                    val tri1E = lastTriCount
                    lpn1Eos[u] = l1E
                    logTriN1Eos[u] = ln1p(maxOf(tri1E, 0.0))
                    if (needMitNgSafeN2) {
                        if (c.n2.isNotEmpty()) {
                            val n2 = memo.idOfWord(c.n2Idx)
                            val lpn2 = wordLogpSafeVal(ci, n1, n2)
                            lpMeanS[u] = (lpcSafe + l1E + lpn2) / 3.0
                            lpChainEos[u] = lpMeanS[u]
                        } else {
                            val lpEos2 = wordLogpSafeVal(ci, n1, t.EOS)
                            lpMeanS[u] = (lpcSafe + l1E) / 2.0
                            lpChainEos[u] = (lpcSafe + l1E + lpEos2) / 3.0
                        }
                    }
                } else {
                    val l1E = wordLogpSafeVal(cPrev1, ci, t.EOS)
                    val tri1E = lastTriCount
                    lpn1Eos[u] = l1E
                    logTriN1Eos[u] = ln1p(maxOf(tri1E, 0.0))
                    if (needMitNgSafeN2) {
                        lpMeanS[u] = lpcSafe
                        lpChainEos[u] = (lpcSafe + l1E) / 2.0
                    }
                }
            }
        }
        if (needMitRaltSppmi) {
            writeRaw(raws, idxs, "ralt.sppmi_max", raltSppmiMax)
            writeRaw(raws, idxs, "ralt.sppmi_gain", raltSppmiGain)
        }
        if (needMitRaltClp) {
            writeRaw(raws, idxs, "ralt.clp_max_full", raltClpMaxFull)
            writeRaw(raws, idxs, "ralt.clp_gain_z", raltClpGainZ)
        }
        if (needMitRaltWlp) {
            writeRaw(raws, idxs, "ralt.wlp_max", raltWlpMax)
            writeRaw(raws, idxs, "ralt.lp_max_eos", raltLpMaxEos)
            writeRaw(raws, idxs, "ralt.lp_gain_z", raltLpGainZ)
        }
        if (needMitNgSafeN2) {
            writeRaw(raws, idxs, "ngram.lp_mean_safe", lpMeanS)
            writeRaw(raws, idxs, "ngram.lp_chain_eos", lpChainEos)
        }
        if (needMitNgSafeN1) {
            writeRaw(raws, idxs, "ngram.lp_n1_eos", lpn1Eos)
            writeRaw(raws, idxs, "ngram.log_tri_n1_eos", logTriN1Eos)
        }
    }

    private fun emitMitCngFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        cands: List<Cand>,
        charCtx: CharLpContext,
    ) {
        val m = idxs.size
        val nextFirstEos = DoubleArray(m); val nextMeanEos = DoubleArray(m)
        for (u in 0 until m) {
            val i = idxs[u]
            val c = cands[i]
            val surf = entries[i].leftSurfChar!!
            val tail = if (c.n1.isEmpty()) charCtx.eosTailLps(surf) else charCtx.tailCharLps(surf, c.n1Idx, c.n2Idx)
            if (tail.isNotEmpty()) {
                nextFirstEos[u] = tail[0]
                nextMeanEos[u] = meanOf(tail)
            } else {
                nextFirstEos[u] = FLOOR
                nextMeanEos[u] = FLOOR
            }
        }
        writeRaw(raws, idxs, "cngram.lp_next_first_eos", nextFirstEos)
        writeRaw(raws, idxs, "cngram.lp_next_mean_eos", nextMeanEos)
    }

    private fun emitMitLrpFeatures(
        raws: Array<DoubleArray>,
        idxs: IntArray,
        cid: IntArray,
        df: DoubleArray,
        nDoc: Double,
        lrWords: List<String>,
        lrW: DoubleArray,
    ) {
        val m = idxs.size
        val mLen = lrWords.size
        val spMax = DoubleArray(m); val spTop2 = DoubleArray(m); val spPosSum = DoubleArray(m)
        val spMean = DoubleArray(m); val spDecay = DoubleArray(m)
        val fpmiMean = DoubleArray(m); val fpmiMin = DoubleArray(m)
        if (mLen == 0) {
            for (u in 0 until m) {
                spMax[u] = Double.NaN; spTop2[u] = Double.NaN; spPosSum[u] = Double.NaN
                spMean[u] = Double.NaN; spDecay[u] = Double.NaN
                fpmiMean[u] = Double.NaN; fpmiMin[u] = Double.NaN
            }
        } else {
            for (u in 0 until m) {
                val i = idxs[u]
                var top1 = 0.0; var top2 = 0.0; var posSum = 0.0; var dSum = 0.0
                var fpSum = 0.0; var fpCnt = 0; var fpMin = Double.POSITIVE_INFINITY
                for ((x, w) in lrWords.withIndex()) {
                    val (s, fp, hasW) = pairStats(cid[i], df[i], nDoc, w)
                    if (s >= top1) { top2 = top1; top1 = s } else if (s > top2) { top2 = s }
                    posSum += s
                    dSum += lrW[x] * s
                    if (hasW) {
                        fpSum += fp; fpCnt++
                        if (fp < fpMin) fpMin = fp
                    }
                }
                spMax[u] = top1; spTop2[u] = top1 + top2; spPosSum[u] = posSum
                spMean[u] = posSum / mLen; spDecay[u] = dSum
                if (fpCnt > 0) {
                    fpmiMean[u] = fpSum / fpCnt; fpmiMin[u] = fpMin
                } else {
                    fpmiMean[u] = Double.NaN; fpmiMin[u] = Double.NaN
                }
            }
        }
        writeRaw(raws, idxs, "lr.sppmi_max", spMax)
        writeRaw(raws, idxs, "lr.sppmi_top2_sum", spTop2)
        writeRaw(raws, idxs, "lr.sppmi_pos_sum", spPosSum)
        writeRaw(raws, idxs, "lr.sppmi_mean", spMean)
        writeRaw(raws, idxs, "lr.sppmi_decay_sum", spDecay)
        writeRaw(raws, idxs, "lr.fpmi_mean", fpmiMean)
        writeRaw(raws, idxs, "lr.fpmi_min", fpmiMin)
    }

    private fun emitMitW2vFeatures(
        raws: Array<DoubleArray>,
        nearIdxs: IntArray,
        lrDistIdxs: IntArray,
        memo: CallMemo,
        cands: List<Cand>,
        cvInUnit: Array<FloatArray?>,
        nearLeft: List<String>,
        lrWords: List<String>,
        lrW: DoubleArray,
        doMitW2vRalt: Boolean,
        doMitW2vDist: Boolean,
        doMitW2vNear: Boolean,
    ) {
        if (doMitW2vRalt) {
            val m = nearIdxs.size
            val cosGainZ = DoubleArray(m)
            for (u in 0 until m) {
                val i = nearIdxs[u]
                val c = cands[i]
                val cvI = cvInUnit[i]
                if (cvI == null) { cosGainZ[u] = Double.NaN; continue }
                if (c.alts.size <= 1) { cosGainZ[u] = 0.0; continue }
                val acos = DoubleArray(c.alts.size) { Double.NaN }
                for (idx in c.alts.indices) {
                    val pm = memo.pairInUnitMean(c.altFirstIdxs[idx], c.altSecondIdxs[idx])
                    if (pm != null) acos[idx] = dot(cvI, pm).toDouble()
                }
                val mx = nanMax(acos)
                cosGainZ[u] = when {
                    mx.isNaN() -> 0.0
                    !acos[0].isNaN() -> mx - acos[0]
                    else -> maxOf(0.0, mx)
                }
            }
            writeRaw(raws, nearIdxs, "ralt.cos_gain_z", cosGainZ)
        }
        if (doMitW2vDist) {
            val mD = lrDistIdxs.size
            val doDistMean = needMitW2vDistMean
            val doDistDecay = needMitW2vDistDecay
            val lrVecs = ArrayList<FloatArray>()
            val lrVecW = if (doDistDecay) ArrayList<Float>() else null
            for ((x, w) in lrWords.withIndex()) {
                val r = memo.inUnitOfStr(w)
                if (r != null) {
                    lrVecs.add(r)
                    if (lrVecW != null) lrVecW.add(lrW[x].toFloat())
                }
            }
            val mMean = if (doDistMean) meanUnit(lrVecs) else null
            val mDecay = if (doDistDecay) decayUnit(lrVecs, lrVecW!!, tables.dim) else null
            val lrCosMean = if (doDistMean) DoubleArray(mD) else DoubleArray(0)
            val lrCosDecay = if (doDistDecay) DoubleArray(mD) else DoubleArray(0)
            for (u in 0 until mD) {
                val cvI = cvInUnit[lrDistIdxs[u]]
                if (doDistMean) lrCosMean[u] = if (cvI != null && mMean != null) dot(cvI, mMean).toDouble() else Double.NaN
                if (doDistDecay) lrCosDecay[u] = if (cvI != null && mDecay != null) dot(cvI, mDecay).toDouble() else Double.NaN
            }
            if (doDistMean) writeRaw(raws, lrDistIdxs, "lr.cos_mean", lrCosMean)
            if (doDistDecay) writeRaw(raws, lrDistIdxs, "lr.cos_decay_mean", lrCosDecay)
        }
        if (doMitW2vNear) {
            val mN = nearIdxs.size
            val nearLeftVecs = nearLeft.mapNotNull { memo.inUnitOfStr(it) }
            val nearBuf = ArrayList<FloatArray>(nearLeftVecs.size + 2)
            val nearMeanMemo = HashMap<Long, FloatArray?>(8)
            val lrCosNear = DoubleArray(mN)
            for (u in 0 until mN) {
                val i = nearIdxs[u]
                val cvI = cvInUnit[i]
                if (cvI == null) {
                    lrCosNear[u] = Double.NaN
                } else {
                    val n1Idx = cands[i].n1Idx
                    val n2Idx = cands[i].n2Idx
                    val pKey = (n1Idx.toLong() shl 32) or (n2Idx.toLong() and 0xFFFFFFFFL)
                    val nm = nearMeanMemo.getOrPut(pKey) {
                        nearBuf.clear()
                        nearBuf.addAll(nearLeftVecs)
                        if (n1Idx >= 0) memo.inUnitOfWord(n1Idx)?.let { nearBuf.add(it) }
                        if (n2Idx >= 0) memo.inUnitOfWord(n2Idx)?.let { nearBuf.add(it) }
                        if (nearBuf.isNotEmpty()) meanUnit(nearBuf) else null
                    }
                    lrCosNear[u] = if (nm != null) dot(cvI, nm).toDouble() else Double.NaN
                }
            }
            writeRaw(raws, nearIdxs, "lr.cos_near", lrCosNear)
        }
    }

    // ------------------------------------------------------------ cwn.* (cword.go と 1:1 対応)

    private fun emitCwordRightFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        cands: List<Cand>,
        cwnTails: Array<CwnTailInfo>,
        anyNear: Boolean,
        leftCWords: List<String>,
        prefixWords: List<String>,
    ) {
        val t = tables
        val m = idxs.size
        val leftCW = ArrayList(leftCWords)
        for (w in prefixWords) {
            val nw = JasmineConversionTables.normWord(w)
            if (isContentCword(nw)) leftCW.add(nw)
        }
        val p2 = if (leftCW.size >= 2) leftCW[leftCW.size - 2] else JasmineConversionTables.CWN_BOS_TOK
        val p1 = if (leftCW.isNotEmpty()) leftCW[leftCW.size - 1] else JasmineConversionTables.CWN_BOS_TOK
        val p2Id = t.cwnId(p2)
        val p1Id = t.cwnId(p1)
        val eosId = t.EOS
        val tot = t.cwnTotal.toDouble()

        val vLpR1Eos = DoubleArray(m); val vRGainEos = DoubleArray(m)
        val vRSppmi2Eos = DoubleArray(m); val vRSppmiReal = DoubleArray(m)
        val vBridgeSppmi3 = DoubleArray(m); val vLogBiCR1 = DoubleArray(m)
        val vChainLpMean = DoubleArray(m); val vCtxPLL = DoubleArray(m)
        val vBothSppmiSum = DoubleArray(m); val vLrDirSppmiDecay = DoubleArray(m)
        val vRaltLpMax = DoubleArray(m); val vRaltLpGain = DoubleArray(m)
        val vRaltSppmiMax = DoubleArray(m); val vRaltSppmiGain = DoubleArray(m)
        val lpCSlot = rawSlot["cwn.lp_c"] ?: -1

        val baseR1Cache = HashMap<Int, Double>()
        fun getBaseR1LP(targetId: Int): Double = baseR1Cache.getOrPut(targetId) { cwordLogp2Id(p2Id, p1Id, targetId) }
        val needCwnRalt = needCwnRaltLp || needCwnRaltSppmi

        for (u in 0 until m) {
            val orig = idxs[u]
            val c = cands[orig]
            val entry = entries[orig]
            val tail = cwnTails[orig]
            val isContent = entry.cwnIsCW
            val cidI = entry.cwnCwId
            val c1Cw = entry.cwnCwC1
            val r1EmptyI = tail.r1Empty
            val r1Id = tail.r1EosId
            val r2Id = tail.r2EosId

            val lpC = entry.cwnLeftLpC
            if (isContent) {
                val lGain = entry.cwnLeftGain
                val lpR1Eos = cwordLogp2Id(p1Id, cidI, r1Id)
                val rc123 = triBuf[0].toDouble()
                val rc12 = triBuf[1].toDouble()
                val rc23 = triBuf[2].toDouble()
                val c1R1Eos = t.cwn1Count(r1Id).toDouble()
                val rGainEos = lpR1Eos - getBaseR1LP(r1Id)
                val rSppmi2Eos = cwordSppmiFrom(rc23, c1Cw, c1R1Eos, tot)
                val bridgeSppmi3 = cwordSppmiFrom(rc123, rc12, c1R1Eos, tot)

                if (!r1EmptyI) {
                    vRSppmiReal[u] = maxOf(rSppmi2Eos, bridgeSppmi3)
                    vLogBiCR1[u] = ln1p(rc23)
                    if (needCwnR2) {
                        val lpR2 = cwordLogp2Id(cidI, r1Id, r2Id)
                        vChainLpMean[u] = (lpC + lpR1Eos + lpR2) / 3.0
                        val r2g = lpR2 - cwordLogp2Id(p1Id, r1Id, r2Id)
                        vCtxPLL[u] = lGain + rGainEos + r2g
                    }
                } else if (needCwnR2) {
                    vChainLpMean[u] = (lpC + lpR1Eos) / 2.0
                    vCtxPLL[u] = lGain + rGainEos
                }

                vLpR1Eos[u] = lpR1Eos; vRGainEos[u] = rGainEos
                vRSppmi2Eos[u] = rSppmi2Eos; vBridgeSppmi3[u] = bridgeSppmi3
                vBothSppmiSum[u] = entry.cwnLeftSppmiMax + maxOf(rSppmi2Eos, bridgeSppmi3)
            } else {
                val baseR1 = getBaseR1LP(r1Id)
                if (lpCSlot >= 0) raws[orig][lpCSlot] = baseR1
                vLpR1Eos[u] = baseR1
                if (needCwnR2) {
                    vChainLpMean[u] = if (!r1EmptyI) {
                        (baseR1 + cwordLogp2Id(p1Id, r1Id, r2Id)) / 2.0
                    } else baseR1
                }
            }

            if (needCwnLrDecay) {
                val ppCwn = phaseProfiler
                val tCwnDec0 = if (ppCwn != null) System.nanoTime() else 0L
                if (!anyNear) {
                    vLrDirSppmiDecay[u] = Double.NaN
                } else if (isContent) {
                    var sum = entry.cwnLeftDecaySum
                    val nrLen = tail.nearRLen
                    val nrArr = tail.nearRIds
                    for (idx in 0 until nrLen) {
                        val rwId = nrArr[idx]
                        val c12 = t.cwn2Count(cidI, rwId).toDouble()
                        if (c12 > 0.0) {
                            sum += cwordSppmiFrom(c12, c1Cw, t.cwn1Count(rwId).toDouble(), tot) / sqrt((idx + 1).toDouble())
                        }
                    }
                    vLrDirSppmiDecay[u] = sum
                }
                if (ppCwn != null) ppCwn.featFarOtherNs += System.nanoTime() - tCwnDec0
            }

            if (needCwnRalt) {
                val nAlts = c.alts.size
                if (nAlts == 0) {
                    if (needCwnRaltLp) {
                        vRaltLpMax[u] = if (isContent) (lpC + cwordLogp2Id(p1Id, cidI, eosId)) / 2.0 else getBaseR1LP(eosId)
                        vRaltLpGain[u] = 0.0
                    }
                    vRaltSppmiMax[u] = 0.0; vRaltSppmiGain[u] = 0.0
                } else {
                    val alps = if (needCwnRaltLp) DoubleArray(nAlts) else null
                    val aps = if (needCwnRaltSppmi && isContent) DoubleArray(nAlts) else null
                    for (idx in 0 until nAlts) {
                        val a = c.alts[idx]
                        var acw0Id = -1; var acw1Id = -1; var acwSz = 0
                        if (a.first.isNotEmpty()) {
                            val nw = JasmineConversionTables.normWord(a.first)
                            if (isContentCword(nw)) { acw0Id = t.cwnId(nw); acwSz = 1 }
                        }
                        if (a.second.isNotEmpty()) {
                            val nw = JasmineConversionTables.normWord(a.second)
                            if (isContentCword(nw)) {
                                if (acwSz == 0) { acw0Id = t.cwnId(nw); acwSz = 1 }
                                else { acw1Id = t.cwnId(nw); acwSz = 2 }
                            }
                        }
                        if (isContent) {
                            if (acwSz >= 1) {
                                val lp0 = cwordLogp2Id(p1Id, cidI, acw0Id)
                                val a123 = triBuf[0].toDouble()
                                val a12 = triBuf[1].toDouble()
                                val a23 = triBuf[2].toDouble()
                                if (aps != null) {
                                    val c1A0 = t.cwn1Count(acw0Id).toDouble()
                                    aps[idx] = maxOf(
                                        cwordSppmiFrom(a23, c1Cw, c1A0, tot),
                                        cwordSppmiFrom(a123, a12, c1A0, tot),
                                    )
                                }
                                if (alps != null) {
                                    alps[idx] = when {
                                        acwSz == 2 -> (lpC + lp0 + cwordLogp2Id(cidI, acw0Id, acw1Id)) / 3.0
                                        a.second.isEmpty() -> (lpC + lp0 + cwordLogp2Id(cidI, acw0Id, eosId)) / 3.0
                                        else -> (lpC + lp0) / 2.0
                                    }
                                }
                            } else if (alps != null) {
                                alps[idx] = if (a.second.isEmpty()) (lpC + cwordLogp2Id(p1Id, cidI, eosId)) / 2.0 else lpC
                            }
                        } else if (alps != null) {
                            alps[idx] = when {
                                acwSz == 2 -> (getBaseR1LP(acw0Id) + cwordLogp2Id(p1Id, acw0Id, acw1Id)) / 2.0
                                acwSz == 1 && a.second.isEmpty() -> (getBaseR1LP(acw0Id) + cwordLogp2Id(p1Id, acw0Id, eosId)) / 2.0
                                acwSz == 1 -> getBaseR1LP(acw0Id)
                                a.second.isEmpty() -> getBaseR1LP(eosId)
                                else -> getBaseR1LP(r1Id)
                            }
                        }
                    }
                    if (alps != null) {
                        val mxLP = nanMax(alps)
                        vRaltLpMax[u] = mxLP
                        vRaltLpGain[u] = mxLP - alps[0]
                    }
                    if (aps != null) {
                        val mxSP = nanMax(aps)
                        vRaltSppmiMax[u] = mxSP
                        vRaltSppmiGain[u] = mxSP - aps[0]
                    }
                }
            }
        }

        writeRaw(raws, idxs, "cwn.lp_r1_eos", vLpR1Eos)
        writeRaw(raws, idxs, "cwn.r_gain_eos", vRGainEos)
        writeRaw(raws, idxs, "cwn.r_sppmi2_eos", vRSppmi2Eos)
        writeRaw(raws, idxs, "cwn.r_sppmi_real", vRSppmiReal)
        writeRaw(raws, idxs, "cwn.bridge_sppmi3", vBridgeSppmi3)
        writeRaw(raws, idxs, "cwn.log_bi_cr1", vLogBiCR1)
        writeRaw(raws, idxs, "cwn.chain_lp_mean", vChainLpMean)
        writeRaw(raws, idxs, "cwn.ctx_pll", vCtxPLL)
        writeRaw(raws, idxs, "cwn.both_sppmi_sum", vBothSppmiSum)
        if (needCwnLrDecay) writeRaw(raws, idxs, "cwn.lr_dir_sppmi_decay", vLrDirSppmiDecay)
        if (needCwnRaltLp) {
            writeRaw(raws, idxs, "cwn.ralt_lp_max", vRaltLpMax)
            writeRaw(raws, idxs, "cwn.ralt_lp_gain", vRaltLpGain)
        }
        if (needCwnRaltSppmi) {
            writeRaw(raws, idxs, "cwn.ralt_sppmi_max", vRaltSppmiMax)
            writeRaw(raws, idxs, "cwn.ralt_sppmi_gain", vRaltSppmiGain)
        }
    }

    /** 候補単体の cwn.lr_dir_sppmi_decay だけ右最大 8 内容語を左部分和へ加算して 0-ULP 差分更新する。 */
    private fun updateCwnLrDecayOnly(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        cwnTails: Array<CwnTailInfo>,
        anyNear: Boolean,
    ) {
        val ppCwn = phaseProfiler
        val t0 = if (ppCwn != null) System.nanoTime() else 0L
        val t = tables
        val m = idxs.size
        val tot = t.cwnTotal.toDouble()
        val vLrDirSppmiDecay = DoubleArray(m)
        if (!anyNear) {
            for (u in 0 until m) vLrDirSppmiDecay[u] = Double.NaN
        } else {
            for (u in 0 until m) {
                val orig = idxs[u]
                val e = entries[orig]
                if (e.cwnIsCW) {
                    val cidI = e.cwnCwId
                    val c1Cw = e.cwnCwC1
                    var sum = e.cwnLeftDecaySum
                    val tl = cwnTails[orig]
                    val nrLen = tl.nearRLen
                    val nrArr = tl.nearRIds
                    for (idx in 0 until nrLen) {
                        val rwId = nrArr[idx]
                        val c12 = t.cwn2Count(cidI, rwId).toDouble()
                        if (c12 > 0.0) {
                            sum += cwordSppmiFrom(c12, c1Cw, t.cwn1Count(rwId).toDouble(), tot) / sqrt((idx + 1).toDouble())
                        }
                    }
                    vLrDirSppmiDecay[u] = sum
                }
            }
        }
        writeRaw(raws, idxs, "cwn.lr_dir_sppmi_decay", vLrDirSppmiDecay)
        if (ppCwn != null) ppCwn.featFarOtherNs += System.nanoTime() - t0
    }

    private val triBuf = LongArray(3)
    private var lastTriCount: Double = 0.0

    /** 内容語 ID 済み 3-gram stupid backoff。呼び出し直後の triBuf に [c(id2,id1,idW), c(id2,id1), c(id1,idW)] が残る。 */
    private fun cwordLogp2Id(id2: Int, id1: Int, idW: Int): Double {
        tables.cwnTriAndBiCounts(id2, id1, idW, triBuf)
        val num3 = triBuf[0].toDouble()
        val den3 = triBuf[1].toDouble()
        if (num3 > 0 && den3 > 0) return ln(minOf(num3, den3) / den3)
        val num2 = triBuf[2].toDouble()
        val den2 = tables.cwn1Count(id1).toDouble()
        if (num2 > 0 && den2 > 0) return BACKOFF + ln(minOf(num2, den2) / den2)
        val num1 = tables.cwn1Count(idW).toDouble()
        val tot = tables.cwnTotal.toDouble()
        if (num1 > 0 && tot > 0) return 2.0 * BACKOFF + ln(minOf(num1, tot) / tot)
        return FLOOR
    }

    private fun cwordSppmiFrom(c12: Double, c1: Double, c2: Double, tot: Double): Double {
        if (c12 <= 0.0 || c1 <= 0.0 || c2 <= 0.0 || tot <= 0.0) return 0.0
        val p = ln(c12 * tot / (c1 * c2))
        return if (p > 0.0) (c12 / (c12 + 2.0)) * p else 0.0
    }

    // ------------------------------------------------------------ ctype.* (ctype.go と 1:1 対応)

    private fun emitCtypeRightFeatures(
        raws: Array<DoubleArray>,
        entries: Array<CandEntry>,
        idxs: IntArray,
        cands: List<Cand>,
    ) {
        val m = idxs.size
        val rSame = DoubleArray(m); val rKK = DoubleArray(m); val rHH = DoubleArray(m); val rTaTa = DoubleArray(m); val rKH = DoubleArray(m)
        val alnumSplit = DoubleArray(m)
        for (u in 0 until m) {
            val i = idxs[u]
            val c = cands[i]
            val e = entries[i]
            val clScript = e.ctypeClScript
            val nxtFirstScript = if (c.n1.isNotEmpty()) runeScript(firstCodePoint(c.n1)) else SCRIPT_NONE
            rSame[u] = if (nxtFirstScript > SCRIPT_NONE && clScript > SCRIPT_NONE && clScript == nxtFirstScript) 1.0 else 0.0
            rKK[u] = if (clScript == SCRIPT_KANJI && nxtFirstScript == SCRIPT_KANJI) 1.0 else 0.0
            rHH[u] = if (clScript == SCRIPT_HIRA && nxtFirstScript == SCRIPT_HIRA) 1.0 else 0.0
            rTaTa[u] = if (clScript == SCRIPT_KATA && nxtFirstScript == SCRIPT_KATA) 1.0 else 0.0
            rKH[u] = if (clScript == SCRIPT_KANJI && nxtFirstScript == SCRIPT_HIRA) 1.0 else 0.0
            val rightAlnum = clScript == nxtFirstScript && (clScript == SCRIPT_LATIN || clScript == SCRIPT_DIGIT)
            alnumSplit[u] = if (e.ctypeLeftAlnum || rightAlnum) 1.0 else 0.0
        }
        writeRaw(raws, idxs, "ctype.r_same_script", rSame)
        writeRaw(raws, idxs, "ctype.r_kanji_kanji", rKK)
        writeRaw(raws, idxs, "ctype.r_hira_hira", rHH)
        writeRaw(raws, idxs, "ctype.r_kata_kata", rTaTa)
        writeRaw(raws, idxs, "ctype.r_kanji_hira", rKH)
        writeRaw(raws, idxs, "ctype.alnum_split", alnumSplit)
    }

    // ------------------------------------------------------------ w2v2.* (w2v2.go と 1:1 対応)

    private fun emitW2v2Block(
        raws: Array<DoubleArray>,
        memo: CallMemo,
        cands: List<Cand>,
        cid: IntArray,
        ctxAll: List<String>,
        nearLeft: List<String>,
        lrctx: List<String>,
        lrWords: List<String>,
        lrW: FloatArray,
        candVecs: Array<FloatArray?>,
        getCtx: (String) -> FloatArray?,
        useRaw: Boolean,
        modeOutUnit: Boolean,
        dotTag: Int,
        vecPrefix: String,
        statKey: String,
        raltKey: String,
        lrKey: String,
        leftIdxs: IntArray,
        nearIdxs: IntArray,
        rctxIdxs: IntArray,
        lrPoolIdxs: IntArray,
        lrDistIdxs: IntArray,
    ) {
        val dim = tables.dim
        fun aggMean(rows: List<FloatArray>): FloatArray? = if (useRaw) meanRaw(rows, dim) else meanUnit(rows)
        fun aggDecay(rows: List<FloatArray>, ws: List<Float>): FloatArray? = if (useRaw) decayRaw(rows, ws, dim) else decayUnit(rows, ws, dim)

        // (A-Left) left / prev
        if (leftIdxs.isNotEmpty()) {
            val mL = leftIdxs.size
            val needLeftMean = "$vecPrefix.${statKey}_mean" in rawSlot
            val needLeftMax = "$vecPrefix.${statKey}_max" in rawSlot
            val needLeft = needLeftMean || needLeftMax
            val needPrev = "$vecPrefix.${statKey}_prev" in rawSlot
            if (needLeft || needPrev) {
                val xv: List<FloatArray>
                val xvIds: IntArray
                if (needLeft) {
                    val lst = ArrayList<FloatArray>(ctxAll.size)
                    val idTmp = IntArray(ctxAll.size)
                    var cnt = 0
                    for (w in ctxAll) {
                        val v = getCtx(w) ?: continue
                        lst.add(v)
                        idTmp[cnt++] = memo.idOfStr(w)
                    }
                    xv = lst
                    xvIds = idTmp
                } else {
                    xv = emptyList()
                    xvIds = EMPTY_INT_ARRAY
                }
                val mLeft = if (needLeftMean) aggMean(xv) else null
                val pm = if (needPrev && nearLeft.isNotEmpty()) aggMean(nearLeft.mapNotNull { getCtx(it) }) else null
                val cmean = if (needLeftMean) DoubleArray(mL) { Double.NaN } else DoubleArray(0)
                val cmax = if (needLeftMax) DoubleArray(mL) { Double.NaN } else DoubleArray(0)
                val cprev = if (needPrev) DoubleArray(mL) { Double.NaN } else DoubleArray(0)
                for (u in 0 until mL) {
                    val i = leftIdxs[u]
                    val cv = candVecs[i] ?: continue
                    val cidI = cid[i]
                    if (xv.isNotEmpty()) {
                        if (mLeft != null) cmean[u] = dot(cv, mLeft).toDouble()
                        if (needLeftMax) {
                            var best = Float.NEGATIVE_INFINITY
                            for (xi in xv.indices) best = maxOf(best, dotCached(dotTag, cidI, xvIds[xi], cv, xv[xi]))
                            cmax[u] = best.toDouble()
                        }
                    }
                    if (pm != null) cprev[u] = dot(cv, pm).toDouble()
                }
                if (needLeftMean) writeRaw(raws, leftIdxs, "$vecPrefix.${statKey}_mean", cmean)
                if (needLeftMax) writeRaw(raws, leftIdxs, "$vecPrefix.${statKey}_max", cmax)
                if (needPrev) writeRaw(raws, leftIdxs, "$vecPrefix.${statKey}_prev", cprev)
            }
        }

        // (A-Near) next / ralt / lr_near
        if (nearIdxs.isNotEmpty()) {
            val mN = nearIdxs.size
            val needNext = "$vecPrefix.${statKey}_next" in rawSlot
            if (needNext) {
                val cnext = DoubleArray(mN) { Double.NaN }
                for (u in 0 until mN) {
                    val i = nearIdxs[u]
                    val cv = candVecs[i] ?: continue
                    val nm = if (modeOutUnit) {
                        memo.pairOutUnitMean(cands[i].n1Idx, cands[i].n2Idx)
                    } else {
                        memo.pairOutRawMean(cands[i].n1Idx, cands[i].n2Idx)
                    }
                    if (nm != null) cnext[u] = dot(cv, nm).toDouble()
                }
                writeRaw(raws, nearIdxs, "$vecPrefix.${statKey}_next", cnext)
            }

            // (B) ralt.* 3 列
            val needB = ("ralt.${raltKey}_max" in rawSlot) || ("ralt.${raltKey}_gain_z" in rawSlot)
            if (needB) {
                val raltMax = DoubleArray(mN); val raltGainZ = DoubleArray(mN)
                for (u in 0 until mN) {
                    val i = nearIdxs[u]
                    val cv = candVecs[i]
                    if (cv == null) { raltMax[u] = Double.NaN; raltGainZ[u] = Double.NaN; continue }
                    val c = cands[i]
                    if (c.alts.isEmpty()) { raltMax[u] = Double.NaN; raltGainZ[u] = 0.0; continue }
                    val scores = DoubleArray(c.alts.size) { Double.NaN }
                    for (idx in c.alts.indices) {
                        val pm = if (modeOutUnit) {
                            memo.pairOutUnitMean(c.altFirstIdxs[idx], c.altSecondIdxs[idx])
                        } else {
                            memo.pairOutRawMean(c.altFirstIdxs[idx], c.altSecondIdxs[idx])
                        }
                        if (pm != null) scores[idx] = dot(cv, pm).toDouble()
                    }
                    val mx = nanMax(scores)
                    raltMax[u] = mx
                    raltGainZ[u] = when {
                        c.alts.size <= 1 || mx.isNaN() -> 0.0
                        !scores[0].isNaN() -> mx - scores[0]
                        else -> maxOf(0.0, mx)
                    }
                }
                writeRaw(raws, nearIdxs, "ralt.${raltKey}_max", raltMax)
                writeRaw(raws, nearIdxs, "ralt.${raltKey}_gain_z", raltGainZ)
            }

            // (C-Near) lr.*_near
            if ("lr.${lrKey}_near" in rawSlot) {
                val nearLeftVecs = nearLeft.mapNotNull { getCtx(it) }
                val nearBuf = ArrayList<FloatArray>(nearLeftVecs.size + 2)
                val nearMeanMemo = HashMap<Long, FloatArray?>(8)
                val lrNear = DoubleArray(mN)
                for (u in 0 until mN) {
                    val i = nearIdxs[u]
                    val cv = candVecs[i]
                    if (cv == null) {
                        lrNear[u] = Double.NaN
                    } else {
                        val n1Idx = cands[i].n1Idx
                        val n2Idx = cands[i].n2Idx
                        val pKey = (n1Idx.toLong() shl 32) or (n2Idx.toLong() and 0xFFFFFFFFL)
                        val nm = nearMeanMemo.getOrPut(pKey) {
                            nearBuf.clear()
                            nearBuf.addAll(nearLeftVecs)
                            if (n1Idx >= 0) (if (modeOutUnit) memo.outUnitOfWord(n1Idx) else memo.outRawOfWord(n1Idx))?.let { nearBuf.add(it) }
                            if (n2Idx >= 0) (if (modeOutUnit) memo.outUnitOfWord(n2Idx) else memo.outRawOfWord(n2Idx))?.let { nearBuf.add(it) }
                            if (nearBuf.isNotEmpty()) aggMean(nearBuf) else null
                        }
                        lrNear[u] = if (nm != null) dot(cv, nm).toDouble() else Double.NaN
                    }
                }
                writeRaw(raws, nearIdxs, "lr.${lrKey}_near", lrNear)
            }
        }

        // (A-Right) rcos / rdot
        if (rctxIdxs.isNotEmpty()) {
            val needRightMean = "$vecPrefix.r${statKey}_mean" in rawSlot
            val needRightMax = "$vecPrefix.r${statKey}_max" in rawSlot
            if (needRightMean || needRightMax) {
                val ppW = phaseProfiler
                val tWr0 = if (ppW != null) System.nanoTime() else 0L
                val mR = rctxIdxs.size
                val rmean = if (needRightMean) DoubleArray(mR) { Double.NaN } else DoubleArray(0)
                val rmax = if (needRightMax) DoubleArray(mR) { Double.NaN } else DoubleArray(0)
                for (u in 0 until mR) {
                    val i = rctxIdxs[u]
                    val cv = candVecs[i] ?: continue
                    val cidI = cid[i]
                    val n1Idx = cands[i].n1Idx
                    if (needRightMean) {
                        val rm = if (modeOutUnit) memo.rvOutUnitMean(n1Idx) else memo.rvOutRawMean(n1Idx)
                        if (rm != null) rmean[u] = dot(cv, rm).toDouble()
                    }
                    if (needRightMax) {
                        val rIdxs = memo.rctxWordIdxsFrom(n1Idx)
                        var best = Float.NEGATIVE_INFINITY
                        var anyR = false
                        for (wIdx in rIdxs) {
                            val x = if (modeOutUnit) memo.outUnitOfWord(wIdx) else memo.outRawOfWord(wIdx)
                            if (x != null) {
                                anyR = true
                                best = maxOf(best, dotCached(dotTag, cidI, memo.idOfWord(wIdx), cv, x))
                            }
                        }
                        if (anyR) rmax[u] = best.toDouble()
                    }
                }
                if (needRightMean) writeRaw(raws, rctxIdxs, "$vecPrefix.r${statKey}_mean", rmean)
                if (needRightMax) writeRaw(raws, rctxIdxs, "$vecPrefix.r${statKey}_max", rmax)
                if (ppW != null) ppW.featFarW2vNs += System.nanoTime() - tWr0
            }
        }

        // (C-Pool) lr.* max / top2 / pos_sum
        if (lrPoolIdxs.isNotEmpty()) {
            val needCPosSum = "lr.${lrKey}_pos_sum" in rawSlot
            val needCPool = ("lr.${lrKey}_max" in rawSlot) || ("lr.${lrKey}_top2_sum" in rawSlot) || needCPosSum
            if (needCPool) {
                val ppW = phaseProfiler
                val tCp0 = if (ppW != null) System.nanoTime() else 0L
                val mP = lrPoolIdxs.size
                val lrPoolV = Array(lrctx.size) { getCtx(lrctx[it]) }
                val lrPoolIds = IntArray(lrctx.size) { memo.idOfStr(lrctx[it]) }
                val nVec = lrPoolV.count { it != null }
                val lrMax = DoubleArray(mP); val lrTop2 = DoubleArray(mP); val lrPosSum = DoubleArray(mP)
                val posArr = if (needCPosSum) DoubleArray(nVec) else DoubleArray(0)
                for (u in 0 until mP) {
                    val i = lrPoolIdxs[u]
                    val cv = candVecs[i]
                    if (nVec == 0 || cv == null) {
                        lrMax[u] = Double.NaN; lrTop2[u] = Double.NaN; lrPosSum[u] = Double.NaN
                        continue
                    }
                    val cidI = cid[i]
                    var max1 = Double.NEGATIVE_INFINITY; var vCnt = 0
                    var pos1 = 0.0; var pos2 = 0.0; var pCnt = 0
                    for (pi in lrPoolV.indices) {
                        val x = lrPoolV[pi] ?: continue
                        val v = dotCached(dotTag, cidI, lrPoolIds[pi], cv, x).toDouble()
                        vCnt++
                        if (v > max1) max1 = v
                        if (v > 0.0) {
                            if (v > pos1) { pos2 = pos1; pos1 = v } else if (v > pos2) { pos2 = v }
                            if (needCPosSum) posArr[pCnt] = v
                            pCnt++
                        }
                    }
                    lrMax[u] = if (vCnt >= 1) max1 else Double.NaN
                    lrTop2[u] = pos1 + pos2
                    if (needCPosSum && pCnt > 0) {
                        java.util.Arrays.sort(posArr, 0, pCnt)
                        var ps = 0.0
                        for (idx in pCnt - 1 downTo 0) ps += posArr[idx]
                        lrPosSum[u] = ps
                    }
                }
                writeRaw(raws, lrPoolIdxs, "lr.${lrKey}_max", lrMax)
                writeRaw(raws, lrPoolIdxs, "lr.${lrKey}_top2_sum", lrTop2)
                writeRaw(raws, lrPoolIdxs, "lr.${lrKey}_pos_sum", lrPosSum)
                if (ppW != null) ppW.featFarW2vNs += System.nanoTime() - tCp0
            }
        }

        // (C-Dist) lr.* mean / decay_mean
        if (lrDistIdxs.isNotEmpty()) {
            val needCDistMean = "lr.${lrKey}_mean" in rawSlot
            val needCDistDecay = "lr.${lrKey}_decay_mean" in rawSlot
            if (needCDistMean || needCDistDecay) {
                val ppW = phaseProfiler
                val tCd0 = if (ppW != null) System.nanoTime() else 0L
                val mD = lrDistIdxs.size
                val lrVecs = ArrayList<FloatArray>()
                val lrVecW = if (needCDistDecay) ArrayList<Float>() else null
                for ((x, w) in lrWords.withIndex()) {
                    val r = getCtx(w)
                    if (r != null) {
                        lrVecs.add(r)
                        if (lrVecW != null) lrVecW.add(lrW[x])
                    }
                }
                val mMean = if (needCDistMean) aggMean(lrVecs) else null
                val mDecay = if (needCDistDecay) aggDecay(lrVecs, lrVecW!!) else null
                val lrMean = if (needCDistMean) DoubleArray(mD) else DoubleArray(0)
                val lrDecay = if (needCDistDecay) DoubleArray(mD) else DoubleArray(0)
                for (u in 0 until mD) {
                    val cv = candVecs[lrDistIdxs[u]]
                    if (needCDistMean) lrMean[u] = if (cv != null && mMean != null) dot(cv, mMean).toDouble() else Double.NaN
                    if (needCDistDecay) lrDecay[u] = if (cv != null && mDecay != null) dot(cv, mDecay).toDouble() else Double.NaN
                }
                if (needCDistMean) writeRaw(raws, lrDistIdxs, "lr.${lrKey}_mean", lrMean)
                if (needCDistDecay) writeRaw(raws, lrDistIdxs, "lr.${lrKey}_decay_mean", lrDecay)
                if (ppW != null) ppW.featFarW2vNs += System.nanoTime() - tCd0
            }
        }
    }

    // ------------------------------------------------------------ 共通ヘルパ

    private fun buildLrCtx(ctx: List<String>, prefixCtx: List<String>, d0Cand: Cand): List<String> {
        val lctx = ArrayList(ctx)
        for (w in prefixCtx) if (w !in lctx) lctx.add(w)
        val lTrim = if (lctx.size > MAX_CONTEXT) lctx.subList(lctx.size - MAX_CONTEXT, lctx.size) else lctx
        val rctxD0 = ArrayList<String>()
        for (w in d0Cand.rest) {
            if (content(w) && w !in rctxD0) {
                rctxD0.add(w)
                if (rctxD0.size == MAX_CONTEXT) break
            }
        }
        val out = ArrayList(lTrim)
        for (w in rctxD0) if (w !in out) out.add(w)
        return out
    }

    private fun buildLrDistPool(ctx: List<String>, prefixCtx: List<String>, d0Cand: Cand): Pair<List<String>, DoubleArray> {
        val leftAll = ArrayList<String>(ctx.size + prefixCtx.size).apply { addAll(ctx); addAll(prefixCtx) }
        val distMap = HashMap<String, Int>()
        val lrWords = ArrayList<String>()
        var lCnt = 0
        for (i in leftAll.size - 1 downTo 0) {
            val w = leftAll[i]
            if (w in distMap) continue
            lCnt++
            distMap[w] = lCnt
            lrWords.add(w)
            if (lCnt == MAX_CONTEXT) break
        }
        val seenR = HashSet<String>()
        var rCnt = 0
        for (w in d0Cand.rest) {
            if (!content(w) || !seenR.add(w)) continue
            rCnt++
            val oldD = distMap[w]
            if (oldD != null) {
                if (rCnt < oldD) distMap[w] = rCnt
                continue
            }
            distMap[w] = rCnt
            lrWords.add(w)
            if (rCnt == MAX_CONTEXT) break
        }
        val weights = DoubleArray(lrWords.size) { x -> 1.0 / sqrt(distMap.getValue(lrWords[x]).toDouble()) }
        return lrWords to weights
    }

    private fun pmi(ci: Int, dfc: Double, nDoc: Double, w: String): Pair<Double, Double> {
        val a = tables.id(w)
        val nn = tables.pair(ci, a).toDouble()
        val dA = if (a >= 0) tables.df(a).toDouble() else 0.0
        return (if (nn > 0 && dfc > 0 && dA > 0) ln(nn * nDoc / (dfc * dA)) else Double.NaN) to nn
    }

    private fun pairStats(ci: Int, dfc: Double, nDoc: Double, w: String): Triple<Double, Double, Boolean> {
        val a = tables.id(w)
        val nn = tables.pair(ci, a).toDouble()
        val dA = if (a >= 0) tables.df(a).toDouble() else 0.0
        var sppmi = 0.0
        if (nn > 0 && dfc > 0 && dA > 0) {
            val p = ln(nn * nDoc / (dfc * dA))
            if (p > 0) sppmi = (nn / (nn + 2.0)) * p
        }
        if (dfc <= 0 || dA <= 0 || (ci >= 0 && ci == a)) return Triple(sppmi, Double.NaN, false)
        val e = dfc * dA / nDoc
        val fpmi = when {
            nn > 0 && nn > e -> (nn / (nn + 2.0)) * ln(nn / e)
            e > 0.5 -> minOf(0.0, maxOf(-6.0, ln((nn + 0.5) / e)))
            else -> 0.0
        }
        return Triple(sppmi, fpmi, true)
    }

    /** 語 ID ペアの 256 次元内積ダイレクトマップキャッシュ (0-ULP 完全一致、ゼロアロケーション)。 */
    private fun dotCached(tag: Int, idA: Int, idB: Int, a: FloatArray, b: FloatArray): Float {
        if (!decisionCacheEnabled || idA < 0 || idB < 0) return dot(a, b)
        val kA: Int
        val kB: Int
        if ((tag == DOT_TAG_IN_IN || tag == DOT_TAG_OUT_OUT) && idA > idB) {
            kA = idB; kB = idA
        } else {
            kA = idA; kB = idB
        }
        val key = ((tag + 1).toLong() shl 42) or (kA.toLong() shl 21) or kB.toLong()
        val slot = mixHash64(key) and DOT_CACHE_MASK
        if (dotCacheKeys[slot] == key) return dotCacheVals[slot]
        val v = dot(a, b)
        dotCacheKeys[slot] = key
        dotCacheVals[slot] = v
        return v
    }

    /** stupid backoff の log P(w | a, b)。3-gram 数えは lastTriCount に格納する (ゼロアロケーション)。 */
    private fun wordLogpVal(a: Int, b: Int, w: Int): Double {
        if (w < 0 || a < 0 || b < 0) {
            lastTriCount = 0.0
            return Double.NaN
        }
        tables.wordTriAndBiCounts(a, b, w, triBuf)
        val num0 = triBuf[0].toDouble()
        lastTriCount = num0
        val den0 = triBuf[1].toDouble()
        if (num0 > 0 && den0 > 0) return ln(minOf(num0, den0) / den0)
        val num1 = triBuf[2].toDouble()
        val den1 = wordUniCount(b)
        if (num1 > 0 && den1 > 0) return BACKOFF + ln(minOf(num1, den1) / den1)
        val num2 = wordUniCount(w)
        val den2 = tables.tokens.toDouble()
        if (num2 > 0 && den2 > 0) return 2.0 * BACKOFF + ln(minOf(num2, den2) / den2)
        return FLOOR
    }

    /** OOV 文脈語・OOV 候補語でも NaN にせず安全側下限で返す stupid backoff (ゼロアロケーション)。 */
    private fun wordLogpSafeVal(a: Int, b: Int, w: Int): Double {
        if (w < 0) {
            lastTriCount = 0.0
            return 2.0 * BACKOFF + FLOOR
        }
        var lp = 2.0 * BACKOFF + FLOOR
        tables.wordTriAndBiCounts(a, b, w, triBuf)
        val top = if (a >= 0 && b >= 0) triBuf[0].toDouble() else 0.0
        lastTriCount = top
        if (a >= 0 && b >= 0) {
            val den0 = triBuf[1].toDouble()
            if (top > 0 && den0 > 0) return ln(minOf(top, den0) / den0)
        }
        if (b >= 0) {
            val num1 = triBuf[2].toDouble()
            val den1 = wordUniCount(b)
            if (num1 > 0 && den1 > 0) return BACKOFF + ln(minOf(num1, den1) / den1)
        }
        val num2 = wordUniCount(w)
        val den2 = tables.tokens.toDouble()
        if (num2 > 0 && den2 > 0) lp = 2.0 * BACKOFF + ln(minOf(num2, den2) / den2)
        return lp
    }

    private fun wordUniCount(id: Int): Double {
        val t = tables
        return when {
            id == t.BOS || id == t.EOS -> t.N.toDouble()
            id in 0 until t.V -> t.uni(id).toDouble()
            else -> 0.0
        }
    }

    private fun charCountCp(cp1: Int): Double {
        val id1 = tables.charId(cp1)
        return if (id1 < 0) 0.0 else tables.charCount1(id1).toDouble()
    }

    private fun charCountCp2(cp1: Int, cp2: Int): Double {
        val id1 = tables.charId(cp1); val id2 = tables.charId(cp2)
        return if (id1 < 0 || id2 < 0) 0.0 else tables.charCount2(id1, id2).toDouble()
    }

    private fun charPairStats(c1: Int, c2: Int): DoubleArray {
        val charT = tables.charTotal.toDouble()
        val n12 = charCountCp2(c1, c2)
        val n1 = charCountCp(c1)
        val n2 = charCountCp(c2)
        val lp = when {
            n12 > 0 && n1 > 0 -> ln(minOf(n12, n1) / n1)
            c2 != EOS_CHAR && n2 > 0 && charT > 0 -> BACKOFF + ln(minOf(n2, charT) / charT)
            else -> FLOOR
        }
        val revLP = when {
            n12 > 0 && n2 > 0 -> ln(minOf(n12, n2) / n2)
            c1 != BOS_CHAR && n1 > 0 && charT > 0 -> BACKOFF + ln(minOf(n1, charT) / charT)
            else -> FLOOR
        }
        val pmi: Double
        val pmiZero: Double
        if (c1 != BOS_CHAR && c2 != EOS_CHAR && n1 > 0 && n2 > 0 && charT > 0) {
            if (n12 > 0) {
                pmi = ln(n12 * charT / (n1 * n2))
                pmiZero = pmi
            } else {
                pmi = Double.NaN
                pmiZero = 0.0
            }
        } else {
            pmi = Double.NaN
            pmiZero = Double.NaN
        }
        return doubleArrayOf(lp, revLP, pmi, pmiZero)
    }

    private fun charSppmi(c1: Int, c2: Int): Double {
        val charT = tables.charTotal.toDouble()
        val n12 = charCountCp2(c1, c2)
        val n1 = charCountCp(c1)
        val n2 = charCountCp(c2)
        if (n12 > 0 && n1 > 0 && n2 > 0 && charT > 0) {
            val p = ln(n12 * charT / (n1 * n2))
            if (p > 0) return (n12 / (n12 + 2.0)) * p
        }
        return 0.0
    }

    private fun surfaceToCharIds(s: String): IntArray {
        val len = s.length
        if (len == 0) return EMPTY_INT_ARRAY
        val cnt = s.codePointCount(0, len)
        val out = IntArray(cnt)
        var idx = 0
        var k = 0
        while (idx < len) {
            val cp = s.codePointAt(idx)
            idx += Character.charCount(cp)
            out[k++] = tables.charId(numClassCp(cp))
        }
        return out
    }

    /** leftText + prefixWords の末尾から最大 CHAR_N - 1 (= 3) 文字だけ逆走査して charId 配列を構築する (文字列結合ゼロ)。 */
    private fun buildCharCtxIdsFast(leftText: String, prefixWords: List<String>): IntArray {
        val maxCtx = CHAR_N - 1
        val rev = IntArray(maxCtx)
        var count = 0
        for (pi in prefixWords.size - 1 downTo 0) {
            val w = prefixWords[pi]
            var idx = w.length
            while (idx > 0 && count < maxCtx) {
                val cp = w.codePointBefore(idx)
                idx -= Character.charCount(cp)
                rev[count++] = tables.charId(numClassCp(cp))
            }
            if (count == maxCtx) break
        }
        if (count < maxCtx) {
            var idx = leftText.length
            while (idx > 0 && count < maxCtx) {
                val cp = leftText.codePointBefore(idx)
                idx -= Character.charCount(cp)
                rev[count++] = tables.charId(numClassCp(cp))
            }
        }
        if (count < maxCtx) {
            val out = IntArray(1 + count)
            out[0] = tables.charId(BOS_CHAR)
            for (i in 0 until count) out[1 + i] = rev[count - 1 - i]
            return out
        }
        val out = IntArray(maxCtx)
        for (i in 0 until maxCtx) out[i] = rev[maxCtx - 1 - i]
        return out
    }

    private fun concatTailCtx(ctxIds: IntArray, addIds: IntArray): IntArray {
        val maxCtx = CHAR_N - 1
        val total = ctxIds.size + addIds.size
        val keep = minOf(maxCtx, total)
        val out = IntArray(keep)
        val start = total - keep
        for (i in 0 until keep) {
            val p = start + i
            out[i] = if (p < ctxIds.size) ctxIds[p] else addIds[p - ctxIds.size]
        }
        return out
    }

    private fun packTailCtx(ctx: IntArray): Long {
        var key = ctx.size.toLong() shl 54
        if (ctx.isNotEmpty()) key = key or (((ctx[0] + 1).toLong() and 0x3FFFFL) shl 36)
        if (ctx.size >= 2) key = key or (((ctx[1] + 1).toLong() and 0x3FFFFL) shl 18)
        if (ctx.size >= 3) key = key or ((ctx[2] + 1).toLong() and 0x3FFFFL)
        return key
    }

    /** 変換済み charId 配列 (ctxIds + ids1 + ids2) に対する 1 文字ごとの log P (文字 4-gram、stupid backoff)。 */
    private fun charLogpIds(ctxIds: IntArray, ids1: IntArray, ids2: IntArray): DoubleArray {
        val n1 = ids1.size
        val n2 = ids2.size
        val bodyLen = n1 + n2
        if (bodyLen == 0) return EMPTY_DOUBLE_ARRAY
        val ctxLen = ctxIds.size
        val ids = IntArray(ctxLen + bodyLen)
        if (ctxLen > 0) System.arraycopy(ctxIds, 0, ids, 0, ctxLen)
        if (n1 > 0) System.arraycopy(ids1, 0, ids, ctxLen, n1)
        if (n2 > 0) System.arraycopy(ids2, 0, ids, ctxLen + n1, n2)
        val win = tables.newCharWindow(ids)
        val charT = tables.charTotal.toDouble()
        return DoubleArray(bodyLen) { i ->
            val end = ctxLen + i
            var lp = FLOOR
            for (n in CHAR_N downTo 1) {
                val s = end - n + 1
                if (s < 0) continue
                val num = win.count(s, end + 1).toDouble()
                if (num > 0.0) {
                    val den = if (n > 1) win.count(s, end).toDouble() else charT
                    if (den > 0.0) {
                        lp = (CHAR_N - n) * BACKOFF + ln(minOf(num, den) / den)
                        break
                    }
                }
            }
            lp
        }
    }

    companion object {
        const val MAX_CANDIDATES = 20
        const val MAX_CONTEXT = 32
        const val SEG_MAX_LEN = 16
        const val CWORD_SEG_MAX_LEN = 32
        const val RIGHT_ALTERNATIVES = 5
        const val TAU = 0.0
        private const val DP_POS_ID_LIMIT = 8192
        private const val MAX_DECISION_CACHE_ENTRIES = 128
        private const val MAX_CANDS_PER_POS = 64
        /** 候補キャッシュの総エントリ上限 (5GB モデルで約 2.8MB 上限、300 列/1000 木でも約 6MB 上限に抑制)。 */
        private const val MAX_TOTAL_CAND_ENTRIES = 1024
        private const val DOT_CACHE_SIZE = 32768
        private const val DOT_CACHE_MASK = DOT_CACHE_SIZE - 1
        private const val DOT_TAG_IN_IN = 0
        private const val DOT_TAG_IN_OUT = 1
        private const val DOT_TAG_INRAW_OUTRAW = 2
        private const val DOT_TAG_OUT_OUT = 3
        private const val UNINIT_ID = -2

        private fun mixHash64(k: Long): Int {
            val h = (k xor (k ushr 32)) * -0x61c8864680b583ebL
            return (h xor (h ushr 32)).toInt()
        }

        /** Level 2 キャッシュ（Part A + cwnR12 不変時）に変化し得る Part B（遠方文脈依存）特徴量かどうか。 */
        private fun isPartBFeature(name: String): Boolean {
            if (name.startsWith("rfar.")) return true
            if (name == "cwn.lr_dir_sppmi_decay" || name == "cwn.d_lr_dir_sppmi_decay") return true
            if (name.startsWith("lr.")) return !name.endsWith("_near")
            if (".rcos_" in name || ".d_rcos_" in name || ".rdot_" in name || ".d_rdot_" in name) return true
            return false
        }
        private val EMPTY_INT_ARRAY = IntArray(0)
        private val EMPTY_DOUBLE_ARRAY = DoubleArray(0)
        private val EMPTY_STR_ARRAYLIST = ArrayList<String>(0)
        private val EMPTY_ALTS_ENTRY = AltsEntry(emptyList(), EMPTY_INT_ARRAY, EMPTY_INT_ARRAY)
        private const val CHAR_N = 4
        private const val BOS_CHAR = 0x02
        private const val EOS_CHAR = 0x03
        private val BACKOFF = ln(0.4)
        private val FLOOR = ln(1e-10)

        private const val SCRIPT_NONE = 0
        private const val SCRIPT_KANJI = 1
        private const val SCRIPT_HIRA = 2
        private const val SCRIPT_KATA = 3
        private const val SCRIPT_LATIN = 4
        private const val SCRIPT_DIGIT = 5
        private const val SCRIPT_SYM = 6

        /** 従来 V2 (98 列) の定義 (後方互換用に維持)。 */
        val FEATURE_NAMES = listOf(
            "mozc.la_gap", "mozc.read_len", "mozc.surf_len",
            "mozc.same_span", "mozc.region_start", "mozc.n_cands", "mozc.n_left", "mozc.kanji", "mozc.kata", "mozc.hira",
            "local.log_uni", "local.log_df", "local.bi_prev", "local.bi_next", "local.d_log_uni", "local.d_log_df", "local.d_bi_prev", "local.d_bi_next",
            "cooc.pmi_max", "cooc.pmi_mean", "cooc.pmi_max_n2", "cooc.n_pairs", "cooc.log_n_max", "cooc.d_pmi_max", "cooc.d_pmi_mean", "cooc.d_pmi_max_n2", "cooc.d_n_pairs", "cooc.d_log_n_max",
            "lnear.pmi_max", "lnear.n_pairs", "lnear.d_pmi_max", "lnear.d_n_pairs",
            "right.pmi_max", "right.n_pairs", "right.d_pmi_max", "right.d_n_pairs",
            "vec_w2v.cos_mean", "vec_w2v.cos_max", "vec_w2v.rcos_mean", "vec_w2v.rcos_max", "vec_w2v.cos_prev", "vec_w2v.cos_next",
            "vec_w2v.d_cos_mean", "vec_w2v.d_cos_max", "vec_w2v.d_rcos_mean", "vec_w2v.d_rcos_max", "vec_w2v.d_cos_prev", "vec_w2v.d_cos_next",
            "ngram.lp_c", "ngram.lp_n1", "ngram.lp_n2", "ngram.lp_mean", "ngram.d_lp_mean", "ngram.lp_c_minus_d0",
            "ngram.d_lp_n1", "ngram.d_lp_n2", "ngram.log_tri_c", "ngram.log_tri_n1", "ngram.log_tri_n2",
            "ngram.d_log_tri_c", "ngram.d_log_tri_n1", "ngram.d_log_tri_n2", "ngram.n_terms",
            "cngram.lp_first", "cngram.lp_word_mean", "cngram.lp_next_first", "cngram.lp_next_mean", "cngram.lp_window_mean", "cngram.lp_window_sum",
            "cngram.d_lp_first", "cngram.d_lp_word_mean", "cngram.d_lp_next_first", "cngram.d_lp_next_mean", "cngram.d_lp_window_mean", "cngram.d_lp_window_sum",
            "rfar.pmi_max", "rfar.pmi_mean", "rfar.pmi_max_n2", "rfar.n_pairs", "rfar.log_n_max", "rfar.n_words",
            "rfar.d_pmi_max", "rfar.d_pmi_mean", "rfar.d_pmi_max_n2", "rfar.d_n_pairs", "rfar.d_log_n_max",
            "ralt.lp_max", "ralt.clp_max", "ralt.pmi_max", "ralt.d_lp_max", "ralt.d_clp_max", "ralt.d_pmi_max",
            "ralt.lp_gain", "ralt.clp_gain", "ralt.pmi_gain", "ralt.cos_max", "ralt.d_cos_max", "ralt.cos_gain",
        )
        val N_FEATURES = FEATURE_NAMES.size

        private val COOC_BASE_COLS = setOf(
            "cooc.pmi_max", "cooc.pmi_mean", "cooc.pmi_max_n2", "cooc.n_pairs", "cooc.log_n_max",
            "cooc.d_pmi_max", "cooc.d_pmi_mean", "cooc.d_pmi_max_n2", "cooc.d_n_pairs", "cooc.d_log_n_max",
        )
        private val LNEAR_BASE_COLS = setOf("lnear.pmi_max", "lnear.n_pairs", "lnear.d_pmi_max", "lnear.d_n_pairs")
        private val RIGHT_BASE_COLS = setOf("right.pmi_max", "right.n_pairs", "right.d_pmi_max", "right.d_n_pairs")
        private val NGRAM_BASE_COLS = setOf(
            "ngram.lp_c", "ngram.lp_n1", "ngram.lp_n2", "ngram.lp_mean", "ngram.d_lp_mean", "ngram.lp_c_minus_d0",
            "ngram.d_lp_n1", "ngram.d_lp_n2", "ngram.log_tri_c", "ngram.log_tri_n1", "ngram.log_tri_n2",
            "ngram.d_log_tri_c", "ngram.d_log_tri_n1", "ngram.d_log_tri_n2", "ngram.n_terms",
        )
        private val CNGRAM_BASE_COLS = setOf(
            "cngram.lp_first", "cngram.lp_word_mean", "cngram.lp_next_first", "cngram.lp_next_mean", "cngram.lp_window_mean", "cngram.lp_window_sum",
            "cngram.d_lp_first", "cngram.d_lp_word_mean", "cngram.d_lp_next_first", "cngram.d_lp_next_mean", "cngram.d_lp_window_mean", "cngram.d_lp_window_sum",
        )
        private val RFAR_BASE_COLS = setOf(
            "rfar.pmi_max", "rfar.pmi_mean", "rfar.pmi_max_n2", "rfar.n_pairs", "rfar.log_n_max", "rfar.n_words",
            "rfar.d_pmi_max", "rfar.d_pmi_mean", "rfar.d_pmi_max_n2", "rfar.d_n_pairs", "rfar.d_log_n_max",
        )
        private val LR_PMI_COLS = setOf(
            "lr.pmi_max", "lr.d_pmi_max", "lr.d_pmi_max_zero", "lr.pmi_2nd", "lr.d_pmi_2nd",
            "lr.pmi_pos_2nd", "lr.d_pmi_pos_2nd", "lr.pmi_top2_sum", "lr.d_pmi_top2_sum", "lr.pmi_pos_sum", "lr.d_pmi_pos_sum",
        )
        private val LR_COS_BASE_COLS = setOf(
            "lr.cos_max", "lr.d_cos_max", "lr.cos_2nd", "lr.d_cos_2nd",
            "lr.cos_top2_sum", "lr.d_cos_top2_sum", "lr.cos_pos_sum", "lr.d_cos_pos_sum",
        )
        private val CBND_BASE_COLS = setOf(
            "cbnd.left_lp", "cbnd.d_left_lp", "cbnd.left_rev_lp", "cbnd.d_left_rev_lp",
            "cbnd.left_pmi", "cbnd.d_left_pmi", "cbnd.left_pmi_zero", "cbnd.d_left_pmi_zero",
            "cbnd.right_lp", "cbnd.d_right_lp", "cbnd.right_rev_lp", "cbnd.d_right_rev_lp",
            "cbnd.right_pmi", "cbnd.d_right_pmi", "cbnd.right_pmi_zero", "cbnd.d_right_pmi_zero",
            "cbnd.both_lp_sum", "cbnd.d_both_lp_sum", "cbnd.both_pmi_sum", "cbnd.d_both_pmi_sum",
        )
        private val MIT_PMI_COLS = setOf(
            "cooc.sppmi_max", "cooc.d_sppmi_max", "cooc.sppmi_mean", "cooc.d_sppmi_mean", "cooc.sppmi_decay_sum", "cooc.d_sppmi_decay_sum",
            "lnear.sppmi_max", "lnear.d_sppmi_max", "right.sppmi_max", "right.d_sppmi_max",
            "rfar.sppmi_max", "rfar.d_sppmi_max", "rfar.sppmi_mean", "rfar.d_sppmi_mean", "rfar.sppmi_decay_sum", "rfar.d_sppmi_decay_sum",
        )
        private val MIT_NG_COLS = setOf(
            "ralt.sppmi_max", "ralt.d_sppmi_max", "ralt.sppmi_gain",
            "ralt.clp_max_full", "ralt.d_clp_max_full", "ralt.clp_gain_z",
            "ralt.wlp_max", "ralt.d_wlp_max", "ralt.lp_max_eos", "ralt.d_lp_max_eos", "ralt.lp_gain_z",
            "ngram.lp_c_safe", "ngram.lp_c_safe_minus_d0", "ngram.lp_mean_safe", "ngram.d_lp_mean_safe",
            "ngram.lp_n1_eos", "ngram.d_lp_n1_eos", "ngram.lp_chain_eos", "ngram.d_lp_chain_eos",
            "ngram.log_tri_n1_eos", "ngram.d_log_tri_n1_eos",
        )
        private val MIT_CNG_COLS = setOf(
            "cngram.lp_next_first_eos", "cngram.d_lp_next_first_eos", "cngram.lp_next_mean_eos", "cngram.d_lp_next_mean_eos",
        )
        private val MIT_LRP_COLS = setOf(
            "lr.sppmi_max", "lr.d_sppmi_max", "lr.sppmi_top2_sum", "lr.d_sppmi_top2_sum",
            "lr.sppmi_pos_sum", "lr.d_sppmi_pos_sum", "lr.sppmi_mean", "lr.d_sppmi_mean",
            "lr.sppmi_decay_sum", "lr.d_sppmi_decay_sum", "lr.fpmi_mean", "lr.d_fpmi_mean", "lr.fpmi_min", "lr.d_fpmi_min",
        )
        private val MIT_CB_COLS = setOf(
            "cbnd.left_sppmi", "cbnd.d_left_sppmi", "cbnd.right_sppmi", "cbnd.d_right_sppmi", "cbnd.both_sppmi_sum", "cbnd.d_both_sppmi_sum",
        )
        private val MIT_W2V_COLS = setOf(
            "ralt.cos_gain_z", "lr.cos_mean", "lr.d_cos_mean", "lr.cos_decay_mean", "lr.d_cos_decay_mean", "lr.cos_near", "lr.d_cos_near",
        )
        private val CWN_COLS = setOf(
            "cwn.is_cw", "cwn.d_is_cw", "cwn.lp_c", "cwn.d_lp_c", "cwn.l_gain", "cwn.d_l_gain",
            "cwn.l_sppmi2", "cwn.d_l_sppmi2", "cwn.l_sppmi3", "cwn.d_l_sppmi3",
            "cwn.log_bi_lc", "cwn.d_log_bi_lc", "cwn.log_tri_lc", "cwn.d_log_tri_lc",
            "cwn.lp_r1_eos", "cwn.d_lp_r1_eos", "cwn.r_gain_eos", "cwn.d_r_gain_eos",
            "cwn.r_sppmi2_eos", "cwn.d_r_sppmi2_eos", "cwn.r_sppmi_real", "cwn.d_r_sppmi_real",
            "cwn.bridge_sppmi3", "cwn.d_bridge_sppmi3", "cwn.log_bi_cr1", "cwn.d_log_bi_cr1",
            "cwn.chain_lp_mean", "cwn.d_chain_lp_mean", "cwn.ctx_pll", "cwn.d_ctx_pll",
            "cwn.both_sppmi_sum", "cwn.d_both_sppmi_sum", "cwn.lr_dir_sppmi_decay", "cwn.d_lr_dir_sppmi_decay",
            "cwn.ralt_lp_max", "cwn.d_ralt_lp_max", "cwn.ralt_lp_gain",
            "cwn.ralt_sppmi_max", "cwn.d_ralt_sppmi_max", "cwn.ralt_sppmi_gain",
        )
        private val CTYPE_COLS = setOf(
            "ctype.d_kanji", "ctype.d_kata", "ctype.d_hira",
            "ctype.all_kanji", "ctype.d_all_kanji", "ctype.kanji_hira", "ctype.d_kanji_hira",
            "ctype.has_kata", "ctype.d_has_kata", "ctype.has_latin", "ctype.d_has_latin",
            "ctype.has_digit", "ctype.d_has_digit", "ctype.has_sym", "ctype.d_has_sym",
            "ctype.kanji_ratio", "ctype.d_kanji_ratio", "ctype.hira_ratio", "ctype.d_hira_ratio",
            "ctype.kata_ratio", "ctype.d_kata_ratio", "ctype.n_scripts", "ctype.d_n_scripts",
            "ctype.l_same_script", "ctype.d_l_same_script", "ctype.l_kanji_kanji", "ctype.d_l_kanji_kanji",
            "ctype.l_hira_hira", "ctype.d_l_hira_hira", "ctype.l_kata_kata", "ctype.d_l_kata_kata",
            "ctype.l_hira_kanji", "ctype.d_l_hira_kanji",
            "ctype.r_same_script", "ctype.d_r_same_script", "ctype.r_kanji_kanji", "ctype.d_r_kanji_kanji",
            "ctype.r_hira_hira", "ctype.d_r_hira_hira", "ctype.r_kata_kata", "ctype.d_r_kata_kata",
            "ctype.r_kanji_hira", "ctype.d_r_kanji_hira", "ctype.alnum_split", "ctype.d_alnum_split",
        )
        private val W2V_OUT_COLS = setOf(
            "vec_w2vo.cos_mean", "vec_w2vo.cos_max", "vec_w2vo.rcos_mean", "vec_w2vo.rcos_max", "vec_w2vo.cos_prev", "vec_w2vo.cos_next",
            "vec_w2vo.d_cos_mean", "vec_w2vo.d_cos_max", "vec_w2vo.d_rcos_mean", "vec_w2vo.d_rcos_max", "vec_w2vo.d_cos_prev", "vec_w2vo.d_cos_next",
            "ralt.coso_max", "ralt.d_coso_max", "ralt.coso_gain_z",
            "lr.coso_max", "lr.d_coso_max", "lr.coso_top2_sum", "lr.d_coso_top2_sum", "lr.coso_pos_sum", "lr.d_coso_pos_sum",
            "lr.coso_mean", "lr.d_coso_mean", "lr.coso_decay_mean", "lr.d_coso_decay_mean", "lr.coso_near", "lr.d_coso_near",
        )
        private val W2V_IO_COLS = setOf(
            "vec_w2vio.cos_mean", "vec_w2vio.cos_max", "vec_w2vio.rcos_mean", "vec_w2vio.rcos_max", "vec_w2vio.cos_prev", "vec_w2vio.cos_next",
            "vec_w2vio.d_cos_mean", "vec_w2vio.d_cos_max", "vec_w2vio.d_rcos_mean", "vec_w2vio.d_rcos_max", "vec_w2vio.d_cos_prev", "vec_w2vio.d_cos_next",
            "ralt.cosio_max", "ralt.d_cosio_max", "ralt.cosio_gain_z",
            "lr.cosio_max", "lr.d_cosio_max", "lr.cosio_top2_sum", "lr.d_cosio_top2_sum", "lr.cosio_pos_sum", "lr.d_cosio_pos_sum",
            "lr.cosio_mean", "lr.d_cosio_mean", "lr.cosio_decay_mean", "lr.d_cosio_decay_mean", "lr.cosio_near", "lr.d_cosio_near",
        )
        private val W2V_ID_COLS = setOf(
            "vec_w2vid.dot_mean", "vec_w2vid.dot_max", "vec_w2vid.rdot_mean", "vec_w2vid.rdot_max", "vec_w2vid.dot_prev", "vec_w2vid.dot_next",
            "vec_w2vid.d_dot_mean", "vec_w2vid.d_dot_max", "vec_w2vid.d_rdot_mean", "vec_w2vid.d_rdot_max", "vec_w2vid.d_dot_prev", "vec_w2vid.d_dot_next",
            "ralt.dotio_max", "ralt.d_dotio_max", "ralt.dotio_gain_z",
            "lr.dotio_max", "lr.d_dotio_max", "lr.dotio_top2_sum", "lr.d_dotio_top2_sum", "lr.dotio_pos_sum", "lr.d_dotio_pos_sum",
            "lr.dotio_mean", "lr.d_dotio_mean", "lr.dotio_decay_mean", "lr.d_dotio_decay_mean", "lr.dotio_near", "lr.d_dotio_near",
        )

        val SUPPORTED_FEATURES: Set<String> = buildSet {
            addAll(FEATURE_NAMES)
            add("lag.la_no_wcost")
            add("lr.n_words")
            add("mozc.cand_end"); add("mozc.d_cand_end")
            addAll(LR_PMI_COLS)
            addAll(LR_COS_BASE_COLS)
            addAll(CBND_BASE_COLS)
            addAll(MIT_PMI_COLS)
            addAll(MIT_NG_COLS)
            addAll(MIT_CNG_COLS)
            addAll(MIT_LRP_COLS)
            addAll(MIT_CB_COLS)
            addAll(MIT_W2V_COLS)
            addAll(CWN_COLS)
            addAll(CTYPE_COLS)
            addAll(W2V_OUT_COLS)
            addAll(W2V_IO_COLS)
            addAll(W2V_ID_COLS)
        }

        /** 内容語 (漢字を含む、または 2 字以上でカタカナを含む)。 */
        fun content(w: String): Boolean =
            w.any { it in '一'..'鿿' } || (cpLen(w) >= 2 && w.any { it in '゠'..'ヿ' })

        /** cword.go の isContentCword と完全一致する内容語判定。 */
        fun isContentCword(w: String): Boolean {
            if (w.isEmpty() || w == "<X>") return false
            var kataOrLatin = false
            var nRunes = 0
            var idx = 0
            while (idx < w.length) {
                val cp = w.codePointAt(idx)
                idx += Character.charCount(cp)
                nRunes++
                if (cp in 0x4E00..0x9FFF) return true
                if ((cp in 0x30A0..0x30FF && cp != 0x30FB && cp != 0x30FC) || isAsciiLatin(cp)) {
                    kataOrLatin = true
                }
            }
            return kataOrLatin && nRunes >= 2
        }

        private fun isAsciiLatin(cp: Int): Boolean = (cp in 'A'.code..'Z'.code) || (cp in 'a'.code..'z'.code)

        private fun runeScript(r: Int): Int = when {
            (r in 0x4E00..0x9FFF) || (r in 0x3400..0x4DBF) || (r in 0xF900..0xFAFF) ||
                r == '々'.code || r == '〆'.code || r == '〇'.code -> SCRIPT_KANJI
            r in 0x3040..0x309F -> SCRIPT_HIRA
            (r in 0x30A0..0x30FF && r != '・'.code) || (r in 0xFF66..0xFF9F) -> SCRIPT_KATA
            (r in 'A'.code..'Z'.code) || (r in 'a'.code..'z'.code) || (r in 'Ａ'.code..'Ｚ'.code) || (r in 'ａ'.code..'ｚ'.code) -> SCRIPT_LATIN
            (r in '0'.code..'9'.code) || (r in '０'.code..'９'.code) -> SCRIPT_DIGIT
            else -> SCRIPT_SYM
        }

        private fun numClassCp(cp: Int): Int =
            if ((cp in '0'.code..'9'.code) || (cp in '０'.code..'９'.code)) '0'.code else cp

        private fun lastCodePointRaw(leftText: String, prefixWords: List<String>): Int {
            for (i in prefixWords.size - 1 downTo 0) {
                val w = prefixWords[i]
                if (w.isNotEmpty()) return w.codePointBefore(w.length)
            }
            return if (leftText.isNotEmpty()) leftText.codePointBefore(leftText.length) else -1
        }

        private fun lastCodePointNumClass(leftText: String, prefixWords: List<String>): Int {
            val cp = lastCodePointRaw(leftText, prefixWords)
            return if (cp < 0) BOS_CHAR else numClassCp(cp)
        }

        private fun cpLen(s: String) = s.codePointCount(0, s.length)
        private fun firstCodePoint(s: String): Int = s.codePointAt(0)
        private fun lastCodePoint(s: String): Int = s.codePointBefore(s.length)
        private fun nz(v: Double): Double = if (v.isNaN()) 0.0 else v

        private fun nanMax(xs: DoubleArray): Double {
            var m = Double.NaN
            for (x in xs) if (!x.isNaN() && (m.isNaN() || x > m)) m = x
            return m
        }

        private fun nanMean(xs: DoubleArray): Double {
            var s = 0.0; var n = 0
            for (x in xs) if (!x.isNaN()) { s += x; n++ }
            return if (n == 0) Double.NaN else s / n
        }

        private fun toCodePoints(s: String): IntArray {
            val len = s.length
            if (len == 0) return IntArray(0)
            val cnt = s.codePointCount(0, len)
            val out = IntArray(cnt)
            var idx = 0; var k = 0
            while (idx < len) {
                val cp = s.codePointAt(idx)
                out[k++] = cp
                idx += Character.charCount(cp)
            }
            return out
        }

        private fun meanOf(xs: DoubleArray): Double = if (xs.isEmpty()) Double.NaN else xs.sum() / xs.size

        private fun meanOfRange(xs: DoubleArray, from: Int, to: Int): Double {
            val n = to - from
            if (n <= 0) return Double.NaN
            var s = 0.0
            for (i in from until to) s += xs[i]
            return s / n
        }

        private fun dot(a: FloatArray, b: FloatArray): Float {
            var s = 0f
            for (i in a.indices) s += a[i] * b[i]
            return s
        }

        /** 行の平均を長さ 1 にしたもの (行が 1 つもなければ null)。 */
        private fun meanUnit1(v1: FloatArray): FloatArray {
            val m = v1.copyOf()
            var s = 0f
            for (v in m) s += v * v
            val d = maxOf(sqrt(s.toDouble()).toFloat(), 1e-8f)
            for (i in m.indices) m[i] = m[i] / d
            return m
        }

        private fun meanUnit2(v1: FloatArray, v2: FloatArray): FloatArray {
            val m = FloatArray(v1.size)
            for (i in m.indices) m[i] = (v1[i] + v2[i]) / 2.0f
            var s = 0f
            for (v in m) s += v * v
            val d = maxOf(sqrt(s.toDouble()).toFloat(), 1e-8f)
            for (i in m.indices) m[i] = m[i] / d
            return m
        }

        private fun meanRaw2(v1: FloatArray, v2: FloatArray, dim: Int): FloatArray {
            val m = FloatArray(dim)
            val inv = 1.0f / 2.0f
            for (i in 0 until dim) m[i] = (v1[i] + v2[i]) * inv
            return m
        }

        private fun meanUnit(rows: List<FloatArray>): FloatArray? {
            if (rows.isEmpty()) return null
            val m = FloatArray(rows[0].size)
            for (r in rows) for (i in r.indices) m[i] += r[i]
            for (i in m.indices) m[i] = m[i] / rows.size.toFloat()
            var s = 0f
            for (v in m) s += v * v
            val d = maxOf(sqrt(s.toDouble()).toFloat(), 1e-8f)
            for (i in m.indices) m[i] = m[i] / d
            return m
        }

        private fun decayUnit(rows: List<FloatArray>, ws: List<Float>, dim: Int): FloatArray? {
            if (rows.isEmpty()) return null
            val m = FloatArray(dim)
            for ((idx, r) in rows.withIndex()) {
                val wt = ws[idx]
                for (i in 0 until dim) m[i] += wt * r[i]
            }
            var s = 0f
            for (v in m) s += v * v
            val d = maxOf(sqrt(s.toDouble()).toFloat(), 1e-8f)
            for (i in m.indices) m[i] = m[i] / d
            return m
        }

        private fun meanRaw(rows: List<FloatArray>, dim: Int): FloatArray? {
            if (rows.isEmpty()) return null
            if (rows.size == 1) return rows[0]
            val m = FloatArray(dim)
            for (r in rows) for (i in 0 until dim) m[i] += r[i]
            val inv = 1.0f / rows.size.toFloat()
            for (i in 0 until dim) m[i] *= inv
            return m
        }

        private fun decayRaw(rows: List<FloatArray>, ws: List<Float>, dim: Int): FloatArray? {
            if (rows.isEmpty()) return null
            val m = FloatArray(dim)
            var wsum = 0f
            for ((idx, r) in rows.withIndex()) {
                val wt = ws[idx]
                wsum += wt
                for (i in 0 until dim) m[i] += wt * r[i]
            }
            if (!(wsum > 0f)) return null
            val inv = 1.0f / wsum
            for (i in 0 until dim) m[i] *= inv
            return m
        }

        /** パック済みテーブル群と model.txt が配置されたディレクトリから読み込む。 */
        fun load(dir: File): JasmineConversionDraftConverter = JasmineConversionDraftConverter(JasmineConversionTables(dir), LightGbmModel(File(dir, "model.txt")))
    }
}
