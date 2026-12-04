package net.pakutoma.jasmine.converter.jasmine_conversion

import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import kotlin.math.abs

/**
 * LightGBM のテキスト形式のモデル (数値の分割と欠損値の扱いだけ。カテゴリ分割は使わない)。
 * 全木をフラットなプリミティブ配列へパックし、欠損分岐を 2 値フラグ (v <= thr / !(v > thr)) へ前計算することで
 * ポインタ追跡と分岐オーバーヘッドを最小化しつつ、元実装と 0-ULP ビット一致を保つ。
 */
class LightGbmModel private constructor(lines: Sequence<String>) {
    constructor(file: File) : this(file.bufferedReader(Charsets.UTF_8))

    constructor(inputStream: InputStream) : this(inputStream.bufferedReader(Charsets.UTF_8))

    constructor(reader: BufferedReader) : this(reader.useLines { it.toList() }.asSequence())
    private class RawTree(
        val feature: IntArray, val threshold: DoubleArray, val decision: IntArray,
        val left: IntArray, val right: IntArray, val leaf: DoubleArray,
    )

    val treeCount: Int
    private val treeRoot: IntArray      // >= 0: allFeature 内の根インデックス、< 0: 葉のみの木 (~leafIdx)
    private val treeNodeOff: IntArray   // 各木の allFeature 開始インデックス
    private val treeLeafOff: IntArray   // 各木の allLeaf 開始インデックス
    private val maxNodesPerTree: Int
    private val maxLeavesPerTree: Int
    private val allFeature: IntArray
    private val allFeatFlag: IntArray   // simpleOnly 時専用: >= 0 なら FLAG_LE (feat), < 0 なら FLAG_NOT_GT (~feat)
    private val allThreshold: DoubleArray
    private val allFlag: ByteArray
    private val allLeft: IntArray       // >= 0: 次ノード絶対位置、< 0: ~allLeaf絶対位置
    private val allRight: IntArray
    private val allLeaf: DoubleArray
    private val simpleOnly: Boolean     // FLAG_LE / FLAG_NOT_GT のみで構成されているか

    /** 一部特徴量のみ変動する L2 キャッシュ用の部分評価プラン。 */
    class PartialPlan internal constructor(
        // bit31=FLAG_NOT_GT, bit30=isMutableNode, bit0..29=featureIdx
        internal val packedFeat: IntArray,
    )

    /** 列の名前 (ファイルの頭の feature_names)。 */
    var featureNames: List<String> = emptyList()
        private set

    init {
        val rawTrees = ArrayList<RawTree>()
        var cur: MutableMap<String, String>? = null
        fun flush() {
            val t = cur ?: return
            val nLeaves = t.getValue("num_leaves").toInt()
            if (nLeaves == 1) {
                rawTrees.add(RawTree(IntArray(0), DoubleArray(0), IntArray(0), IntArray(0), IntArray(0), doubleArrayOf(t.getValue("leaf_value").toDouble())))
            } else {
                fun ints(k: String) = t.getValue(k).split(' ').map { it.toInt() }.toIntArray()
                // LightGBM はしきい値に inf / -inf を書くことがある
                fun dbls(k: String) = t.getValue(k).split(' ').map {
                    when (it) {
                        "inf" -> Double.POSITIVE_INFINITY
                        "-inf" -> Double.NEGATIVE_INFINITY
                        "nan" -> Double.NaN
                        else -> it.toDouble()
                    }
                }.toDoubleArray()
                rawTrees.add(RawTree(ints("split_feature"), dbls("threshold"), ints("decision_type"), ints("left_child"), ints("right_child"), dbls("leaf_value")))
            }
            cur = null
        }
        lines.forEach { line ->
            when {
                cur == null && line.startsWith("feature_names=") -> featureNames = line.substringAfter('=').split(' ')
                line.startsWith("Tree=") -> { flush(); cur = HashMap() }
                line.startsWith("end of trees") -> flush()
                cur != null && line.contains('=') -> { val i = line.indexOf('='); cur!![line.substring(0, i)] = line.substring(i + 1) }
            }
        }
        flush()

        treeCount = rawTrees.size
        var totalNodes = 0
        var totalLeaves = 0
        for (rt in rawTrees) {
            totalNodes += rt.feature.size
            totalLeaves += rt.leaf.size
        }

        val roots = IntArray(treeCount)
        val tNodeOff = IntArray(treeCount)
        val tLeafOff = IntArray(treeCount)
        val feat = IntArray(totalNodes)
        val featFlag = IntArray(totalNodes)
        val thr = DoubleArray(totalNodes)
        val flag = ByteArray(totalNodes)
        val lft = IntArray(totalNodes)
        val rgt = IntArray(totalNodes)
        val leaves = DoubleArray(totalLeaves)

        var nodeOff = 0
        var leafOff = 0
        var maxNodes = 0
        var maxLeaves = 0
        var onlySimple = true

        for (ti in 0 until treeCount) {
            val rt = rawTrees[ti]
            val nNodes = rt.feature.size
            val nLeaves = rt.leaf.size
            if (nNodes > maxNodes) maxNodes = nNodes
            if (nLeaves > maxLeaves) maxLeaves = nLeaves
            tNodeOff[ti] = nodeOff
            tLeafOff[ti] = leafOff
            System.arraycopy(rt.leaf, 0, leaves, leafOff, nLeaves)
            if (nNodes == 0) {
                roots[ti] = leafOff.inv()
            } else {
                roots[ti] = nodeOff
                for (i in 0 until nNodes) {
                    val dst = nodeOff + i
                    val fIdx = rt.feature[i]
                    feat[dst] = fIdx
                    val tv = rt.threshold[i]
                    thr[dst] = tv
                    val d = rt.decision[i]
                    val missingType = (d shr 2) and 3
                    val defaultLeft = (d and 2) != 0
                    val fl: Byte = when {
                        tv.isNaN() -> { onlySimple = false; FLAG_FALLBACK }
                        missingType == 1 -> { onlySimple = false; if (defaultLeft) FLAG_ZERO_L else FLAG_ZERO_R }
                        missingType == 2 -> if (defaultLeft) FLAG_NOT_GT else FLAG_LE
                        else -> if (0.0 <= tv) FLAG_NOT_GT else FLAG_LE
                    }
                    flag[dst] = fl
                    featFlag[dst] = if (fl == FLAG_LE) fIdx else fIdx.inv()
                    val lc = rt.left[i]
                    val rc = rt.right[i]
                    lft[dst] = if (lc >= 0) nodeOff + lc else (leafOff + lc.inv()).inv()
                    rgt[dst] = if (rc >= 0) nodeOff + rc else (leafOff + rc.inv()).inv()
                }
            }
            nodeOff += nNodes
            leafOff += nLeaves
        }

        treeRoot = roots
        treeNodeOff = tNodeOff
        treeLeafOff = tLeafOff
        maxNodesPerTree = maxNodes
        maxLeavesPerTree = maxLeaves
        allFeature = feat
        allFeatFlag = featFlag
        allThreshold = thr
        allFlag = flag
        allLeft = lft
        allRight = rgt
        allLeaf = leaves
        simpleOnly = onlySimple
    }

    /**
     * [mutableFeatures] で true となった特徴量だけが後続ステップで変化する場合の再開プランを構築する。
     * 1 木のノード数 <= 127・葉数 <= 128 かつ simpleOnly のとき有効（1 バイト/木・候補で表現可能）。
     */
    fun compilePartialPlan(mutableFeatures: BooleanArray): PartialPlan? {
        if (!simpleOnly || maxNodesPerTree > 127 || maxLeavesPerTree > 128) return null
        val n = allFeature.size
        val packed = IntArray(n)
        for (i in 0 until n) {
            val f = allFeature[i]
            val isNotGt = allFlag[i] != FLAG_LE
            val isMut = f in mutableFeatures.indices && mutableFeatures[f]
            var p = f
            if (isMut) p = p or MUT_BIT
            if (isNotGt) p = p or Int.MIN_VALUE
            packed[i] = p
        }
        return PartialPlan(packed)
    }

    /** 生のスコア (対数オッズ)。 */
    fun rawScore(x: DoubleArray): Double {
        val roots = treeRoot
        val feat = allFeature
        val thr = allThreshold
        val flg = allFlag
        val lft = allLeft
        val rgt = allRight
        val leaves = allLeaf
        val nTrees = treeCount
        var sum = 0.0
        if (simpleOnly) {
            for (ti in 0 until nTrees) {
                var node = roots[ti]
                while (node >= 0) {
                    val v = x[feat[node]]
                    val tv = thr[node]
                    val goLeft = if (flg[node].toInt() == 0) (v <= tv) else !(v > tv)
                    node = if (goLeft) lft[node] else rgt[node]
                }
                sum += leaves[node.inv()]
            }
        } else {
            for (ti in 0 until nTrees) {
                var node = roots[ti]
                while (node >= 0) {
                    val v = x[feat[node]]
                    val tv = thr[node]
                    val goLeft = when (flg[node]) {
                        FLAG_LE -> v <= tv
                        FLAG_NOT_GT -> !(v > tv)
                        FLAG_ZERO_L -> if (v.isNaN() || abs(v) <= ZERO_THRESHOLD) true else v <= tv
                        FLAG_ZERO_R -> if (v.isNaN() || abs(v) <= ZERO_THRESHOLD) false else v <= tv
                        else -> (if (v.isNaN()) 0.0 else v) <= tv
                    }
                    node = if (goLeft) lft[node] else rgt[node]
                }
                sum += leaves[node.inv()]
            }
        }
        return sum
    }

    /**
     * 複数候補のスコアを一括計算する (木を外ループにして L1/L2 キャッシュヒット率を最大化)。
     * 各候補の加算順は tree 0 .. treeCount-1 の厳密同一順のため rawScore と 0-ULP ビット一致。
     */
    fun rawScores(xs: Array<DoubleArray>, out: DoubleArray) {
        val k = xs.size
        for (c in 0 until k) out[c] = 0.0
        val roots = treeRoot
        val thr = allThreshold
        val lft = allLeft
        val rgt = allRight
        val leaves = allLeaf
        val nTrees = treeCount
        if (simpleOnly) {
            val ffArr = allFeatFlag
            for (ti in 0 until nTrees) {
                val root = roots[ti]
                if (root < 0) {
                    val lv = leaves[root.inv()]
                    for (c in 0 until k) out[c] += lv
                } else {
                    for (c in 0 until k) {
                        val x = xs[c]
                        var node = root
                        while (node >= 0) {
                            val ff = ffArr[node]
                            val tv = thr[node]
                            val goLeft = if (ff >= 0) (x[ff] <= tv) else !(x[ff.inv()] > tv)
                            node = if (goLeft) lft[node] else rgt[node]
                        }
                        out[c] += leaves[node.inv()]
                    }
                }
            }
        } else {
            val feat = allFeature
            val flg = allFlag
            for (ti in 0 until nTrees) {
                val root = roots[ti]
                if (root < 0) {
                    val lv = leaves[root.inv()]
                    for (c in 0 until k) out[c] += lv
                } else {
                    for (c in 0 until k) {
                        val x = xs[c]
                        var node = root
                        while (node >= 0) {
                            val v = x[feat[node]]
                            val tv = thr[node]
                            val goLeft = when (flg[node]) {
                                FLAG_LE -> v <= tv
                                FLAG_NOT_GT -> !(v > tv)
                                FLAG_ZERO_L -> if (v.isNaN() || abs(v) <= ZERO_THRESHOLD) true else v <= tv
                                FLAG_ZERO_R -> if (v.isNaN() || abs(v) <= ZERO_THRESHOLD) false else v <= tv
                                else -> (if (v.isNaN()) 0.0 else v) <= tv
                            }
                            node = if (goLeft) lft[node] else rgt[node]
                        }
                        out[c] += leaves[node.inv()]
                    }
                }
            }
        }
    }

    /**
     * 指定候補集合 [idxs][0 until count] だけ全木を評価して [out] にスコアを書き込みつつ、
     * 各候補 [idx] 専用の [resumesOut][idx] (長さ treeCount) に最初の可変ノード（または不変確定葉）を記録する。
     * 木を外ループにして L1/L2 キャッシュ局所性を維持しつつ、加算順 0..treeCount-1 厳密昇順で 0-ULP ビット完全一致。
     */
    fun rawScoresAndRecordBatch(
        xs: Array<DoubleArray>,
        idxs: IntArray,
        count: Int,
        plan: PartialPlan,
        resumesOut: Array<ByteArray?>,
        out: DoubleArray,
    ) {
        for (m in 0 until count) out[idxs[m]] = 0.0
        val roots = treeRoot
        val nodeOffs = treeNodeOff
        val leafOffs = treeLeafOff
        val packed = plan.packedFeat
        val ffArr = allFeatFlag
        val thr = allThreshold
        val lft = allLeft
        val rgt = allRight
        val leaves = allLeaf
        val nTrees = treeCount
        for (ti in 0 until nTrees) {
            val root = roots[ti]
            val lOff = leafOffs[ti]
            if (root < 0) {
                val leafIdx = root.inv()
                val lv = leaves[leafIdx]
                val encoded = (leafIdx - lOff).inv().toByte()
                for (m in 0 until count) {
                    val c = idxs[m]
                    out[c] += lv
                    resumesOut[c]!![ti] = encoded
                }
            } else {
                val nOff = nodeOffs[ti]
                for (m in 0 until count) {
                    val c = idxs[m]
                    val x = xs[c]
                    var node = root
                    var firstMut = -1
                    while (node >= 0) {
                        val p = packed[node]
                        val tv = thr[node]
                        val fIdx = p and FEAT_MASK
                        val goLeft = if (p >= 0) (x[fIdx] <= tv) else !(x[fIdx] > tv)
                        val nextNode = if (goLeft) lft[node] else rgt[node]
                        if ((p and MUT_BIT) != 0) {
                            firstMut = node - nOff
                            node = nextNode
                            break
                        }
                        node = nextNode
                    }
                    while (node >= 0) {
                        val ff = ffArr[node]
                        val tv = thr[node]
                        val goLeft = if (ff >= 0) (x[ff] <= tv) else !(x[ff.inv()] > tv)
                        node = if (goLeft) lft[node] else rgt[node]
                    }
                    val leafIdx = node.inv()
                    out[c] += leaves[leafIdx]
                    resumesOut[c]!![ti] = if (firstMut >= 0) firstMut.toByte() else (leafIdx - lOff).inv().toByte()
                }
            }
        }
    }

    /**
     * 指定候補集合 [idxs][0 until count] を、候補ごとの [resumes][idx] (長さ treeCount) から途中再開評価する。
     * 可変特徴量ノードを踏まない木はトラバースゼロで葉を加算。加算順 0..treeCount-1 厳密昇順で 0-ULP ビット完全一致。
     */
    fun rawScoresFromResumeBatch(
        xs: Array<DoubleArray>,
        idxs: IntArray,
        count: Int,
        resumes: Array<ByteArray?>,
        out: DoubleArray,
    ) {
        for (m in 0 until count) out[idxs[m]] = 0.0
        val nodeOffs = treeNodeOff
        val leafOffs = treeLeafOff
        val ffArr = allFeatFlag
        val thr = allThreshold
        val lft = allLeft
        val rgt = allRight
        val leaves = allLeaf
        val nTrees = treeCount
        for (ti in 0 until nTrees) {
            val nOff = nodeOffs[ti]
            val lOff = leafOffs[ti]
            for (m in 0 until count) {
                val c = idxs[m]
                val r = resumes[c]!![ti].toInt()
                if (r < 0) {
                    out[c] += leaves[lOff + r.inv()]
                } else {
                    val x = xs[c]
                    var node = nOff + r
                    while (node >= 0) {
                        val ff = ffArr[node]
                        val tv = thr[node]
                        val goLeft = if (ff >= 0) (x[ff] <= tv) else !(x[ff.inv()] > tv)
                        node = if (goLeft) lft[node] else rgt[node]
                    }
                    out[c] += leaves[node.inv()]
                }
            }
        }
    }

    /** 非 PartialPlan モデル用の指定候補サブセット評価。 */
    fun rawScoresBatch(xs: Array<DoubleArray>, idxs: IntArray, count: Int, out: DoubleArray) {
        for (m in 0 until count) out[idxs[m]] = 0.0
        val roots = treeRoot
        val thr = allThreshold
        val lft = allLeft
        val rgt = allRight
        val leaves = allLeaf
        val nTrees = treeCount
        if (simpleOnly) {
            val ffArr = allFeatFlag
            for (ti in 0 until nTrees) {
                val root = roots[ti]
                if (root < 0) {
                    val lv = leaves[root.inv()]
                    for (m in 0 until count) out[idxs[m]] += lv
                } else {
                    for (m in 0 until count) {
                        val c = idxs[m]
                        val x = xs[c]
                        var node = root
                        while (node >= 0) {
                            val ff = ffArr[node]
                            val tv = thr[node]
                            val goLeft = if (ff >= 0) (x[ff] <= tv) else !(x[ff.inv()] > tv)
                            node = if (goLeft) lft[node] else rgt[node]
                        }
                        out[c] += leaves[node.inv()]
                    }
                }
            }
        } else {
            val feat = allFeature
            val flg = allFlag
            for (ti in 0 until nTrees) {
                val root = roots[ti]
                if (root < 0) {
                    val lv = leaves[root.inv()]
                    for (m in 0 until count) out[idxs[m]] += lv
                } else {
                    for (m in 0 until count) {
                        val c = idxs[m]
                        val x = xs[c]
                        var node = root
                        while (node >= 0) {
                            val v = x[feat[node]]
                            val tv = thr[node]
                            val goLeft = when (flg[node]) {
                                FLAG_LE -> v <= tv
                                FLAG_NOT_GT -> !(v > tv)
                                FLAG_ZERO_L -> if (v.isNaN() || abs(v) <= ZERO_THRESHOLD) true else v <= tv
                                FLAG_ZERO_R -> if (v.isNaN() || abs(v) <= ZERO_THRESHOLD) false else v <= tv
                                else -> (if (v.isNaN()) 0.0 else v) <= tv
                            }
                            node = if (goLeft) lft[node] else rgt[node]
                        }
                        out[c] += leaves[node.inv()]
                    }
                }
            }
        }
    }

    private companion object {
        /** LightGBM の kZeroThreshold (欠損を 0 とする分かれ目で 0 とみなす幅)。 */
        const val ZERO_THRESHOLD = 1e-35
        const val FLAG_LE: Byte = 0
        const val FLAG_NOT_GT: Byte = 1
        const val FLAG_ZERO_L: Byte = 2
        const val FLAG_ZERO_R: Byte = 3
        const val FLAG_FALLBACK: Byte = 4
        const val MUT_BIT: Int = 1 shl 30
        const val FEAT_MASK: Int = (1 shl 30) - 1
    }
}
