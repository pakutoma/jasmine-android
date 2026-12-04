package net.pakutoma.jasmine.converter.jasmine_conversion

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * JasmineConversion (下書きの GBDT) の数えの表 (Pack v2: tongrams 型無劣化高圧縮フォーマット専用・高速化版)。
 * - 語彙 2 セグメント再付番 (0..vecs-1: ベクトルあり uni 降順, vecs..V-1: ベクトルなし uni 降順; vec.row 廃止)
 * - 語彙文字列: 文字頻度順 DenseByte + 16 語 Front-Coding + 21-bit 置換表 (vocab.fc)
 * - 1-gram 固定表: uni.v2 (RLE 配列展開), df.v2 (uni-df BlockSparse), cwn1.v2 (BlockSparse)
 * - N-gram: ポインタ列 EF (*.ef), 段全体 1 本 PEF (*.id.pef) + 文脈順位付け替え (w3/cw3/c3: order-1, c4: order-2)
 * - count 列: ブロック 64 件 Canonical Huffman (*.cnt, log11 / log9 / log8; 64-bit レジスタ復号)
 * - Word2Vec: 対称 1 本圧縮 (vec_in.{nf4|i8} + vec_sym.sign [+ vec_sym.weight for svdp5_nf4]; 1 語 1 回復元＋派生キャッシュ)
 * - 端末ではアプリの外部ファイルの jasmine_conversion/ に置く。大きい表はすべて mmap + madvise(MADV_RANDOM) で開き、
 *   単一キャッシュ (スレッド増殖なし・onTrimMemory で即時解放可能) で重複照会を排除。
 */
class JasmineConversionTables(dir: File) {
    val V: Int
    val N: Long
    val charTotal: Long
    val cwnTotal: Long
    val BOS: Int
    val EOS: Int
    val vecs: Int
    val dim: Int
    val countMode: String
    val hasPair: Boolean = false
    val hasWng: Boolean
    val hasCwn: Boolean
    val hasChr: Boolean
    val hasVecIn: Boolean
    val hasVecOut: Boolean
    val hasVecSym: Boolean

    private val vocab: VocabV2
    private val uniTable: UniV2
    private val dfDelta: BlockSparseU64

    // wng (語 2/3-gram)
    private val w1Off: EF?
    private val w2Id: PEF?
    private val w2Cnt: HuffCount?
    private val w2Child: EF?
    private val w3Base: EF?
    private val w3Id: PEF?
    private val w3Cnt: HuffCount?
    private val w2Lut: LongArray?
    private val w3Lut: LongArray?

    // cwn (内容語 1/2/3-gram)
    private val cwn1Table: BlockSparseU64?
    private val cw1Off: EF?
    private val cw2Id: PEF?
    private val cw2Cnt: HuffCount?
    private val cw2Child: EF?
    private val cw3Base: EF?
    private val cw3Id: PEF?
    private val cw3Cnt: HuffCount?
    private val cw2Lut: LongArray?
    private val cw3Lut: LongArray?

    // chr (文字 1..4-gram, c1 頻度降順 + c3 order-1 + c4 order-2)
    private val charCountM: Int
    private val bmpCharId = IntArray(65536) { -1 }
    private val nonBmpCharId = HashMap<Int, Int>()
    private val c1Count: LongArray
    private val c1Child: EF?
    private val c2Id: PEF?
    private val c2Cnt: HuffCount?
    private val c2Child: EF?
    private val c3Base: EF?
    private val c3Id: PEF?
    private val c3Cnt: HuffCount?
    private val c3Child: EF?
    private val c4Base: EF?
    private val c4Id: PEF?
    private val c4Cnt: HuffCount?
    private val charLut: LongArray?

    // w2v (対称 1 本圧縮、行番号 == 語彙 ID 0..vecs-1)
    private val vecInStore: VecStore?
    private val vecSymSign: FloatArray?

    /** 語 + <EOS> の数 (n-gram の 1-gram の分母)。 */
    val tokens: Long

    /** 左文脈の区切りに使う、語の回数の合計。 */
    val uniTotal: Double

    /** 計測時のみセットする軽量プロファイラ (通常 null)。 */
    internal var profiler: JasmineConversionProfiler? = null

    /** テストでのキャッシュ有無比較用フラグ (通常 true)。 */
    internal var cacheEnabled: Boolean = true

    /**
     * 単一固定長ダイレクトマップキャッシュ (JasmineConversionRuntime の単一ワーカースレッドで直列利用)。
     * ThreadLocal によるスレッド数倍のメモリ増殖を防ぎ、onTrimMemory 時の clearCaches() で丸ごと GC 解放可能。
     */
    private var tableCache: TableCache? = null

    private fun getCache(): TableCache = tableCache ?: TableCache().also { tableCache = it }

    internal fun clearCaches() {
        tableCache = null
    }

    /** 巨大コールドテーブル (w3.* / cw3.* / c4.* / vec_in.*) の mmap 一覧 (MADV_DONTNEED 対象)。 */
    private val coldMappedList = ArrayList<Mapped>()

    /** 初期化時の madvise(MADV_RANDOM) 適用サマリー (ログ出力用)。 */
    val madviseSummary: String

    /** 巨大コールドテーブルへ MADV_DONTNEED を実行し、(適用成功バッファ数, 対象総バイト数) を返す。 */
    fun releaseColdPages(): Pair<Int, Long> {
        var applied = 0
        var totalBytes = 0L
        for (m in coldMappedList) {
            totalBytes += m.bytes
            applied += m.madviseDontNeed()
        }
        return applied to totalBytes
    }

    init {
        val meta = File(dir, "meta.txt").readLines()
            .filter { '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        val packVer = meta["pack_version"]?.toIntOrNull() ?: 0
        require(packVer == 2) { "expected Pack v2 (pack_version=2) in $dir/meta.txt, got $packVer" }

        V = meta.getValue("V").toInt()
        N = meta.getValue("N").toLong()
        charTotal = meta["char_total"]?.toLong() ?: 0L
        vecs = meta["vecs"]?.toInt() ?: 0
        dim = meta["dim"]?.toInt() ?: 0
        val idBits = meta.getValue("id_bits").toInt()
        val charBits = meta.getValue("char_bits").toInt()
        require(idBits == 21 && charBits == 16) {
            "unexpected packing in $dir/meta.txt (id_bits=$idBits char_bits=$charBits)"
        }
        countMode = meta["count_mode"] ?: "log11"
        BOS = V
        EOS = V + 1
        require(V + 2 <= (1 shl 21)) { "V+2=${V + 2} exceeds 21-bit ID range" }

        fun lutFor(metaKey: String): LongArray = when (countMode) {
            "log11" -> buildLogQLut(31, 2047, meta[metaKey]?.toLong() ?: 2047L)
            "log9" -> buildLogQLut(15, 511, meta[metaKey]?.toLong() ?: 511L)
            "log8" -> buildLogQLut(15, 255, meta[metaKey]?.toLong() ?: 255L)
            else -> throw IllegalArgumentException("unsupported count_mode=$countMode in $dir/meta.txt")
        }

        val randomMappedList = ArrayList<Mapped>(28)
        fun openRandomMapped(f: File, cold: Boolean = false): Mapped {
            val m = openMapped(f)
            randomMappedList.add(m)
            if (cold) coldMappedList.add(m)
            return m
        }

        // 語彙・1-gram 固定テーブル
        vocab = VocabV2(File(dir, "vocab.fc"))
        uniTable = UniV2(File(dir, "uni.v2"))
        dfDelta = BlockSparseU64(File(dir, "df.v2"))

        // wng
        val w1File = File(dir, "w1.off.ef")
        hasWng = w1File.isFile
        if (hasWng) {
            w1Off = EF(openRandomMapped(w1File), 0L)
            w2Id = PEF(openRandomMapped(File(dir, "w2.id.pef")))
            w2Cnt = HuffCount(openRandomMapped(File(dir, "w2.cnt")))
            w2Child = EF(openRandomMapped(File(dir, "w2.child.ef")), 0L)
            w3Base = EF(openRandomMapped(File(dir, "w3.base.ef"), cold = true), 0L)
            w3Id = PEF(openRandomMapped(File(dir, "w3.id.pef"), cold = true))
            w3Cnt = HuffCount(openRandomMapped(File(dir, "w3.cnt"), cold = true))
            w2Lut = lutFor("log_max_w2")
            w3Lut = lutFor("log_max_w3")
        } else {
            w1Off = null; w2Id = null; w2Cnt = null; w2Child = null
            w3Base = null; w3Id = null; w3Cnt = null; w2Lut = null; w3Lut = null
        }

        // cwn
        val cw1File = File(dir, "cw1.off.ef")
        val cwn1File = File(dir, "cwn1.v2")
        hasCwn = cw1File.isFile && cwn1File.isFile
        if (hasCwn) {
            val c1t = BlockSparseU64(cwn1File)
            cwn1Table = c1t
            cw1Off = EF(openRandomMapped(cw1File), 0L)
            cw2Id = PEF(openRandomMapped(File(dir, "cw2.id.pef")))
            cw2Cnt = HuffCount(openRandomMapped(File(dir, "cw2.cnt")))
            cw2Child = EF(openRandomMapped(File(dir, "cw2.child.ef")), 0L)
            cw3Base = EF(openRandomMapped(File(dir, "cw3.base.ef"), cold = true), 0L)
            cw3Id = PEF(openRandomMapped(File(dir, "cw3.id.pef"), cold = true))
            cw3Cnt = HuffCount(openRandomMapped(File(dir, "cw3.cnt"), cold = true))
            cw2Lut = lutFor("log_max_cw2")
            cw3Lut = lutFor("log_max_cw3")
            val explicitTotal = meta["cword_total"]?.toLongOrNull()?.takeIf { it > 0L }
            cwnTotal = explicitTotal ?: run {
                var ct = 0L
                for (i in 0 until c1t.n) if (i != BOS) ct += c1t.get(i)
                ct
            }
        } else {
            cwn1Table = null; cw1Off = null; cw2Id = null; cw2Cnt = null; cw2Child = null
            cw3Base = null; cw3Id = null; cw3Cnt = null; cw2Lut = null; cw3Lut = null
            cwnTotal = 0L
        }

        // chr
        val charsFile = File(dir, "chars.bin")
        hasChr = charsFile.isFile
        if (hasChr) {
            val chars = readInts(charsFile)
            charCountM = chars.size
            require(charCountM < 65535) { "chars=$charCountM exceeds 16-bit sentinel budget" }
            for (i in chars.indices) {
                val cp = chars[i]
                if (cp in 0..65535) bmpCharId[cp] = i else nonBmpCharId[cp] = i
            }
            c1Count = readLongs(File(dir, "c1.cnt"))
            c1Child = EF(openRandomMapped(File(dir, "c1.child.ef")), 0L)
            c2Id = PEF(openRandomMapped(File(dir, "c2.id.pef")))
            c2Cnt = HuffCount(openRandomMapped(File(dir, "c2.cnt")))
            c2Child = EF(openRandomMapped(File(dir, "c2.child.ef")), 0L)
            c3Base = EF(openRandomMapped(File(dir, "c3.base.ef")), 0L)
            c3Id = PEF(openRandomMapped(File(dir, "c3.id.pef")))
            c3Cnt = HuffCount(openRandomMapped(File(dir, "c3.cnt")))
            c3Child = EF(openRandomMapped(File(dir, "c3.child.ef")), 0L)
            c4Base = EF(openRandomMapped(File(dir, "c4.base.ef"), cold = true), 0L)
            c4Id = PEF(openRandomMapped(File(dir, "c4.id.pef"), cold = true))
            c4Cnt = HuffCount(openRandomMapped(File(dir, "c4.cnt"), cold = true))
            charLut = lutFor("log_max_char")
        } else {
            charCountM = 0
            c1Count = LongArray(0)
            c1Child = null; c2Id = null; c2Cnt = null; c2Child = null
            c3Base = null; c3Id = null; c3Cnt = null; c3Child = null
            c4Base = null; c4Id = null; c4Cnt = null; charLut = null
        }

        // word2vec (対称 1 本圧縮 w2v_which=sym 専用、vec.row なし; svdp5_nf4 / nf4 / int8)
        val w2vMode = meta["w2v_mode"] ?: "none"
        val w2vWhich = meta["w2v_which"] ?: "none"
        if (w2vWhich == "sym" && w2vMode != "none" && dim > 0 && vecs > 0) {
            vecInStore = openVecStore(dir, w2vMode, dim) { f -> openRandomMapped(f, cold = true) }
            require(vecInStore != null) { "w2v_which=sym requires vec_in ($w2vMode) in $dir" }
            val signFile = File(dir, "vec_sym.sign")
            require(signFile.isFile) { "w2v_which=sym requires vec_sym.sign in $dir" }
            require(signFile.length() == dim.toLong() * 4L) {
                "vec_sym.sign byte length=${signFile.length()} != dim*4 (${dim * 4}) in $dir"
            }
            val sign = readFloats(signFile)
            require(sign.size == dim) { "vec_sym.sign len=${sign.size} != dim=$dim in $dir" }
            for (i in sign.indices) {
                val v = sign[i]
                require(v == 1.0f || v == -1.0f) { "vec_sym.sign[$i]=$v must be +1 or -1 in $dir" }
            }
            vecSymSign = sign
        } else {
            require(w2vWhich != "sym") { "w2v_which=sym specified in $dir/meta.txt but vecs/dim/mode invalid" }
            vecInStore = null
            vecSymSign = null
        }
        hasVecIn = vecInStore != null
        hasVecSym = vecInStore != null && vecSymSign != null
        hasVecOut = hasVecSym

        // 巨大ランダムアクセス mmap へ MADV_RANDOM を適用 (先読み 128KB -> 4KB 抑制)
        var advApplied = 0
        var advBuffers = 0
        var advBytes = 0L
        for (m in randomMappedList) {
            advBuffers += m.bufferCount
            advBytes += m.bytes
            advApplied += m.madviseRandom()
        }
        madviseSummary =
            "madvise(MADV_RANDOM): jni=${JasmineConversionNativeMadvise.available} applied=$advApplied/$advBuffers " +
                "bytes=${advBytes / (1024 * 1024)}MiB coldFiles=${coldMappedList.size}"

        uniTotal = uniTable.totalSum.toDouble()
        tokens = uniTable.totalSum + N
    }

    private fun vocabIdCached(normed: String, cacheMiss: Boolean = true): Int {
        if (!cacheEnabled) return vocab.id(normed)
        val tc = getCache()
        val slot = normed.hashCode() and TableCache.VOCAB_MASK
        val k = tc.vocabKeys[slot]
        if (k != null && k == normed) return tc.vocabVals[slot]
        val v = vocab.id(normed)
        if (v >= 0 || cacheMiss) {
            tc.vocabKeys[slot] = normed
            tc.vocabVals[slot] = v
        }
        return v
    }

    /** 表記 → 語の番号 (数字は 0 にまとめて引く)。なければ -1。 */
    fun id(word: String): Int {
        val p = profiler
        if (p == null) return vocabIdCached(numClass(word))
        val t0 = System.nanoTime()
        val r = vocabIdCached(numClass(word))
        p.vocabIdNs += System.nanoTime() - t0; p.vocabIdCalls++
        return r
    }

    /** normWord 適用済み表記 → 語の番号 (cwn 用)。 */
    fun cwnId(normW: String): Int = when (normW) {
        CWN_BOS_TOK -> BOS
        CWN_EOS_TOK -> EOS
        else -> {
            val p = profiler
            if (p == null) vocabIdCached(normW) else {
                val t0 = System.nanoTime()
                val r = vocabIdCached(normW)
                p.vocabIdNs += System.nanoTime() - t0; p.vocabIdCalls++
                r
            }
        }
    }

    fun uni(id: Int): Long {
        val p = profiler ?: return uniTable.get(id)
        val t0 = System.nanoTime()
        val r = uniTable.get(id)
        p.uniDfCwn1Ns += System.nanoTime() - t0; p.uniDfCwn1Calls++
        return r
    }

    private fun dfRaw(id: Int): Long {
        if (!cacheEnabled) return uniTable.get(id) - dfDelta.get(id)
        val tc = getCache()
        val slot = id and TableCache.U1_MASK
        if (tc.dfKeys[slot] == id) return tc.dfVals[slot]
        val v = uniTable.get(id) - dfDelta.get(id)
        tc.dfKeys[slot] = id
        tc.dfVals[slot] = v
        return v
    }

    fun df(id: Int): Long {
        val p = profiler ?: return dfRaw(id)
        val t0 = System.nanoTime()
        val r = dfRaw(id)
        p.uniDfCwn1Ns += System.nanoTime() - t0; p.uniDfCwn1Calls++
        return r
    }

    // ---- wng (キャッシュ付き内部ヘルパー: 位置・順位・回数を一括メモ化) ----

    /** w2 (a, b) のキャッシュスロット index を返す (-1 は範囲外)。pos/rank/cnt は tc.w2* に格納済み。 */
    private fun lookupW2Slot(tc: TableCache, a: Int, b: Int): Int {
        val key = (a.toLong() shl 21) or b.toLong()
        val slot = mix64(key) and TableCache.NG_MASK
        if (tc.w2Keys[slot] == key) return slot
        val off = w1Off!!
        val p1 = off.select1Pos(a.toLong())
        val lo = off.valueAt(a.toLong(), p1)
        val hi = off.nextValueAfter(a.toLong(), p1)
        val pos = if (lo < hi) w2Id!!.find(lo, hi, a.toLong() * (V + 2L) + b.toLong()) else -1L
        val rank = if (pos >= 0L) pos - lo else -1L
        val cnt = if (pos >= 0L) w2Lut!![w2Cnt!!.get(pos)] else 0L
        tc.w2Keys[slot] = key
        tc.w2Pos[slot] = pos
        tc.w2Rank[slot] = rank
        tc.w2Cnt[slot] = cnt
        return slot
    }

    /** 語 2-gram の位置 (見つからなければ -1)。 */
    fun bigramPos(a: Int, b: Int): Long {
        if (!hasWng || a < 0 || b < 0 || a >= V + 2 || b >= V + 2) return -1L
        if (cacheEnabled) {
            val tc = getCache()
            return tc.w2Pos[lookupW2Slot(tc, a, b)]
        }
        val off = w1Off!!
        val p1 = off.select1Pos(a.toLong())
        val lo = off.valueAt(a.toLong(), p1)
        val hi = off.nextValueAfter(a.toLong(), p1)
        if (lo >= hi) return -1L
        return w2Id!!.find(lo, hi, a.toLong() * (V + 2L) + b.toLong())
    }

    /** bigramPos が返した位置から 2-gram 回数を復号する (注意: (BOS,BOS) は N ではなく量子化値を返す。通常は bigram() を使用)。 */
    fun bigramCountAt(pos: Long): Long = if (pos < 0L) 0L else w2Lut!![w2Cnt!!.get(pos)]

    /** 隣り合う語の組の回数 (語の木の 2 段目)。どちらかが知らない語 (-1) なら 0。 */
    fun bigram(a: Int, b: Int): Long {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val res = if (!hasWng || a < 0 || b < 0 || a >= V + 2 || b >= V + 2) 0L
        else if (a == BOS && b == BOS) N
        else if (cacheEnabled) {
            val tc = getCache()
            tc.w2Cnt[lookupW2Slot(tc, a, b)]
        } else {
            val p = bigramPos(a, b)
            if (p < 0L) 0L else w2Lut!![w2Cnt!!.get(p)]
        }
        if (pr != null) { pr.wngNs += System.nanoTime() - t0; pr.wngCalls++ }
        return res
    }

    /** 既知の (a, b) 位置 abPos を再利用して語 3-gram の回数を引く。 */
    fun trigramWithAbPos(b: Int, c: Int, abPos: Long): Long {
        if (!hasWng || abPos < 0L || b < 0 || c < 0 || b >= V + 2 || c >= V + 2) return 0L
        val w2c = w2Child!!
        val p1 = w2c.select1Pos(abPos)
        val lo = w2c.valueAt(abPos, p1)
        val hi = w2c.nextValueAfter(abPos, p1)
        if (lo >= hi) return 0L
        val rank: Long
        if (cacheEnabled) {
            val tc = getCache()
            rank = tc.w2Rank[lookupW2Slot(tc, b, c)]
            if (rank < 0L) return 0L
        } else {
            val off = w1Off!!
            val bp1 = off.select1Pos(b.toLong())
            val bLo = off.valueAt(b.toLong(), bp1)
            val bHi = off.nextValueAfter(b.toLong(), bp1)
            if (bLo >= bHi) return 0L
            val bcPos = w2Id!!.find(bLo, bHi, b.toLong() * (V + 2L) + c.toLong())
            if (bcPos < 0L) return 0L
            rank = bcPos - bLo
        }
        val base = w3Base!!.get(abPos)
        val q = w3Id!!.find(lo, hi, base + rank)
        return if (q < 0L) 0L else w3Lut!![w3Cnt!!.get(q)]
    }

    /** 語 3-gram 用: (a,b) と (b,c) の位置を 1 回ずつだけ引き、out = [c(a,b,c), c(a,b), c(b,c)] を格納する。 */
    fun wordTriAndBiCounts(a: Int, b: Int, c: Int, out: LongArray) {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        out[0] = 0L; out[1] = 0L; out[2] = 0L
        if (!hasWng) {
            if (pr != null) { pr.wngNs += System.nanoTime() - t0; pr.wngCalls++ }
            return
        }
        val bound = V + 2
        if (cacheEnabled) {
            val tc = getCache()
            var abPos = -1L
            if (a in 0 until bound && b in 0 until bound) {
                val sAb = lookupW2Slot(tc, a, b)
                abPos = tc.w2Pos[sAb]
                out[1] = if (a == BOS && b == BOS) N else tc.w2Cnt[sAb]
            }
            var bcRank = -1L
            if (b in 0 until bound && c in 0 until bound) {
                val sBc = lookupW2Slot(tc, b, c)
                bcRank = tc.w2Rank[sBc]
                out[2] = if (b == BOS && c == BOS) N else tc.w2Cnt[sBc]
            }
            if (a == BOS && b == BOS && c == BOS) {
                out[0] = N
            } else if (abPos >= 0L && bcRank >= 0L) {
                val triKey = (a.toLong() shl 42) or (b.toLong() shl 21) or c.toLong()
                val sTri = mix64(triKey) and TableCache.NG_MASK
                if (tc.w3Keys[sTri] == triKey) {
                    out[0] = tc.w3Cnt[sTri]
                } else {
                    var cnt = 0L
                    val w2c = w2Child!!
                    val p1 = w2c.select1Pos(abPos)
                    val lo = w2c.valueAt(abPos, p1)
                    val hi = w2c.nextValueAfter(abPos, p1)
                    if (lo < hi) {
                        val q = w3Id!!.find(lo, hi, w3Base!!.get(abPos) + bcRank)
                        if (q >= 0L) cnt = w3Lut!![w3Cnt!!.get(q)]
                    }
                    tc.w3Keys[sTri] = triKey
                    tc.w3Cnt[sTri] = cnt
                    out[0] = cnt
                }
            }
        } else {
            val w2id = w2Id!!
            val off = w1Off!!
            val w2l = w2Lut!!
            val w2cnt = w2Cnt!!

            var abPos = -1L
            if (a in 0 until bound && b in 0 until bound) {
                val p1 = off.select1Pos(a.toLong())
                val lo = off.valueAt(a.toLong(), p1)
                val hi = off.nextValueAfter(a.toLong(), p1)
                if (lo < hi) abPos = w2id.find(lo, hi, a.toLong() * bound.toLong() + b.toLong())
                out[1] = if (a == BOS && b == BOS) N else if (abPos >= 0L) w2l[w2cnt.get(abPos)] else 0L
            }

            var bcPos = -1L
            var bcRank = -1L
            if (b in 0 until bound && c in 0 until bound) {
                val p1 = off.select1Pos(b.toLong())
                val bLo = off.valueAt(b.toLong(), p1)
                val bHi = off.nextValueAfter(b.toLong(), p1)
                if (bLo < bHi) {
                    bcPos = w2id.find(bLo, bHi, b.toLong() * bound.toLong() + c.toLong())
                    if (bcPos >= 0L) bcRank = bcPos - bLo
                }
                out[2] = if (b == BOS && c == BOS) N else if (bcPos >= 0L) w2l[w2cnt.get(bcPos)] else 0L
            }

            if (a == BOS && b == BOS && c == BOS) {
                out[0] = N
            } else if (abPos >= 0L && bcRank >= 0L) {
                val w2c = w2Child!!
                val p1 = w2c.select1Pos(abPos)
                val lo = w2c.valueAt(abPos, p1)
                val hi = w2c.nextValueAfter(abPos, p1)
                if (lo < hi) {
                    val q = w3Id!!.find(lo, hi, w3Base!!.get(abPos) + bcRank)
                    if (q >= 0L) out[0] = w3Lut!![w3Cnt!!.get(q)]
                }
            }
        }
        if (pr != null) { pr.wngNs += System.nanoTime() - t0; pr.wngCalls++ }
    }

    /** 語の 3-gram の回数 (語の木の 3 段目。(BOS,BOS,BOS) は N)。 */
    fun trigram(a: Int, b: Int, c: Int): Long {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val bound = V + 2
        val res: Long
        if (!hasWng || a < 0 || b < 0 || c < 0 || a >= bound || b >= bound || c >= bound) {
            res = 0L
        } else if (a == BOS && b == BOS && c == BOS) {
            res = N
        } else if (cacheEnabled) {
            val tc = getCache()
            val triKey = (a.toLong() shl 42) or (b.toLong() shl 21) or c.toLong()
            val sTri = mix64(triKey) and TableCache.NG_MASK
            if (tc.w3Keys[sTri] == triKey) {
                res = tc.w3Cnt[sTri]
            } else {
                val abPos = tc.w2Pos[lookupW2Slot(tc, a, b)]
                val cnt = if (abPos < 0L) 0L else {
                    val bcRank = tc.w2Rank[lookupW2Slot(tc, b, c)]
                    if (bcRank < 0L) 0L else {
                        val w2c = w2Child!!
                        val p1 = w2c.select1Pos(abPos)
                        val lo = w2c.valueAt(abPos, p1)
                        val hi = w2c.nextValueAfter(abPos, p1)
                        if (lo >= hi) 0L else {
                            val q = w3Id!!.find(lo, hi, w3Base!!.get(abPos) + bcRank)
                            if (q < 0L) 0L else w3Lut!![w3Cnt!!.get(q)]
                        }
                    }
                }
                tc.w3Keys[sTri] = triKey
                tc.w3Cnt[sTri] = cnt
                res = cnt
            }
        } else {
            val abPos = bigramPos(a, b)
            res = trigramWithAbPos(b, c, abPos)
        }
        if (pr != null) { pr.wngNs += System.nanoTime() - t0; pr.wngCalls++ }
        return res
    }

    // ---- cwn (キャッシュ付き内部ヘルパー: Pair ボクシング排除) ----

    /** 内容語 1-gram 回数 (BOS は N、EOS は cwn1[V+1])。 */
    fun cwn1Count(id: Int): Long {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val res = if (!hasCwn || id < 0) 0L
        else if (id == BOS) N
        else {
            val tbl = cwn1Table
            if (tbl == null || id >= tbl.n) 0L
            else if (cacheEnabled) {
                val tc = getCache()
                val slot = id and TableCache.U1_MASK
                if (tc.cwn1Keys[slot] == id) tc.cwn1Vals[slot] else {
                    val v = tbl.get(id)
                    tc.cwn1Keys[slot] = id
                    tc.cwn1Vals[slot] = v
                    v
                }
            } else tbl.get(id)
        }
        if (pr != null) { pr.uniDfCwn1Ns += System.nanoTime() - t0; pr.uniDfCwn1Calls++ }
        return res
    }

    private fun lookupCw2Slot(tc: TableCache, a: Int, b: Int): Int {
        val key = (a.toLong() shl 21) or b.toLong()
        val slot = mix64(key) and TableCache.NG_MASK
        if (tc.cw2Keys[slot] == key) return slot
        val off = cw1Off!!
        val p1 = off.select1Pos(a.toLong())
        val lo = off.valueAt(a.toLong(), p1)
        val hi = off.nextValueAfter(a.toLong(), p1)
        val pos = if (lo < hi) cw2Id!!.find(lo, hi, a.toLong() * (V + 2L) + b.toLong()) else -1L
        val rank = if (pos >= 0L) pos - lo else -1L
        val cnt = if (pos >= 0L) cw2Lut!![cw2Cnt!!.get(pos)] else 0L
        tc.cw2Keys[slot] = key
        tc.cw2Pos[slot] = pos
        tc.cw2Rank[slot] = rank
        tc.cw2Cnt[slot] = cnt
        return slot
    }

    /** 内容語 2-gram 回数 ((BOS, BOS) は N)。 */
    fun cwn2Count(a: Int, b: Int): Long {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val bound = V + 2
        val res = if (!hasCwn || a < 0 || b < 0 || a >= bound || b >= bound) 0L
        else if (a == BOS && b == BOS) N
        else if (cacheEnabled) {
            val tc = getCache()
            tc.cw2Cnt[lookupCw2Slot(tc, a, b)]
        } else {
            val off = cw1Off!!
            val p1 = off.select1Pos(a.toLong())
            val lo = off.valueAt(a.toLong(), p1)
            val hi = off.nextValueAfter(a.toLong(), p1)
            val pos = if (lo < hi) cw2Id!!.find(lo, hi, a.toLong() * bound.toLong() + b.toLong()) else -1L
            if (pos < 0L) 0L else cw2Lut!![cw2Cnt!!.get(pos)]
        }
        if (pr != null) { pr.cwnNs += System.nanoTime() - t0; pr.cwnCalls++ }
        return res
    }

    /** 内容語 3-gram 回数 ((BOS, BOS, BOS) は N)。 */
    fun cwn3Count(a: Int, b: Int, c: Int): Long {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val bound = V + 2
        var res = 0L
        if (hasCwn && a in 0 until bound && b in 0 until bound && c in 0 until bound) {
            if (a == BOS && b == BOS && c == BOS) {
                res = N
            } else if (cacheEnabled) {
                val tc = getCache()
                val triKey = (a.toLong() shl 42) or (b.toLong() shl 21) or c.toLong()
                val sTri = mix64(triKey) and TableCache.NG_MASK
                if (tc.cw3Keys[sTri] == triKey) {
                    res = tc.cw3Cnt[sTri]
                } else {
                    val abPos = tc.cw2Pos[lookupCw2Slot(tc, a, b)]
                    var cnt = 0L
                    if (abPos >= 0L) {
                        val bcRank = tc.cw2Rank[lookupCw2Slot(tc, b, c)]
                        if (bcRank >= 0L) {
                            val c2c = cw2Child!!
                            val p1 = c2c.select1Pos(abPos)
                            val lo = c2c.valueAt(abPos, p1)
                            val hi = c2c.nextValueAfter(abPos, p1)
                            if (lo < hi) {
                                val q = cw3Id!!.find(lo, hi, cw3Base!!.get(abPos) + bcRank)
                                if (q >= 0L) cnt = cw3Lut!![cw3Cnt!!.get(q)]
                            }
                        }
                    }
                    tc.cw3Keys[sTri] = triKey
                    tc.cw3Cnt[sTri] = cnt
                    res = cnt
                }
            } else {
                val off = cw1Off!!
                val p1a = off.select1Pos(a.toLong())
                val aLo = off.valueAt(a.toLong(), p1a)
                val aHi = off.nextValueAfter(a.toLong(), p1a)
                val abPos = if (aLo < aHi) cw2Id!!.find(aLo, aHi, a.toLong() * bound.toLong() + b.toLong()) else -1L
                if (abPos >= 0L) {
                    val c2c = cw2Child!!
                    val p1 = c2c.select1Pos(abPos)
                    val lo = c2c.valueAt(abPos, p1)
                    val hi = c2c.nextValueAfter(abPos, p1)
                    if (lo < hi) {
                        val p1b = off.select1Pos(b.toLong())
                        val bLo = off.valueAt(b.toLong(), p1b)
                        val bHi = off.nextValueAfter(b.toLong(), p1b)
                        val bcPos = if (bLo < bHi) cw2Id!!.find(bLo, bHi, b.toLong() * bound.toLong() + c.toLong()) else -1L
                        if (bcPos >= 0L) {
                            val q = cw3Id!!.find(lo, hi, cw3Base!!.get(abPos) + (bcPos - bLo))
                            if (q >= 0L) res = cw3Lut!![cw3Cnt!!.get(q)]
                        }
                    }
                }
            }
        }
        if (pr != null) { pr.cwnNs += System.nanoTime() - t0; pr.cwnCalls++ }
        return res
    }

    /** 内容語 3-gram 用: (a,b) と (b,c) を 1 回ずつ引き、out = [c(a,b,c), c(a,b), c(b,c)] を格納する。 */
    fun cwnTriAndBiCounts(a: Int, b: Int, c: Int, out: LongArray) {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        out[0] = 0L; out[1] = 0L; out[2] = 0L
        if (!hasCwn) {
            if (pr != null) { pr.cwnNs += System.nanoTime() - t0; pr.cwnCalls++ }
            return
        }
        val bound = V + 2
        if (cacheEnabled) {
            val tc = getCache()
            var abPos = -1L
            if (a in 0 until bound && b in 0 until bound) {
                val sAb = lookupCw2Slot(tc, a, b)
                abPos = tc.cw2Pos[sAb]
                out[1] = if (a == BOS && b == BOS) N else tc.cw2Cnt[sAb]
            }
            var bcRank = -1L
            if (b in 0 until bound && c in 0 until bound) {
                val sBc = lookupCw2Slot(tc, b, c)
                bcRank = tc.cw2Rank[sBc]
                out[2] = if (b == BOS && c == BOS) N else tc.cw2Cnt[sBc]
            }
            if (a == BOS && b == BOS && c == BOS) {
                out[0] = N
            } else if (abPos >= 0L && bcRank >= 0L) {
                val triKey = (a.toLong() shl 42) or (b.toLong() shl 21) or c.toLong()
                val sTri = mix64(triKey) and TableCache.NG_MASK
                if (tc.cw3Keys[sTri] == triKey) {
                    out[0] = tc.cw3Cnt[sTri]
                } else {
                    var cnt = 0L
                    val c2c = cw2Child!!
                    val p1 = c2c.select1Pos(abPos)
                    val lo = c2c.valueAt(abPos, p1)
                    val hi = c2c.nextValueAfter(abPos, p1)
                    if (lo < hi) {
                        val q = cw3Id!!.find(lo, hi, cw3Base!!.get(abPos) + bcRank)
                        if (q >= 0L) cnt = cw3Lut!![cw3Cnt!!.get(q)]
                    }
                    tc.cw3Keys[sTri] = triKey
                    tc.cw3Cnt[sTri] = cnt
                    out[0] = cnt
                }
            }
        } else {
            val cw2id = cw2Id!!
            val off = cw1Off!!
            val cw2l = cw2Lut!!
            val cw2cnt = cw2Cnt!!

            var abPos = -1L
            if (a in 0 until bound && b in 0 until bound) {
                val p1 = off.select1Pos(a.toLong())
                val lo = off.valueAt(a.toLong(), p1)
                val hi = off.nextValueAfter(a.toLong(), p1)
                if (lo < hi) abPos = cw2id.find(lo, hi, a.toLong() * bound.toLong() + b.toLong())
                out[1] = if (a == BOS && b == BOS) N else if (abPos >= 0L) cw2l[cw2cnt.get(abPos)] else 0L
            }

            var bcPos = -1L
            var bcRank = -1L
            if (b in 0 until bound && c in 0 until bound) {
                val p1 = off.select1Pos(b.toLong())
                val bLo = off.valueAt(b.toLong(), p1)
                val bHi = off.nextValueAfter(b.toLong(), p1)
                if (bLo < bHi) {
                    bcPos = cw2id.find(bLo, bHi, b.toLong() * bound.toLong() + c.toLong())
                    if (bcPos >= 0L) bcRank = bcPos - bLo
                }
                out[2] = if (b == BOS && c == BOS) N else if (bcPos >= 0L) cw2l[cw2cnt.get(bcPos)] else 0L
            }

            if (a == BOS && b == BOS && c == BOS) {
                out[0] = N
            } else if (abPos >= 0L && bcRank >= 0L) {
                val c2c = cw2Child!!
                val p1 = c2c.select1Pos(abPos)
                val lo = c2c.valueAt(abPos, p1)
                val hi = c2c.nextValueAfter(abPos, p1)
                if (lo < hi) {
                    val q = cw3Id!!.find(lo, hi, cw3Base!!.get(abPos) + bcRank)
                    if (q >= 0L) out[0] = cw3Lut!![cw3Cnt!!.get(q)]
                }
            }
        }
        if (pr != null) { pr.cwnNs += System.nanoTime() - t0; pr.cwnCalls++ }
    }

    /** Pack v2 では pair テーブル廃止済み。常に 0。 */
    fun pair(a: Int, b: Int): Long = 0L

    // ---- chr (キャッシュ付き内部ヘルパー) ----

    /** コードポイント → 文字の番号 (頻度降順 0..chars-1)。表にない文字は -1。 */
    fun charId(codePoint: Int): Int =
        if (codePoint in 0..65535) bmpCharId[codePoint] else nonBmpCharId[codePoint] ?: -1

    private fun lookupC2Slot(tc: TableCache, a: Int, b: Int): Int {
        val key = (a.toLong() shl 16) or b.toLong()
        val slot = mix64(key) and TableCache.C2_MASK
        if (tc.c2Keys[slot] == key) return slot
        val c1c = c1Child!!
        val p1 = c1c.select1Pos(a.toLong())
        val lo = c1c.valueAt(a.toLong(), p1)
        val hi = c1c.nextValueAfter(a.toLong(), p1)
        val pos = if (lo < hi) c2Id!!.find(lo, hi, a.toLong() * charCountM.toLong() + b.toLong()) else -1L
        val rank = if (pos >= 0L) pos - lo else -1L
        val cnt = if (pos >= 0L) charLut!![c2Cnt!!.get(pos)] else 0L
        tc.c2Keys[slot] = key
        tc.c2Pos[slot] = pos
        tc.c2Rank[slot] = rank
        tc.c2Cnt[slot] = cnt
        return slot
    }

    private fun lookupC3Slot(tc: TableCache, a: Int, b: Int, c: Int): Int {
        val key = (a.toLong() shl 32) or (b.toLong() shl 16) or c.toLong()
        val slot = mix64(key) and TableCache.NG_MASK
        if (tc.c3Keys[slot] == key) return slot
        val abPos = tc.c2Pos[lookupC2Slot(tc, a, b)]
        var pos = -1L
        var rank = -1L
        var cnt = 0L
        if (abPos >= 0L) {
            val bcRank = tc.c2Rank[lookupC2Slot(tc, b, c)]
            if (bcRank >= 0L) {
                val c2c = c2Child!!
                val p1 = c2c.select1Pos(abPos)
                val lo = c2c.valueAt(abPos, p1)
                val hi = c2c.nextValueAfter(abPos, p1)
                if (lo < hi) {
                    pos = c3Id!!.find(lo, hi, c3Base!!.get(abPos) + bcRank)
                    if (pos >= 0L) {
                        rank = pos - lo
                        cnt = charLut!![c3Cnt!!.get(pos)]
                    }
                }
            }
        }
        tc.c3Keys[slot] = key
        tc.c3Pos[slot] = pos
        tc.c3Rank[slot] = rank
        tc.c3Cnt[slot] = cnt
        return slot
    }

    private fun lookupC4Count(tc: TableCache, a: Int, b: Int, c: Int, d: Int): Long {
        val key = (a.toLong() shl 48) or (b.toLong() shl 32) or (c.toLong() shl 16) or d.toLong()
        val slot = mix64(key) and TableCache.NG_MASK
        if (tc.c4Keys[slot] == key) return tc.c4Cnt[slot]
        val abcPos = tc.c3Pos[lookupC3Slot(tc, a, b, c)]
        var cnt = 0L
        if (abcPos >= 0L) {
            val bcdRank = tc.c3Rank[lookupC3Slot(tc, b, c, d)]
            if (bcdRank >= 0L) {
                val c3c = c3Child!!
                val p1 = c3c.select1Pos(abcPos)
                val lo = c3c.valueAt(abcPos, p1)
                val hi = c3c.nextValueAfter(abcPos, p1)
                if (lo < hi) {
                    val p4 = c4Id!!.find(lo, hi, c4Base!!.get(abcPos) + bcdRank)
                    if (p4 >= 0L) cnt = charLut!![c4Cnt!!.get(p4)]
                }
            }
        }
        tc.c4Keys[slot] = key
        tc.c4Cnt[slot] = cnt
        return cnt
    }

    private fun c2PosRaw(a: Int, b: Int): Long {
        val c1c = c1Child!!
        val p1 = c1c.select1Pos(a.toLong())
        val lo = c1c.valueAt(a.toLong(), p1)
        val hi = c1c.nextValueAfter(a.toLong(), p1)
        if (lo >= hi) return -1L
        return c2Id!!.find(lo, hi, a.toLong() * charCountM.toLong() + b.toLong())
    }

    private fun c2RankRaw(a: Int, b: Int): Long {
        val c1c = c1Child!!
        val p1 = c1c.select1Pos(a.toLong())
        val lo = c1c.valueAt(a.toLong(), p1)
        val hi = c1c.nextValueAfter(a.toLong(), p1)
        if (lo >= hi) return -1L
        val pos = c2Id!!.find(lo, hi, a.toLong() * charCountM.toLong() + b.toLong())
        return if (pos < 0L) -1L else pos - lo
    }

    private fun c3PosRaw(a: Int, b: Int, c: Int): Long {
        val p2 = c2PosRaw(a, b)
        if (p2 < 0L) return -1L
        val c2c = c2Child!!
        val p1 = c2c.select1Pos(p2)
        val lo = c2c.valueAt(p2, p1)
        val hi = c2c.nextValueAfter(p2, p1)
        if (lo >= hi) return -1L
        val bcRank = c2RankRaw(b, c)
        if (bcRank < 0L) return -1L
        return c3Id!!.find(lo, hi, c3Base!!.get(p2) + bcRank)
    }

    private fun c3RankRaw(a: Int, b: Int, c: Int): Long {
        val p2 = c2PosRaw(a, b)
        if (p2 < 0L) return -1L
        val c2c = c2Child!!
        val p1 = c2c.select1Pos(p2)
        val lo = c2c.valueAt(p2, p1)
        val hi = c2c.nextValueAfter(p2, p1)
        if (lo >= hi) return -1L
        val bcRank = c2RankRaw(b, c)
        if (bcRank < 0L) return -1L
        val pos = c3Id!!.find(lo, hi, c3Base!!.get(p2) + bcRank)
        return if (pos < 0L) -1L else pos - lo
    }

    /** ゼロアロケーション文字 1-gram 照会。 */
    fun charCount1(a: Int): Long {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val res = if (hasChr && a in 0 until charCountM) c1Count[a] else 0L
        if (pr != null) { pr.chrNs += System.nanoTime() - t0; pr.chrCalls++ }
        return res
    }

    /** ゼロアロケーション文字 2-gram 照会。 */
    fun charCount2(a: Int, b: Int): Long {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val res = if (!hasChr || a !in 0 until charCountM || b !in 0 until charCountM) 0L
        else if (cacheEnabled) {
            val tc = getCache()
            tc.c2Cnt[lookupC2Slot(tc, a, b)]
        } else {
            val p2 = c2PosRaw(a, b)
            if (p2 < 0L) 0L else charLut!![c2Cnt!!.get(p2)]
        }
        if (pr != null) { pr.chrNs += System.nanoTime() - t0; pr.chrCalls++ }
        return res
    }

    /** 文字の番号の並び ids[from, to) (1〜4 字) の回数。知らない文字 (-1) を含めば 0。 */
    fun charCount(ids: IntArray, from: Int, to: Int): Long {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val res = charCountImpl(ids, from, to)
        if (pr != null) { pr.chrNs += System.nanoTime() - t0; pr.chrCalls++ }
        return res
    }

    private fun charCountImpl(ids: IntArray, from: Int, to: Int): Long {
        if (!hasChr) return 0L
        val len = to - from
        if (len <= 0 || len > 4) return 0L
        for (i in from until to) if (ids[i] < 0 || ids[i] >= charCountM) return 0L
        if (cacheEnabled) {
            val tc = getCache()
            return when (len) {
                1 -> c1Count[ids[from]]
                2 -> tc.c2Cnt[lookupC2Slot(tc, ids[from], ids[from + 1])]
                3 -> tc.c3Cnt[lookupC3Slot(tc, ids[from], ids[from + 1], ids[from + 2])]
                else -> lookupC4Count(tc, ids[from], ids[from + 1], ids[from + 2], ids[from + 3])
            }
        }
        return when (len) {
            1 -> c1Count[ids[from]]
            2 -> {
                val p2 = c2PosRaw(ids[from], ids[from + 1])
                if (p2 < 0L) 0L else charLut!![c2Cnt!!.get(p2)]
            }
            3 -> {
                val p3 = c3PosRaw(ids[from], ids[from + 1], ids[from + 2])
                if (p3 < 0L) 0L else charLut!![c3Cnt!!.get(p3)]
            }
            else -> {
                val p3 = c3PosRaw(ids[from], ids[from + 1], ids[from + 2])
                if (p3 < 0L) return 0L
                val c3c = c3Child!!
                val p1 = c3c.select1Pos(p3)
                val lo = c3c.valueAt(p3, p1)
                val hi = c3c.nextValueAfter(p3, p1)
                if (lo >= hi) return 0L
                val bcdRank = c3RankRaw(ids[from + 1], ids[from + 2], ids[from + 3])
                if (bcdRank < 0L) return 0L
                val p4 = c4Id!!.find(lo, hi, c4Base!!.get(p3) + bcdRank)
                if (p4 < 0L) 0L else charLut!![c4Cnt!!.get(p4)]
            }
        }
    }

    /**
     * 文字 N-gram 窓の連続照会用スライド位置キャッシュ。
     * キャッシュ有効時はスレッドローカルキャッシュを直接引き、窓配列の確保コスト自体も最小化する。
     */
    inner class CharWindow(private val ids: IntArray) {
        private val len = ids.size
        private var p2: LongArray? = null
        private var r2: LongArray? = null
        private var p3: LongArray? = null
        private var r3: LongArray? = null

        private fun ensure2(s: Int): Long {
            var arr = p2
            if (arr == null) {
                arr = LongArray(len) { UNSET }; p2 = arr
                r2 = LongArray(len) { -1L }
            }
            val cached = arr[s]
            if (cached != UNSET) return cached
            if (!hasChr || s + 1 >= len) { arr[s] = -1L; return -1L }
            val a = ids[s]; val b = ids[s + 1]
            if (a < 0 || b < 0 || a >= charCountM || b >= charCountM) { arr[s] = -1L; return -1L }
            val c1c = c1Child!!
            val sp = c1c.select1Pos(a.toLong())
            val lo = c1c.valueAt(a.toLong(), sp)
            val hi = c1c.nextValueAfter(a.toLong(), sp)
            val pos = if (lo < hi) c2Id!!.find(lo, hi, a.toLong() * charCountM.toLong() + b.toLong()) else -1L
            arr[s] = pos
            r2!![s] = if (pos >= 0L) pos - lo else -1L
            return pos
        }

        private fun ensure3(s: Int): Long {
            var arr = p3
            if (arr == null) {
                arr = LongArray(len) { UNSET }; p3 = arr
                r3 = LongArray(len) { -1L }
            }
            val cached = arr[s]
            if (cached != UNSET) return cached
            if (!hasChr || s + 2 >= len) { arr[s] = -1L; return -1L }
            val abPos = ensure2(s)
            if (abPos < 0L) { arr[s] = -1L; return -1L }
            val bcPos = ensure2(s + 1)
            if (bcPos < 0L) { arr[s] = -1L; return -1L }
            val c2c = c2Child!!
            val sp = c2c.select1Pos(abPos)
            val lo = c2c.valueAt(abPos, sp)
            val hi = c2c.nextValueAfter(abPos, sp)
            val pos = if (lo < hi) c3Id!!.find(lo, hi, c3Base!!.get(abPos) + r2!![s + 1]) else -1L
            arr[s] = pos
            r3!![s] = if (pos >= 0L) pos - lo else -1L
            return pos
        }

        fun count(from: Int, to: Int): Long {
            val pr = profiler
            val t0 = if (pr != null) System.nanoTime() else 0L
            val res = countImpl(from, to)
            if (pr != null) { pr.chrNs += System.nanoTime() - t0; pr.chrCalls++ }
            return res
        }

        private fun countImpl(from: Int, to: Int): Long {
            if (!hasChr) return 0L
            val n = to - from
            if (cacheEnabled) {
                return when (n) {
                    1 -> {
                        val a = ids[from]
                        if (a in 0 until charCountM) c1Count[a] else 0L
                    }
                    2 -> {
                        val a = ids[from]; val b = ids[from + 1]
                        if (a !in 0 until charCountM || b !in 0 until charCountM) 0L
                        else {
                            val tc = getCache()
                            tc.c2Cnt[lookupC2Slot(tc, a, b)]
                        }
                    }
                    3 -> {
                        val a = ids[from]; val b = ids[from + 1]; val c = ids[from + 2]
                        if (a !in 0 until charCountM || b !in 0 until charCountM || c !in 0 until charCountM) 0L
                        else {
                            val tc = getCache()
                            tc.c3Cnt[lookupC3Slot(tc, a, b, c)]
                        }
                    }
                    4 -> {
                        val a = ids[from]; val b = ids[from + 1]; val c = ids[from + 2]; val d = ids[from + 3]
                        if (a !in 0 until charCountM || b !in 0 until charCountM || c !in 0 until charCountM || d !in 0 until charCountM) 0L
                        else lookupC4Count(getCache(), a, b, c, d)
                    }
                    else -> 0L
                }
            }
            return when (n) {
                1 -> {
                    val a = ids[from]
                    if (a in 0 until charCountM) c1Count[a] else 0L
                }
                2 -> {
                    val pos = ensure2(from)
                    if (pos < 0L) 0L else charLut!![c2Cnt!!.get(pos)]
                }
                3 -> {
                    val pos = ensure3(from)
                    if (pos < 0L) 0L else charLut!![c3Cnt!!.get(pos)]
                }
                4 -> {
                    val abcPos = ensure3(from)
                    if (abcPos < 0L) return 0L
                    val bcdPos = ensure3(from + 1)
                    if (bcdPos < 0L) return 0L
                    val c3c = c3Child!!
                    val sp = c3c.select1Pos(abcPos)
                    val lo = c3c.valueAt(abcPos, sp)
                    val hi = c3c.nextValueAfter(abcPos, sp)
                    if (lo >= hi) return 0L
                    val p4 = c4Id!!.find(lo, hi, c4Base!!.get(abcPos) + r3!![from + 1])
                    if (p4 < 0L) 0L else charLut!![c4Cnt!!.get(p4)]
                }
                else -> 0L
            }
        }
    }

    fun newCharWindow(ids: IntArray): CharWindow = CharWindow(ids)

    // ---- Word2Vec (1 語につき rawVector は最大 1 回のみ復元し、4 派生をキャッシュ共有) ----

    private fun getVecEntry(id: Int): VecEntry? {
        val store = vecInStore ?: return null
        if (id !in 0 until vecs) return null
        if (!cacheEnabled) {
            val raw = store.rawVector(id) ?: return null
            return VecEntry(raw)
        }
        val tc = getCache()
        val slot = id and TableCache.VEC_MASK
        if (tc.vecKeys[slot] == id) return tc.vecVals[slot]
        val raw = store.rawVector(id)
        val entry = if (raw != null) VecEntry(raw) else null
        tc.vecKeys[slot] = id
        tc.vecVals[slot] = entry
        return entry
    }

    /** 語の長さ 1 の W_in ベクトル (返却配列は読み取り専用)。 */
    fun vector(id: Int): FloatArray? {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val res = getVecEntry(id)?.unit()
        if (pr != null) { pr.w2vNs += System.nanoTime() - t0; pr.w2vCalls++ }
        return res
    }

    /** 語の非正規化 W_in ベクトル (返却配列は読み取り専用)。ない語・長さ 0 は null。 */
    fun vectorInRaw(id: Int): FloatArray? {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val res = getVecEntry(id)?.inRaw
        if (pr != null) { pr.w2vNs += System.nanoTime() - t0; pr.w2vCalls++ }
        return res
    }

    /** 語の長さ 1 の W_out ベクトル (対称 1 本圧縮: unit(W_in) ⊙ sign、返却配列は読み取り専用)。 */
    fun vectorOut(id: Int): FloatArray? {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val sign = vecSymSign
        val res = if (sign != null) getVecEntry(id)?.outUnit(sign) else null
        if (pr != null) { pr.w2vNs += System.nanoTime() - t0; pr.w2vCalls++ }
        return res
    }

    /** 語の非正規化 W_out ベクトル (対称 1 本圧縮: raw(W_in) ⊙ sign、返却配列は読み取り専用)。 */
    fun vectorOutRaw(id: Int): FloatArray? {
        val pr = profiler
        val t0 = if (pr != null) System.nanoTime() else 0L
        val sign = vecSymSign
        val res = if (sign != null) getVecEntry(id)?.outRaw(sign) else null
        if (pr != null) { pr.w2vNs += System.nanoTime() - t0; pr.w2vCalls++ }
        return res
    }

    /** 左文脈の区切りの語のコスト。辞書にない、回数 0、<X> は null。 */
    fun segCost(word: String): Double? {
        val c = segCostOrNaN(word)
        return if (c.isNaN()) null else c
    }

    /** segCost のボクシングなし版 (辞書不在・0 回・<X> は Double.NaN)。長い OOV 部分文字列で vocab キャッシュを汚染しない。 */
    fun segCostOrNaN(word: String): Double {
        val pr = profiler
        val cacheMiss = word.length <= 3
        val i = if (pr == null) vocabIdCached(word, cacheMiss) else {
            val t0 = System.nanoTime()
            val r = vocabIdCached(word, cacheMiss)
            pr.vocabIdNs += System.nanoTime() - t0; pr.vocabIdCalls++
            r
        }
        if (i < 0 || word == "<X>") return Double.NaN
        val u = uni(i)
        if (u <= 0L) return Double.NaN
        return -ln(u.toDouble() / uniTotal)
    }

    val unkSegCost: Double get() = -ln(0.1 / uniTotal)

    companion object {
        private const val UNSET = -2L
        const val CWN_BOS_TOK = "\u0001BOS"
        const val CWN_EOS_TOK = "\u0001EOS"

        private fun mix64(xIn: Long): Int {
            var x = xIn
            x = (x xor (x ushr 33)) * -0xae502812aa7333L
            x = (x xor (x ushr 33)) * -0x3b314601e57a13adL
            return (x xor (x ushr 33)).toInt()
        }

        /** 数字は 1 字ずつ 0 にまとめる (半角・全角とも)。 */
        fun numClass(s: String): String {
            var hasDigit = false
            for (i in 0 until s.length) {
                val c = s[i]
                if ((c in '0'..'9' && c != '0') || c in '０'..'９') {
                    hasDigit = true
                    break
                }
            }
            if (!hasDigit) return s
            val b = StringBuilder(s.length)
            for (i in 0 until s.length) {
                val c = s[i]
                b.append(if (isDigit(c)) '0' else c)
            }
            return b.toString()
        }

        /** cwn 用正規化: 半角/全角数字は '0' に、全角英字は半角英字に統一 (大文字小文字は維持)。 */
        fun normWord(s: String): String {
            var needs = false
            for (i in 0 until s.length) {
                val c = s[i]
                if ((c in '1'..'9') || (c in '０'..'９') || (c in 'Ａ'..'Ｚ') || (c in 'ａ'..'ｚ')) {
                    needs = true
                    break
                }
            }
            if (!needs) return s
            val b = StringBuilder(s.length)
            for (i in 0 until s.length) {
                when (val c = s[i]) {
                    in '0'..'9', in '０'..'９' -> b.append('0')
                    in 'Ａ'..'Ｚ' -> b.append(('A'.code + (c.code - 'Ａ'.code)).toChar())
                    in 'ａ'..'ｚ' -> b.append(('a'.code + (c.code - 'ａ'.code)).toChar())
                    else -> b.append(c)
                }
            }
            return b.toString()
        }

        private fun isDigit(c: Char) = c in '0'..'9' || c in '０'..'９'

        /** quant.go の newLogQSpec とビット一致する復元テーブル。 */
        fun buildLogQLut(exactMax: Int, maxCode: Int, maxCountIn: Long): LongArray {
            val maxCount = maxOf(maxCountIn, maxCode.toLong())
            val logMin = ln((exactMax + 1).toDouble())
            val logMax = ln(maxCount.toDouble())
            val span = logMax - logMin
            val steps = (maxCode - (exactMax + 1)).toDouble()
            val lut = LongArray(maxCode + 1)
            lut[0] = 0L
            for (i in 1..exactMax) lut[i] = i.toLong()
            for (code in (exactMax + 1)..maxCode) {
                val t = (code - (exactMax + 1)).toDouble() / steps
                val v = floor(exp(logMin + t * span) + 0.5).toLong()
                lut[code] = maxOf(v, (exactMax + 1).toLong())
            }
            return lut
        }
    }
}

// ================================================================ 軽量スレッドローカルキャッシュ & ベクトル派生コンテナ

private class VecEntry(val inRaw: FloatArray) {
    private var inUnitCache: FloatArray? = null
    private var inUnitDone = false
    private var outRawCache: FloatArray? = null
    private var outUnitCache: FloatArray? = null
    private var outUnitDone = false

    fun unit(): FloatArray? {
        if (!inUnitDone) {
            inUnitDone = true
            var s = 0f
            for (v in inRaw) s += v * v
            val n = sqrt(s.toDouble()).toFloat()
            if (n > 0f) {
                val d = maxOf(n, 1e-8f)
                val u = FloatArray(inRaw.size)
                for (i in inRaw.indices) u[i] = inRaw[i] / d
                inUnitCache = u
            }
        }
        return inUnitCache
    }

    fun outRaw(sign: FloatArray): FloatArray {
        var r = outRawCache
        if (r == null) {
            r = FloatArray(inRaw.size)
            for (i in inRaw.indices) r[i] = inRaw[i] * sign[i]
            outRawCache = r
        }
        return r
    }

    fun outUnit(sign: FloatArray): FloatArray? {
        if (!outUnitDone) {
            outUnitDone = true
            val u = unit()
            if (u != null) {
                val o = FloatArray(u.size)
                for (i in u.indices) o[i] = u[i] * sign[i]
                outUnitCache = o
            }
        }
        return outUnitCache
    }
}

/** すべて固定長プリミティブ配列による 1-way ダイレクトマップキャッシュ (総メモリ ~11MB、アロケーションゼロ)。 */
private class TableCache {
    val vocabKeys = arrayOfNulls<String>(VOCAB_SIZE)
    val vocabVals = IntArray(VOCAB_SIZE)

    val dfKeys = IntArray(U1_SIZE) { -1 }
    val dfVals = LongArray(U1_SIZE)
    val cwn1Keys = IntArray(U1_SIZE) { -1 }
    val cwn1Vals = LongArray(U1_SIZE)

    val vecKeys = IntArray(VEC_SIZE) { -1 }
    val vecVals = arrayOfNulls<VecEntry>(VEC_SIZE)

    val w2Keys = LongArray(NG_SIZE) { -1L }
    val w2Pos = LongArray(NG_SIZE)
    val w2Rank = LongArray(NG_SIZE)
    val w2Cnt = LongArray(NG_SIZE)

    val w3Keys = LongArray(NG_SIZE) { -1L }
    val w3Cnt = LongArray(NG_SIZE)

    val cw2Keys = LongArray(NG_SIZE) { -1L }
    val cw2Pos = LongArray(NG_SIZE)
    val cw2Rank = LongArray(NG_SIZE)
    val cw2Cnt = LongArray(NG_SIZE)

    val cw3Keys = LongArray(NG_SIZE) { -1L }
    val cw3Cnt = LongArray(NG_SIZE)

    val c2Keys = LongArray(C2_SIZE) { -1L }
    val c2Pos = LongArray(C2_SIZE)
    val c2Rank = LongArray(C2_SIZE)
    val c2Cnt = LongArray(C2_SIZE)

    val c3Keys = LongArray(NG_SIZE) { -1L }
    val c3Pos = LongArray(NG_SIZE)
    val c3Rank = LongArray(NG_SIZE)
    val c3Cnt = LongArray(NG_SIZE)

    val c4Keys = LongArray(NG_SIZE) { -1L }
    val c4Cnt = LongArray(NG_SIZE)

    fun clear() {
        vocabKeys.fill(null)
        dfKeys.fill(-1)
        cwn1Keys.fill(-1)
        vecKeys.fill(-1)
        vecVals.fill(null)
        w2Keys.fill(-1L)
        w3Keys.fill(-1L)
        cw2Keys.fill(-1L)
        cw3Keys.fill(-1L)
        c2Keys.fill(-1L)
        c3Keys.fill(-1L)
        c4Keys.fill(-1L)
    }

    companion object {
        const val VOCAB_SIZE = 1 shl 15
        const val VOCAB_MASK = VOCAB_SIZE - 1
        const val U1_SIZE = 1 shl 14
        const val U1_MASK = U1_SIZE - 1
        const val VEC_SIZE = 1 shl 10
        const val VEC_MASK = VEC_SIZE - 1
        const val C2_SIZE = 1 shl 15
        const val C2_MASK = C2_SIZE - 1
        const val NG_SIZE = 1 shl 16
        const val NG_MASK = NG_SIZE - 1
    }
}

// ================================================================ Pack v2 基本コーデック (mmap ゼロコピー・64-bit ワード最適化)

/** Elias-Fano (pack_v2_codecs.go の EF と 1:1 ビット互換)。 */
private class EF(private val m: Mapped, baseOff: Long) {
    val n: Long = m.longAt(baseOff)
    val u: Long = m.longAt(baseOff + 8L)
    val l: Int
    private val isSel64: Boolean
    private val selOff: Long
    private val lowOff: Long
    private val highOff: Long
    private val lowMask: Long
    val byteSize: Long

    init {
        val lf = m.intAt(baseOff + 16L)
        l = lf and 0xFF
        isSel64 = (lf and 0x100) != 0
        val selLen = m.u32At(baseOff + 20L)
        val lowLen = m.u32At(baseOff + 24L)
        val highLen = m.u32At(baseOff + 28L)
        selOff = baseOff + 32L
        val selBytes = selLen * if (isSel64) 8L else 4L
        lowOff = selOff + selBytes
        highOff = lowOff + lowLen * 8L
        byteSize = (highOff - baseOff) + highLen * 8L
        lowMask = if (l == 0) 0L else (1L shl l) - 1L
    }

    private fun lowAt(i: Long): Long {
        if (l == 0) return 0L
        val bp = i * l
        val w = bp ushr 6
        val off = (bp and 63L).toInt()
        var v = m.longAt(lowOff + (w shl 3)) ushr off
        if (off + l > 64) {
            v = v or (m.longAt(lowOff + ((w + 1L) shl 3)) shl (64 - off))
        }
        return v and lowMask
    }

    private fun select1InWord(word: Long, k: Int): Long {
        var w = word
        var rem = k
        while (rem > 0) {
            w = w and (w - 1L)
            rem--
        }
        return java.lang.Long.numberOfTrailingZeros(w).toLong()
    }

    fun select1Pos(i: Long): Long {
        val idx = i ushr 8
        val pos = if (isSel64) m.longAt(selOff + (idx shl 3)) else m.u32At(selOff + (idx shl 2))
        var rem = (i and 255L).toInt()
        if (rem == 0) return pos
        var wi = pos ushr 6
        val bit = (pos and 63L).toInt()
        var w = m.longAt(highOff + (wi shl 3)) and (-1L shl bit)
        w = w and (w - 1L) // pos 自体の 1 を除く
        while (true) {
            val c = java.lang.Long.bitCount(w)
            if (rem <= c) return (wi shl 6) + select1InWord(w, rem - 1)
            rem -= c
            wi++
            w = m.longAt(highOff + (wi shl 3))
        }
    }

    fun valueAt(i: Long, p1: Long): Long = ((p1 - i) shl l) or lowAt(i)

    fun nextValueAfter(i: Long, p1: Long): Long {
        var wi = p1 ushr 6
        val bit = (p1 and 63L).toInt()
        var w = if (bit < 63) m.longAt(highOff + (wi shl 3)) and (-1L shl (bit + 1)) else 0L
        while (w == 0L) {
            wi++
            w = m.longAt(highOff + (wi shl 3))
        }
        val p2 = (wi shl 6) + java.lang.Long.numberOfTrailingZeros(w).toLong()
        return ((p2 - (i + 1L)) shl l) or lowAt(i + 1L)
    }

    fun get(i: Long): Long {
        val p1 = select1Pos(i)
        return ((p1 - i) shl l) or lowAt(i)
    }
}

/** Partitioned Elias-Fano (block=128, Full / Bitmap / Local EF 3 モード・64-bit ワード最適化)。 */
private class PEF(private val m: Mapped) {
    val n: Long = m.longAt(0L)
    private val blockFirst: EF
    private val blockOff: EF
    private val payloadOff: Long

    init {
        val firstLen = m.longAt(16L)
        val offLen = m.longAt(24L)
        blockFirst = EF(m, 32L)
        blockOff = EF(m, 32L + firstLen)
        payloadOff = 32L + firstLen + offLen
    }

    private fun select1InWord(word: Long, k: Int): Int {
        var w = word
        var rem = k
        while (rem > 0) {
            w = w and (w - 1L)
            rem--
        }
        return java.lang.Long.numberOfTrailingZeros(w)
    }

    /** 64-bit ワード一括読みによる Local EF 復号 (1-bit ループ廃止)。 */
    private fun localEFGet(payStart: Long, l: Int, lowMask: Long, highStart: Long, idx: Int): Long {
        val lv: Long
        if (l == 0) {
            lv = 0L
        } else {
            val bp = idx * l
            val bytePos = payStart + (bp ushr 3).toLong()
            val bitOff = bp and 7
            if (bitOff + l <= 64) {
                lv = (m.longAtSafe(bytePos) ushr bitOff) and lowMask
            } else {
                val lo = m.longAtSafe(bytePos) ushr bitOff
                val hi = m.longAtSafe(bytePos + 8L) shl (64 - bitOff)
                lv = (lo or hi) and lowMask
            }
        }
        var rem = idx
        var wi = 0L
        while (true) {
            val w = m.longAtSafe(highStart + (wi shl 3))
            val c = java.lang.Long.bitCount(w)
            if (rem < c) {
                val hp = ((wi shl 6).toInt()) + select1InWord(w, rem)
                return ((hp - idx).toLong() shl l) or lv
            }
            rem -= c
            wi++
        }
    }

    fun find(lo: Long, hiIn: Long, target: Long): Long {
        if (lo >= hiIn || lo >= n) return -1L
        val hi = minOf(hiIn, n)
        val bLo = lo ushr 7
        val bHi = (hi - 1L) ushr 7
        val b: Long
        val first: Long
        if (bLo == bHi) {
            b = bLo
            first = blockFirst.get(b)
            if (target < first) return -1L
        } else {
            val fLo = blockFirst.get(bLo)
            if (target < fLo) return -1L
            var l = bLo
            var r = bHi
            var bestB = bLo
            var bestF = fLo
            while (l <= r) {
                val mid = (l + r) ushr 1
                val fm = blockFirst.get(mid)
                if (fm <= target) {
                    bestB = mid
                    bestF = fm
                    l = mid + 1L
                } else {
                    if (mid == 0L) break
                    r = mid - 1L
                }
            }
            b = bestB
            first = bestF
        }
        val blockStart = b shl 7
        val blockEnd = minOf(blockStart + 128L, n)
        val k = (blockEnd - blockStart).toInt()
        val idxLo = if (lo > blockStart) (lo - blockStart).toInt() else 0
        val idxHi = if (hi < blockEnd) (hi - blockStart).toInt() else k
        if (target == first) return if (idxLo == 0) blockStart else -1L
        if (k == 1 || idxHi <= 1) return -1L

        val bp1 = blockOff.select1Pos(b)
        val off0 = blockOff.valueAt(b, bp1)
        val off1 = blockOff.nextValueAfter(b, bp1)
        val payAbs = payloadOff + off0
        val tag = m.byte(payAbs)
        val delta = target - first
        return when (tag) {
            0xFF -> {
                if (delta < k.toLong()) {
                    val idx = delta.toInt()
                    if (idx in idxLo until idxHi) blockStart + idx.toLong() else -1L
                } else -1L
            }
            0xFE -> {
                val bmLen = (off1 - off0 - 1L).toInt()
                val bitPos = delta - 1L
                if (bitPos >= bmLen.toLong() * 8L) return -1L
                val byteIdx = (bitPos ushr 3).toInt()
                val bitOff = (bitPos and 7L).toInt()
                val bmStart = payAbs + 1L
                if (((m.byte(bmStart + byteIdx.toLong()) ushr bitOff) and 1) == 0) return -1L
                var rank = 1
                var i = 0
                while (i + 8 <= byteIdx) {
                    rank += java.lang.Long.bitCount(m.longAtSafe(bmStart + i.toLong()))
                    i += 8
                }
                while (i < byteIdx) {
                    rank += Integer.bitCount(m.byte(bmStart + i.toLong()))
                    i++
                }
                if (bitOff > 0) rank += Integer.bitCount(m.byte(bmStart + byteIdx.toLong()) and ((1 shl bitOff) - 1))
                if (rank in idxLo until idxHi) blockStart + rank.toLong() else -1L
            }
            else -> {
                val l = tag
                val mCnt = k - 1
                val efStart = payAbs + 1L
                val lowBytes = (mCnt * l + 7) ushr 3
                val highStart = efStart + lowBytes.toLong()
                val lowMask = if (l == 0) 0L else if (l == 64) -1L else (1L shl l) - 1L
                if (l >= 64) {
                    var loIdx = maxOf(1, idxLo)
                    var hiIdx = idxHi - 1
                    while (loIdx <= hiIdx) {
                        val mid = (loIdx + hiIdx) ushr 1
                        val v = first + mid.toLong() + localEFGet(efStart, l, lowMask, highStart, mid - 1)
                        when {
                            v < target -> loIdx = mid + 1
                            v > target -> hiIdx = mid - 1
                            else -> return blockStart + mid.toLong()
                        }
                    }
                    return -1L
                }
                // 64-bit ワード単位の 1 パス走査: 各ワードの上限値が delta 未満なら丸ごとスキップし、
                // high == needH の要素だけ low ビットを 1 回読んで一致判定する。
                var curJ = 0
                var curH = 0L
                var byteOff = 0L
                while (curJ < mCnt) {
                    val remDelta = delta - (curJ + 1).toLong()
                    if (remDelta < 0L || curH > (remDelta ushr l)) return -1L
                    val w = m.longAtSafe(highStart + byteOff)
                    val ones = java.lang.Long.bitCount(w)
                    val zeros = 64 - ones
                    if (ones == 0) {
                        curH += 64L
                        byteOff += 8L
                        continue
                    }
                    val nextJ = curJ + ones
                    if (nextJ < mCnt) {
                        val minRem = delta - nextJ.toLong()
                        if (minRem >= 0L && (curH + zeros.toLong()) < (minRem ushr l)) {
                            curJ = nextJ
                            curH += zeros.toLong()
                            byteOff += 8L
                            continue
                        }
                    }
                    var remW = w
                    var prevBit = -1
                    while (remW != 0L && curJ < mCnt) {
                        val bit = java.lang.Long.numberOfTrailingZeros(remW)
                        curH += (bit - prevBit - 1).toLong()
                        prevBit = bit
                        val need = delta - (curJ + 1).toLong()
                        if (need < 0L) return -1L
                        val needH = need ushr l
                        if (curH > needH) return -1L
                        if (curH == needH) {
                            val low: Long = if (l == 0) 0L else {
                                val bp = curJ.toLong() * l.toLong()
                                val bpos = efStart + (bp ushr 3)
                                val bo = (bp and 7L).toInt()
                                val v0 = m.longAtSafe(bpos) ushr bo
                                (if (bo + l > 64) v0 or (m.longAtSafe(bpos + 8L) shl (64 - bo)) else v0) and lowMask
                            }
                            val needLow = need and lowMask
                            if (low == needLow) {
                                val idx = curJ + 1
                                return if (idx in idxLo until idxHi) blockStart + idx.toLong() else -1L
                            }
                            if (low > needLow) return -1L
                        }
                        curJ++
                        remW = remW and (remW - 1L)
                    }
                    curH += (63 - prevBit).toLong()
                    byteOff += 8L
                }
                -1L
            }
        }
    }
}

/** ブロック 64 件 Canonical Huffman (10-bit 直接 LUT + 64-bit レジスタビットバッファ復号)。 */
private class HuffCount(private val m: Mapped) {
    private val maxLen: Int
    private val blkOff: EF
    private val dataOff: Long
    private val lutSym = ShortArray(LUT_SIZE)
    private val lutLen = ByteArray(LUT_SIZE)
    private val firstCode = IntArray(MAX_LEN + 2)
    private val firstIdx = IntArray(MAX_LEN + 2)
    private val syms: ShortArray

    init {
        val alpha = m.intAt(8L)
        val obLen = m.longAt(16L)
        val codeLens = IntArray(alpha) { m.byte(24L + it.toLong()) }
        blkOff = EF(m, 24L + alpha.toLong())
        dataOff = 24L + alpha.toLong() + obLen

        val blCount = IntArray(MAX_LEN + 1)
        var ml = 0
        var totalSyms = 0
        for (l in codeLens) {
            if (l > 0) {
                blCount[l]++
                totalSyms++
                if (l > ml) ml = l
            }
        }
        maxLen = ml
        syms = ShortArray(totalSyms)
        val nextCode = IntArray(MAX_LEN + 2)
        var code = 0
        var idx = 0
        for (l in 1..maxLen) {
            code = (code + blCount[l - 1]) shl 1
            firstCode[l] = code
            firstIdx[l] = idx
            nextCode[l] = idx
            idx += blCount[l]
        }
        firstCode[maxLen + 1] = -1
        firstIdx[maxLen + 1] = idx

        for (s in 0 until alpha) {
            val l = codeLens[s]
            if (l == 0) continue
            val pos = nextCode[l]
            syms[pos] = s.toShort()
            nextCode[l] = pos + 1
            val c = firstCode[l] + (pos - firstIdx[l])
            if (l <= LUT_BITS) {
                val shift = LUT_BITS - l
                val base = c shl shift
                val rep = 1 shl shift
                for (k in 0 until rep) {
                    lutSym[base + k] = s.toShort()
                    lutLen[base + k] = l.toByte()
                }
            }
        }
    }

    /** 64-bit ビットバッファへ一括ロードし、残り < 24 bit のときだけ補充してレジスタ上だけで復号する。 */
    fun get(pos: Long): Int {
        val b = pos ushr 6
        val rem = (pos and 63L).toInt()
        var curBit = blkOff.get(b)
        var buf = 0L
        var avail = 0
        var sym = 0
        val lLen = lutLen
        val lSym = lutSym
        for (step in 0..rem) {
            if (avail < 24) {
                val bp = dataOff + (curBit ushr 3)
                val bo = (curBit and 7L).toInt()
                buf = java.lang.Long.reverseBytes(m.longAtSafe(bp)) shl bo
                avail = 64 - bo
            }
            val top = (buf ushr (64 - LUT_BITS)).toInt()
            val l0 = lLen[top].toInt()
            if (l0 > 0) {
                sym = lSym[top].toInt() and 0xFFFF
                buf = buf shl l0
                avail -= l0
                curBit += l0.toLong()
            } else {
                val w24 = (buf ushr 40).toInt()
                var found = false
                for (l in (LUT_BITS + 1)..maxLen) {
                    val cnt = firstIdx[l + 1] - firstIdx[l]
                    if (cnt == 0) continue
                    val c = w24 ushr (24 - l)
                    val fc = firstCode[l]
                    if (c >= fc && c < fc + cnt) {
                        sym = syms[firstIdx[l] + (c - fc)].toInt() and 0xFFFF
                        buf = buf shl l
                        avail -= l
                        curBit += l.toLong()
                        found = true
                        break
                    }
                }
                check(found) { "HuffCount decode failed at pos=$pos step=$step" }
            }
        }
        return sym
    }

    companion object {
        private const val MAX_LEN = 24
        private const val LUT_BITS = 10
        private const val LUT_SIZE = 1 shl LUT_BITS
    }
}

/** 文字頻度順 DenseByte + 16 語 Front-Coding + 21-bit 置換表 (vocab.fc・再利用バッファ & 早期打ち切り比較)。 */
private class VocabV2(file: File) {
    private val m = openMapped(file)
    private val V: Int = m.intAt(0L)
    private val lut: CharArray
    private val blkCount: Int = m.intAt(8L)
    private val blkOffBase: Long
    private val dataBase: Long
    private val permBase: Long
    private var scratchBuf = CharArray(128)

    init {
        val lutLen = m.intAt(4L)
        val dataLen = m.u32At(12L)
        lut = CharArray(lutLen) { i ->
            val o = 24L + i.toLong() * 2L
            (m.byte(o) or (m.byte(o + 1L) shl 8)).toChar()
        }
        blkOffBase = 24L + lutLen.toLong() * 2L
        dataBase = blkOffBase + (blkCount.toLong() + 1L) * 4L
        permBase = dataBase + dataLen
    }

    private fun readLen(o: Long): Long {
        val b = m.byte(o)
        return if (b < 255) {
            (b.toLong() shl 32) or (o + 1L)
        } else {
            val v = m.byte(o + 1L) or (m.byte(o + 2L) shl 8)
            (v.toLong() shl 32) or (o + 3L)
        }
    }

    /** ブロック先頭語を 1 文字ずつデコードしながら word と比較し、不一致で即打ち切る (ヒープ確保・不要デコードゼロ)。 */
    private fun compareDenseDirect(oIn: Long, ln: Int, word: String): Int {
        var o = oIn
        val wLen = word.length
        val mLen = minOf(ln, wLen)
        val lt = lut
        for (i in 0 until mLen) {
            val b = m.byte(o++)
            val ch = when {
                b < DENSE_SINGLE_MAX -> lt[b]
                b < 255 -> {
                    val b2 = m.byte(o++)
                    lt[DENSE_SINGLE_MAX + ((b - DENSE_SINGLE_MAX) shl 8) + b2]
                }
                else -> {
                    val lo = m.byte(o++)
                    val hi = m.byte(o++)
                    (lo or (hi shl 8)).toChar()
                }
            }
            val d = ch.code - word[i].code
            if (d != 0) return d
        }
        return ln - wLen
    }

    private fun readDense(oIn: Long, n: Int, dst: CharArray, dstOff: Int): Long {
        var o = oIn
        val lt = lut
        for (i in 0 until n) {
            val b = m.byte(o++)
            dst[dstOff + i] = when {
                b < DENSE_SINGLE_MAX -> lt[b]
                b < 255 -> {
                    val b2 = m.byte(o++)
                    lt[DENSE_SINGLE_MAX + ((b - DENSE_SINGLE_MAX) shl 8) + b2]
                }
                else -> {
                    val lo = m.byte(o++)
                    val hi = m.byte(o++)
                    (lo or (hi shl 8)).toChar()
                }
            }
        }
        return o
    }

    private fun permAt(lexIdx: Int): Int {
        val bp = lexIdx.toLong() * 21L
        val bytePos = permBase + (bp ushr 3)
        val bitOff = (bp and 7L).toInt()
        val v = m.intAtSafe(bytePos)
        return (v ushr bitOff) and 0x1FFFFF
    }

    private fun compareBuf(buf: CharArray, len: Int, word: String): Int {
        val wLen = word.length
        val mLen = minOf(len, wLen)
        for (k in 0 until mLen) {
            val d = buf[k].code - word[k].code
            if (d != 0) return d
        }
        return len - wLen
    }

    fun id(word: String): Int {
        if (V == 0) return -1
        var lo = 0
        var hi = blkCount - 1
        var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val o0 = dataBase + m.u32At(blkOffBase + (mid.toLong() shl 2))
            val packed = readLen(o0)
            val ln = (packed ushr 32).toInt()
            val o1 = packed and 0xFFFFFFFFL
            if (compareDenseDirect(o1, ln, word) <= 0) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (best < 0) return -1

        var buf = scratchBuf
        val s = best * BLOCK_SIZE
        val e = minOf(s + BLOCK_SIZE, V)
        var o = dataBase + m.u32At(blkOffBase + (best.toLong() shl 2))
        var found = -1
        for (idx in s until e) {
            val ln: Int
            if (idx == s) {
                val p = readLen(o)
                ln = (p ushr 32).toInt()
                if (buf.size < ln) { buf = CharArray(maxOf(ln, buf.size * 2)); scratchBuf = buf }
                o = readDense(p and 0xFFFFFFFFL, ln, buf, 0)
            } else {
                val p1 = readLen(o)
                val lcp = (p1 ushr 32).toInt()
                val p2 = readLen(p1 and 0xFFFFFFFFL)
                val sufLen = (p2 ushr 32).toInt()
                ln = lcp + sufLen
                if (buf.size < ln) { buf = buf.copyOf(maxOf(ln, buf.size * 2)); scratchBuf = buf }
                o = readDense(p2 and 0xFFFFFFFFL, sufLen, buf, lcp)
            }
            val c = compareBuf(buf, ln, word)
            if (c == 0) {
                found = permAt(idx)
            } else if (c > 0) {
                break
            }
        }
        return found
    }

    companion object {
        private const val BLOCK_SIZE = 16
        private const val DENSE_SINGLE_MAX = 192
    }
}

/** 2 セグメント降順 RLE + EF (uni.v2: ファイルサイズ ~366KB のため起動時にラン配列をメモリ展開し O(log runs) ナノ秒照会)。 */
private class UniV2(file: File) {
    private val vecs: Int
    private val seg0Starts: IntArray
    private val seg0Vals: LongArray
    private val seg1Starts: IntArray
    private val seg1Vals: LongArray
    val totalSum: Long

    init {
        val m = openMapped(file)
        vecs = m.intAt(4L)
        val seg0Runs = m.intAt(12L)
        val seg1Runs = m.intAt(28L)
        val s0a = m.u32At(16L)
        val s0b = m.u32At(20L)
        val s1a = m.u32At(32L)
        var o = 40L
        val e0s = EF(m, o); o += s0a
        val e0v = EF(m, o); o += s0b
        val e1s = EF(m, o); o += s1a
        val e1v = EF(m, o)

        seg0Starts = IntArray(seg0Runs + 1) { r -> e0s.get(r.toLong()).toInt() }
        seg0Vals = LongArray(seg0Runs) { r -> e0v.get((seg0Runs - 1 - r).toLong()) }
        seg1Starts = IntArray(seg1Runs + 1) { r -> e1s.get(r.toLong()).toInt() }
        seg1Vals = LongArray(seg1Runs) { r -> e1v.get((seg1Runs - 1 - r).toLong()) }

        var sum = 0L
        for (r in 0 until seg0Runs) {
            sum += (seg0Starts[r + 1] - seg0Starts[r]).toLong() * seg0Vals[r]
        }
        for (r in 0 until seg1Runs) {
            sum += (seg1Starts[r + 1] - seg1Starts[r]).toLong() * seg1Vals[r]
        }
        totalSum = sum
    }

    private fun lookupRun(starts: IntArray, vals: LongArray, idx: Int): Long {
        var lo = 0
        var hi = vals.size - 1
        var best = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] <= idx) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return vals[best]
    }

    fun get(id: Int): Long = if (id < vecs) {
        lookupRun(seg0Starts, seg0Vals, id)
    } else {
        lookupRun(seg1Starts, seg1Vals, id - vecs)
    }
}

/** ブロック 64 要素疎ビットパック (df.v2 / cwn1.v2・64-bit ワード一括抽出)。 */
private class BlockSparseU64(file: File) {
    private val m = openMapped(file)
    val n: Int = m.intAt(0L)
    private val numBlock: Int = m.intAt(4L)
    private val blkOffBase: Long = 16L
    private val dataBase: Long = 16L + (numBlock.toLong() + 1L) * 4L

    fun get(id: Int): Long {
        val b = id ushr 6
        val bit = id and 63
        val o = dataBase + m.u32At(blkOffBase + (b.toLong() shl 2))
        val bw = m.byte(o)
        if (bw == 0xFF) return 0L
        val mask = m.longAt(o + 1L)
        if (((mask ushr bit) and 1L) == 0L) return 0L
        if (bw == 0) return 0L
        val rank = java.lang.Long.bitCount(mask and ((1L shl bit) - 1L))
        val pay = o + 9L
        val bp = rank * bw
        val bytePos = pay + (bp ushr 3).toLong()
        val bitOff = bp and 7
        val valMask = if (bw == 64) -1L else (1L shl bw) - 1L
        return if (bitOff + bw <= 64) {
            (m.longAtSafe(bytePos) ushr bitOff) and valMask
        } else {
            val lo = m.longAtSafe(bytePos) ushr bitOff
            val hi = m.longAtSafe(bytePos + 8L) shl (64 - bitOff)
            (lo or hi) and valMask
        }
    }
}

// ================================================================ Word2Vec ストア

private val NF4_LEVELS = floatArrayOf(
    -1.0f,
    -0.6961928f,
    -0.52507305f,
    -0.3949175f,
    -0.28444138f,
    -0.18477343f,
    -0.091050036f,
    0.0f,
    0.0795803f,
    0.1609302f,
    0.2461123f,
    0.33791524f,
    0.44070983f,
    0.562617f,
    0.72295684f,
    1.0f,
)

private class VecStore(
    private val mode: String,
    private val dim: Int,
    private val data: Mapped,
    private val scale: Mapped,
    private val symWeight: FloatArray? = null,
) {
    fun rawVector(r: Int): FloatArray? {
        val x = FloatArray(dim)
        when (mode) {
            "int8" -> {
                val amax = scale.float(r.toLong())
                if (!(amax > 0f)) return null
                val sc = amax / 127.0f
                val base = r.toLong() * dim.toLong()
                for (i in 0 until dim) {
                    x[i] = data.sbyte(base + i.toLong()).toFloat() * sc
                }
            }
            "nf4" -> {
                val amax = scale.float(r.toLong())
                if (!(amax > 0f)) return null
                val half = dim ushr 1
                val base = r.toLong() * half.toLong()
                val lvl = NF4_LEVELS
                for (i in 0 until half) {
                    val b = data.byte(base + i.toLong())
                    val o = i shl 1
                    x[o] = lvl[b and 0xF] * amax
                    x[o + 1] = lvl[(b ushr 4) and 0xF] * amax
                }
            }
            "svdp5_nf4" -> {
                val amax = scale.float(r.toLong())
                if (!(amax > 0f)) return null
                val half = dim ushr 1
                val base = r.toLong() * half.toLong()
                val lvl = NF4_LEVELS
                val w = symWeight!!
                for (i in 0 until half) {
                    val b = data.byte(base + i.toLong())
                    val o = i shl 1
                    x[o] = (lvl[b and 0xF] * amax) * w[o]
                    x[o + 1] = (lvl[(b ushr 4) and 0xF] * amax) * w[o + 1]
                }
            }
            else -> return null
        }
        var s = 0f
        for (v in x) s += v * v
        if (!(s > 0f)) return null
        return x
    }
}

private fun openVecStore(dir: File, w2vMode: String, dim: Int, mapper: (File) -> Mapped): VecStore? {
    val sc = File(dir, "vec_in.scale")
    if (!sc.isFile) return null
    return when (w2vMode) {
        "int8" -> File(dir, "vec_in.i8").takeIf { it.isFile }?.let { VecStore("int8", dim, mapper(it), mapper(sc)) }
        "nf4" -> {
            require(dim % 2 == 0) { "nf4 requires even dim, got $dim" }
            File(dir, "vec_in.nf4").takeIf { it.isFile }?.let { VecStore("nf4", dim, mapper(it), mapper(sc)) }
        }
        "svdp5_nf4" -> {
            require(dim % 2 == 0) { "svdp5_nf4 requires even dim, got $dim" }
            val nf4F = File(dir, "vec_in.nf4")
            val wF = File(dir, "vec_sym.weight")
            if (!nf4F.isFile || !wF.isFile) return null
            require(wF.length() == dim.toLong() * 4L) {
                "vec_sym.weight byte length=${wF.length()} != dim*4 (${dim * 4}) in $dir"
            }
            val w = readFloats(wF)
            require(w.size == dim) { "vec_sym.weight len=${w.size} != dim=$dim in $dir" }
            for (i in w.indices) {
                val v = w[i]
                require(v.isFinite() && v > 0f) { "vec_sym.weight[$i]=$v must be finite > 0 in $dir" }
            }
            VecStore("svdp5_nf4", dim, mapper(nf4F), mapper(sc), w)
        }
        else -> null
    }
}

// ================================================================ Mapped & バイナリ読込 (単一チャンク高速パス分離)

private abstract class Mapped(val bytes: Long) {
    protected val bytesMinus4: Long = bytes - 4L
    protected val bytesMinus8: Long = bytes - 8L

    abstract val bufferCount: Int
    abstract fun madviseRandom(): Int
    abstract fun madviseDontNeed(): Int

    abstract fun intAt(byteOffset: Long): Int
    abstract fun longAt(byteOffset: Long): Long
    abstract fun float(i: Long): Float
    abstract fun byte(o: Long): Int
    abstract fun sbyte(o: Long): Byte
    abstract fun u16At(o: Long): Int

    fun u32At(byteOffset: Long): Long = intAt(byteOffset).toLong() and 0xFFFFFFFFL

    fun intAtSafe(byteOffset: Long): Int {
        if (byteOffset <= bytesMinus4) return intAt(byteOffset)
        var v = 0
        val rem = (bytes - byteOffset).toInt().coerceIn(0, 4)
        for (i in 0 until rem) v = v or (byte(byteOffset + i.toLong()) shl (i shl 3))
        return v
    }

    fun longAtSafe(byteOffset: Long): Long {
        if (byteOffset <= bytesMinus8) return longAt(byteOffset)
        var v = 0L
        val rem = (bytes - byteOffset).toInt().coerceIn(0, 8)
        for (i in 0 until rem) v = v or (byte(byteOffset + i.toLong()).toLong() shl (i shl 3))
        return v
    }
}

/** < 1 GiB ファイル専用: チャンク分割計算・境界分岐なしの単一 ByteBuffer 直読み高速パス。 */
private class SingleMapped(private val buf: ByteBuffer, bytes: Long) : Mapped(bytes) {
    override val bufferCount: Int get() = 1
    override fun madviseRandom(): Int = if (JasmineConversionNativeMadvise.madviseRandom(buf)) 1 else 0
    override fun madviseDontNeed(): Int = if (JasmineConversionNativeMadvise.madviseDontNeed(buf)) 1 else 0
    override fun intAt(byteOffset: Long): Int = buf.getInt(byteOffset.toInt())
    override fun longAt(byteOffset: Long): Long = buf.getLong(byteOffset.toInt())
    override fun float(i: Long): Float = buf.getFloat((i shl 2).toInt())
    override fun byte(o: Long): Int = buf.get(o.toInt()).toInt() and 0xFF
    override fun sbyte(o: Long): Byte = buf.get(o.toInt())
    override fun u16At(o: Long): Int = buf.getShort(o.toInt()).toInt() and 0xFFFF
}

/** >= 1 GiB ファイル用: 2^30 バイトずつの塊に分けて mmap する (リトルエンディアン)。 */
private class ChunkedMapped(private val chunks: Array<ByteBuffer>, bytes: Long) : Mapped(bytes) {
    override val bufferCount: Int get() = chunks.size
    override fun madviseRandom(): Int {
        var ok = 0
        for (c in chunks) if (JasmineConversionNativeMadvise.madviseRandom(c)) ok++
        return ok
    }

    override fun madviseDontNeed(): Int {
        var ok = 0
        for (c in chunks) if (JasmineConversionNativeMadvise.madviseDontNeed(c)) ok++
        return ok
    }
    override fun intAt(byteOffset: Long): Int {
        val ci = (byteOffset ushr SHIFT).toInt()
        val co = (byteOffset and MASK).toInt()
        return if (co + 4 <= CHUNK_INT) {
            chunks[ci].getInt(co)
        } else {
            byte(byteOffset) or (byte(byteOffset + 1L) shl 8) or (byte(byteOffset + 2L) shl 16) or (byte(byteOffset + 3L) shl 24)
        }
    }

    override fun longAt(byteOffset: Long): Long {
        val ci = (byteOffset ushr SHIFT).toInt()
        val co = (byteOffset and MASK).toInt()
        return if (co + 8 <= CHUNK_INT) {
            chunks[ci].getLong(co)
        } else {
            u32At(byteOffset) or (u32At(byteOffset + 4L) shl 32)
        }
    }

    override fun float(i: Long): Float {
        val o = i shl 2
        return chunks[(o ushr SHIFT).toInt()].getFloat((o and MASK).toInt())
    }

    override fun byte(o: Long): Int = chunks[(o ushr SHIFT).toInt()].get((o and MASK).toInt()).toInt() and 0xFF
    override fun sbyte(o: Long): Byte = chunks[(o ushr SHIFT).toInt()].get((o and MASK).toInt())
    override fun u16At(o: Long): Int = byte(o) or (byte(o + 1L) shl 8)

    companion object {
        const val SHIFT = 30
        const val CHUNK = 1L shl SHIFT
        const val CHUNK_INT = 1 shl SHIFT
        const val MASK = CHUNK - 1L
    }
}

private fun openMapped(file: File): Mapped {
    RandomAccessFile(file, "r").use { raf ->
        val bytes = raf.length()
        if (bytes <= ChunkedMapped.CHUNK) {
            val buf = raf.channel.map(FileChannel.MapMode.READ_ONLY, 0L, bytes.coerceAtLeast(0L))
                .order(ByteOrder.LITTLE_ENDIAN)
            return SingleMapped(buf, bytes)
        }
        val n = ((bytes + ChunkedMapped.CHUNK - 1L) / ChunkedMapped.CHUNK).toInt()
        val chunks = Array(maxOf(n, 1)) { c ->
            val from = c.toLong() * ChunkedMapped.CHUNK
            raf.channel.map(FileChannel.MapMode.READ_ONLY, from, minOf(ChunkedMapped.CHUNK, bytes - from).coerceAtLeast(0L))
                .order(ByteOrder.LITTLE_ENDIAN)
        }
        return ChunkedMapped(chunks, bytes)
    }
}

private fun readInts(file: File): IntArray {
    val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
    return IntArray(b.remaining()).also { b.get(it) }
}

private fun readLongs(file: File): LongArray {
    val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
    return LongArray(b.remaining()).also { b.get(it) }
}

private fun readFloats(file: File): FloatArray {
    val b = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
    return FloatArray(b.remaining()).also { b.get(it) }
}
