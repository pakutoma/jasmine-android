package net.pakutoma.jasmine.kkc

import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineConversionTables
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * JasmineConversionTables (Pack v2: tongrams 型無劣化高圧縮フォーマット) の単体テスト。
 */
class JasmineConversionTablesTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun symNf4_128d_restoresSignedOutVectorsWithoutVecRow() {
        val dir = tmp.newFolder("v2_sym_nf4_128d")
        val dim = 128
        val sign = FloatArray(dim) { if (it % 3 == 0) -1.0f else 1.0f }
        writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "nf4", w2vWhich = "sym")
        val packed = ByteArray(dim / 2) { idx ->
            val lo = (idx % 15) + 1
            val hi = ((idx * 7) % 15) + 1
            ((hi shl 4) or lo).toByte()
        }
        File(dir, "vec_in.nf4").writeBytes(packed)
        writeFloats(File(dir, "vec_in.scale"), floatArrayOf(1.25f))
        writeFloats(File(dir, "vec_sym.sign"), sign)

        val tables = JasmineConversionTables(dir)
        assertEquals(dim, tables.dim)
        assertEquals(1, tables.vecs)
        assertTrue(tables.hasVecIn)
        assertTrue(tables.hasVecSym)
        assertTrue(tables.hasVecOut)
        assertFalse(tables.hasPair)
        assertEquals(0, tables.id("あ"))
        assertEquals(1, tables.id("い"))
        assertEquals(-1, tables.id("う"))
        assertEquals(50L, tables.uni(0))
        assertEquals(30L, tables.uni(1))
        assertEquals(10L, tables.df(0))
        assertEquals(5L, tables.df(1))

        val inRaw = tables.vectorInRaw(0)
        val outRaw = tables.vectorOutRaw(0)
        val inUnit = tables.vector(0)
        val outUnit = tables.vectorOut(0)
        assertNotNull(inRaw)
        assertNotNull(outRaw)
        assertNotNull(inUnit)
        assertNotNull(outUnit)
        assertArrayEquals(FloatArray(dim) { inRaw!![it] * sign[it] }, outRaw!!, 0.0f)
        assertArrayEquals(FloatArray(dim) { inUnit!![it] * sign[it] }, outUnit!!, 0.0f)

        // seg1 (id >= vecs) は vec.row なしで null
        assertNull(tables.vector(1))
        assertNull(tables.vectorInRaw(1))
        assertNull(tables.vectorOut(1))
        assertNull(tables.vectorOutRaw(1))
    }

    @Test
    fun symInt8_256d_restoresSignedOutVectors() {
        val dir = tmp.newFolder("v2_sym_int8_256d")
        val dim = 256
        val sign = FloatArray(dim) { if (it % 2 == 0) 1.0f else -1.0f }
        writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "int8", w2vWhich = "sym")
        val q = ByteArray(dim) { i -> ((i % 200) - 100).toByte() }
        File(dir, "vec_in.i8").writeBytes(q)
        writeFloats(File(dir, "vec_in.scale"), floatArrayOf(2.5f))
        writeFloats(File(dir, "vec_sym.sign"), sign)

        val tables = JasmineConversionTables(dir)
        assertEquals(dim, tables.dim)
        assertTrue(tables.hasVecIn)
        assertTrue(tables.hasVecSym)
        assertTrue(tables.hasVecOut)

        val inRaw = tables.vectorInRaw(0)!!
        val outRaw = tables.vectorOutRaw(0)!!
        val inUnit = tables.vector(0)!!
        val outUnit = tables.vectorOut(0)!!
        assertArrayEquals(FloatArray(dim) { inRaw[it] * sign[it] }, outRaw, 0.0f)
        assertArrayEquals(FloatArray(dim) { inUnit[it] * sign[it] }, outUnit, 0.0f)
    }

    @Test
    fun symSvdp5Nf4_256d_384d_512d_restoresWeightedSignedVectors() {
        val nf4Levels = floatArrayOf(
            -1.0f, -0.6961928009986877f, -0.5250730514526367f, -0.39491748809814453f,
            -0.28444138169288635f, -0.18477343022823334f, -0.09105003625154495f, 0.0f,
            0.07958029955625534f, 0.16093020141124725f, 0.24611230194568634f, 0.33791524171829224f,
            0.44070982933044434f, 0.5626170039176941f, 0.7229568362236023f, 1.0f,
        )
        for (dim in intArrayOf(256, 384, 512)) {
            val dir = tmp.newFolder("v2_sym_svdp5_nf4_${dim}d")
            val sign = FloatArray(dim) { if (it % 3 == 0) -1.0f else 1.0f }
            val weight = FloatArray(dim) { i -> 0.25f + (i % 17) * 0.07f }
            val amax = 1.75f
            writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "svdp5_nf4", w2vWhich = "sym")
            val packed = ByteArray(dim / 2) { idx ->
                val lo = (idx % 15) + 1
                val hi = ((idx * 5 + 2) % 15) + 1
                ((hi shl 4) or lo).toByte()
            }
            File(dir, "vec_in.nf4").writeBytes(packed)
            writeFloats(File(dir, "vec_in.scale"), floatArrayOf(amax))
            writeFloats(File(dir, "vec_sym.weight"), weight)
            writeFloats(File(dir, "vec_sym.sign"), sign)

            val tables = JasmineConversionTables(dir)
            assertEquals(dim, tables.dim)
            assertEquals(1, tables.vecs)
            assertTrue(tables.hasVecIn)
            assertTrue(tables.hasVecSym)
            assertTrue(tables.hasVecOut)
            assertTrue(tables.madviseSummary.contains("MADV_RANDOM"))

            val expectedIn = FloatArray(dim) { j ->
                val b = packed[j ushr 1].toInt() and 0xFF
                val code = if ((j and 1) == 0) (b and 0x0F) else (b ushr 4)
                (nf4Levels[code] * amax) * weight[j]
            }
            val expectedOut = FloatArray(dim) { j -> expectedIn[j] * sign[j] }

            val inRaw = tables.vectorInRaw(0)!!
            val outRaw = tables.vectorOutRaw(0)!!
            val inUnit = tables.vector(0)!!
            val outUnit = tables.vectorOut(0)!!
            assertArrayEquals("dim=$dim inRaw mismatch", expectedIn, inRaw, 0.0f)
            assertArrayEquals("dim=$dim outRaw mismatch", expectedOut, outRaw, 0.0f)
            assertArrayEquals("dim=$dim outUnit mismatch", FloatArray(dim) { inUnit[it] * sign[it] }, outUnit, 0.0f)
            assertNull(tables.vector(1))

            // clearCaches / releaseColdPages 後もビット完全一致
            tables.clearCaches()
            tables.releaseColdPages()
            assertArrayEquals("dim=$dim inRaw after release mismatch", expectedIn, tables.vectorInRaw(0)!!, 0.0f)
            assertArrayEquals("dim=$dim outRaw after release mismatch", expectedOut, tables.vectorOutRaw(0)!!, 0.0f)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun symSvdp5Nf4_missingWeightFile_throws() {
        val dir = tmp.newFolder("v2_svdp5_missing_weight")
        val dim = 256
        writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "svdp5_nf4", w2vWhich = "sym")
        File(dir, "vec_in.nf4").writeBytes(ByteArray(dim / 2) { 0x11 })
        writeFloats(File(dir, "vec_in.scale"), floatArrayOf(1.0f))
        writeFloats(File(dir, "vec_sym.sign"), FloatArray(dim) { 1.0f })
        JasmineConversionTables(dir)
    }

    @Test(expected = IllegalArgumentException::class)
    fun symSvdp5Nf4_nonPositiveWeight_throws() {
        val dir = tmp.newFolder("v2_svdp5_bad_weight")
        val dim = 256
        val weight = FloatArray(dim) { 1.0f }
        weight[42] = 0.0f
        writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "svdp5_nf4", w2vWhich = "sym")
        File(dir, "vec_in.nf4").writeBytes(ByteArray(dim / 2) { 0x11 })
        writeFloats(File(dir, "vec_in.scale"), floatArrayOf(1.0f))
        writeFloats(File(dir, "vec_sym.weight"), weight)
        writeFloats(File(dir, "vec_sym.sign"), FloatArray(dim) { 1.0f })
        JasmineConversionTables(dir)
    }

    @Test(expected = IllegalArgumentException::class)
    fun opqMode_rejected() {
        val dir = tmp.newFolder("v2_opq_rejected")
        val dim = 256
        writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "opq", w2vWhich = "sym")
        writeFloats(File(dir, "vec_sym.sign"), FloatArray(dim) { 1.0f })
        JasmineConversionTables(dir)
    }

    @Test(expected = IllegalArgumentException::class)
    fun symMissingSignFile_throws() {
        val dir = tmp.newFolder("v2_sym_missing_sign")
        val dim = 128
        writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "nf4", w2vWhich = "sym")
        File(dir, "vec_in.nf4").writeBytes(ByteArray(dim / 2) { 0x11 })
        writeFloats(File(dir, "vec_in.scale"), floatArrayOf(1.0f))
        JasmineConversionTables(dir)
    }

    @Test(expected = IllegalArgumentException::class)
    fun symInvalidSignValue_throws() {
        val dir = tmp.newFolder("v2_sym_bad_sign")
        val dim = 128
        val sign = FloatArray(dim) { 1.0f }
        sign[17] = 0.0f
        writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "nf4", w2vWhich = "sym")
        File(dir, "vec_in.nf4").writeBytes(ByteArray(dim / 2) { 0x11 })
        writeFloats(File(dir, "vec_in.scale"), floatArrayOf(1.0f))
        writeFloats(File(dir, "vec_sym.sign"), sign)
        JasmineConversionTables(dir)
    }

    @Test(expected = IllegalArgumentException::class)
    fun symWrongSignLength_throws() {
        val dir = tmp.newFolder("v2_sym_bad_len")
        val dim = 128
        writeMinimalPackV2(dir, dim = dim, vecs = 1, w2vMode = "nf4", w2vWhich = "sym")
        File(dir, "vec_in.nf4").writeBytes(ByteArray(dim / 2) { 0x11 })
        writeFloats(File(dir, "vec_in.scale"), floatArrayOf(1.0f))
        writeFloats(File(dir, "vec_sym.sign"), FloatArray(64) { 1.0f })
        JasmineConversionTables(dir)
    }

    @Test(expected = IllegalArgumentException::class)
    fun legacyPackVersion_throws() {
        val dir = tmp.newFolder("v1_rejected")
        writeMinimalPackV2(dir, dim = 0, vecs = 0, w2vMode = "none", w2vWhich = "none", packVersion = 1)
        JasmineConversionTables(dir)
    }

    @Test
    fun noneModeDisablesVectors() {
        val dir = tmp.newFolder("v2_none_mode")
        writeMinimalPackV2(dir, dim = 0, vecs = 0, w2vMode = "none", w2vWhich = "none")
        val tables = JasmineConversionTables(dir)
        assertFalse(tables.hasVecIn)
        assertFalse(tables.hasVecSym)
        assertFalse(tables.hasVecOut)
        assertNull(tables.vector(0))
        assertNull(tables.vectorOut(0))
    }

    // ---------------------------------------------------------------- Pack v2 最小合成ファイル生成ヘルパ

    private fun writeMinimalPackV2(
        dir: File,
        dim: Int,
        vecs: Int,
        w2vMode: String,
        w2vWhich: String,
        packVersion: Int = 2,
        extraMeta: String = "",
    ) {
        val meta = """
            pack_version=$packVersion
            V=2
            N=100
            vecs=$vecs
            char_total=0
            dim=$dim
            id_bits=21
            char_bits=16
            count_mode=log11
            w2v_mode=$w2vMode
            w2v_which=$w2vWhich
            pair=0
        """.trimIndent() + "\n" + extraMeta
        File(dir, "meta.txt").writeText(meta, Charsets.UTF_8)

        // vocab.fc: 2 語 ("あ" -> id 0, "い" -> id 1)
        writeVocabV2(File(dir, "vocab.fc"), listOf("あ" to 0, "い" to 1))
        // uni.v2: seg0 (0..vecs-1), seg1 (vecs..1)
        val uni = longArrayOf(50L, 30L)
        writeUniV2(File(dir, "uni.v2"), uni, vecs)
        // df.v2: delta = uni - df = [40, 25] -> df = [10, 5]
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
        val buf = ByteBuffer.allocate(32 + sel.size * 4 + lowWords.size * 8 + highWords.size * 8).order(ByteOrder.LITTLE_ENDIAN)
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
        val data = ByteArrayOutputStream()
        // 1 ブロックに 2 語 ("あ", "い")
        data.write(1) // len=1
        data.write(0) // lut[0]='あ'
        data.write(0) // lcp=0
        data.write(1) // sufLen=1
        data.write(1) // lut[1]='い'
        val dataBytes = data.toByteArray()

        val permBytes = ByteArray((lexOrder.size * 21 + 7) / 8 + 4)
        for ((idx, pair) in lexOrder.withIndex()) {
            val id = pair.second
            val bp = idx * 21
            val bytePos = bp ushr 3
            val bitOff = bp and 7
            val shifted = id.toLong() shl bitOff
            for (k in 0 until 4) {
                permBytes[bytePos + k] = (permBytes[bytePos + k].toInt() or ((shifted ushr (k * 8)).toInt() and 0xFF)).toByte()
            }
        }

        val total = 24 + lut.size * 2 + 2 * 4 + dataBytes.size + permBytes.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(lexOrder.size)
        buf.putInt(lut.size)
        buf.putInt(1) // blkCount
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

    private fun writeUniV2(file: File, uni: LongArray, vecs: Int) {
        fun encodeSeg(seg: LongArray): Triple<Int, ByteArray, ByteArray> {
            if (seg.isEmpty()) return Triple(0, writeEFBytes(longArrayOf()), writeEFBytes(longArrayOf()))
            val starts = ArrayList<Long>()
            val vals = ArrayList<Long>()
            for (i in seg.indices) {
                if (i == 0 || seg[i] != seg[i - 1]) {
                    starts.add(i.toLong())
                    vals.add(seg[i])
                }
            }
            starts.add(seg.size.toLong())
            val revVals = LongArray(vals.size) { vals[vals.size - 1 - it] }
            return Triple(vals.size, writeEFBytes(starts.toLongArray()), writeEFBytes(revVals))
        }
        val (r0, s0a, s0b) = encodeSeg(uni.copyOfRange(0, vecs))
        val (r1, s1a, s1b) = encodeSeg(uni.copyOfRange(vecs, uni.size))
        val buf = ByteBuffer.allocate(40 + s0a.size + s0b.size + s1a.size + s1b.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(uni.size)
        buf.putInt(vecs)
        buf.putInt(vecs)
        buf.putInt(r0)
        buf.putInt(s0a.size)
        buf.putInt(s0b.size)
        buf.putInt(uni.size - vecs)
        buf.putInt(r1)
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
                val mb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(mask).array()
                data.write(mb)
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
        val buf = ByteBuffer.allocate(16 + (numBlock + 1) * 4 + dataBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(n)
        buf.putInt(numBlock)
        buf.putInt(dataBytes.size)
        buf.putInt(0)
        for (o in offs) buf.putInt(o)
        buf.put(dataBytes)
        file.writeBytes(buf.array())
    }

    private fun writeFloats(file: File, a: FloatArray) {
        val buf = ByteBuffer.allocate(a.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in a) buf.putFloat(v)
        file.writeBytes(buf.array())
    }
}
