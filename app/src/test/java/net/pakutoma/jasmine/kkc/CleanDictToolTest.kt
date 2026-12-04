package net.pakutoma.jasmine.kkc

import net.pakutoma.jasmine.Louds.LOUDS
import net.pakutoma.jasmine.Louds.with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.connection_id.ConnectionIdBuilder
import net.pakutoma.jasmine.dictionary.TokenArray
import net.pakutoma.jasmine.converter.ConnectionMatrix
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import org.junit.Test
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.ObjectInputStream
import java.util.zip.ZipInputStream

/**
 * アプリ同梱の拡張辞書アセット（`assets/{sudachi,neologd}`）と `pos_table.dat` / `connectionId.dat.zip` の整合性テスト。
 */
class CleanDictToolTest {
    private val assetsDir: File by lazy {
        listOf(File("app/src/main/assets"), File("src/main/assets")).first { it.exists() }
    }

    private fun <T> readZipObject(zipFile: File, block: (ObjectInputStream) -> T): T {
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            checkNotNull(zis.nextEntry) { "Empty zip: ${zipFile.name}" }
            return ObjectInputStream(BufferedInputStream(zis)).use(block)
        }
    }

    @Test
    fun validateCleanAssetDictionaries() {
        val taPos = TokenArray()
        ObjectInputStream(BufferedInputStream(FileInputStream(File(assetsDir, "pos_table.dat")))).use { input ->
            taPos.readPOSTable(input)
        }
        val posRows = taPos.leftIds.size
        require(posRows == taPos.rightIds.size)
        val connSize = ZipInputStream(BufferedInputStream(FileInputStream(File(assetsDir, "connectionId.dat.zip")))).use { zis ->
            checkNotNull(zis.nextEntry)
            val raw = ConnectionIdBuilder().readShortArrayFromBytes(zis)
            checkNotNull(ConnectionMatrix.inferMatrixSize(raw.size))
        }
        require(taPos.leftIds.all { it.toInt() in 0 until connSize })
        require(taPos.rightIds.all { it.toInt() in 0 until connSize })
        println("posRows=$posRows connMatrixSize=$connSize")

        for ((dir, suffix) in listOf("sudachi" to "sudachi", "neologd" to "neologd")) {
            val yomi = readZipObject(File(assetsDir, "$dir/yomi_$suffix.dat.zip")) { LOUDSWithTermId().readExternalNotCompress(it) }
            val tango = readZipObject(File(assetsDir, "$dir/tango_$suffix.dat.zip")) { LOUDS().readExternalNotCompress(it) }
            val token = readZipObject(File(assetsDir, "$dir/token_$suffix.dat.zip")) { TokenArray().also { t -> t.readExternal(it) } }
            ObjectInputStream(BufferedInputStream(FileInputStream(File(assetsDir, "pos_table.dat")))).use {
                token.readPOSTable(it)
            }
            val minIdx = token.minPosTableIndex()
            val maxIdx = token.maxPosTableIndex()
            require(minIdx in 0 until posRows && maxIdx in 0 until posRows) {
                "$dir posTableIndex out of range: min=$minIdx max=$maxIdx posRows=$posRows"
            }
            val tokenBits = SuccinctBitVector(token.bitvector)
            val termCount = yomi.isLeaf.cardinality()
            var tokenCount = 0
            for (termId in 1..termCount) {
                val list = token.getListDictionaryByYomiTermId(termId, tokenBits)
                for (t in list) {
                    val pIdx = t.posTableIndex.toInt()
                    require(pIdx in 0 until posRows) { "$dir invalid pIdx=$pIdx" }
                    val lId = taPos.leftIds[pIdx].toInt()
                    val rId = taPos.rightIds[pIdx].toInt()
                    require(lId in 0 until connSize && rId in 0 until connSize) {
                        "$dir invalid conn id l=$lId r=$rId"
                    }
                    tokenCount++
                }
            }
            require(yomi.LBS.size() > 0 && tango.LBS.size() > 0)
            println("Validated $dir: terms=$termCount tokens=$tokenCount posIdx=[$minIdx..$maxIdx]")
        }
    }
}
