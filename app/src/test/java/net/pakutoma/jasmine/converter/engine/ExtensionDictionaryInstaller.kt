package net.pakutoma.jasmine.converter.engine

import net.pakutoma.jasmine.Louds.LOUDS
import net.pakutoma.jasmine.Louds.with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import net.pakutoma.jasmine.dictionary.TokenArray
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.ObjectInputStream
import java.util.zip.ZipInputStream

/** テスト用に組み込み拡張辞書 (Sudachi / NEologd) をエンジンへ装着する。 */
internal object ExtensionDictionaryInstaller {

    private val assetsDir: File by lazy {
        listOf(File("app/src/main/assets"), File("src/main/assets")).first { it.exists() }
    }

    /** engine フィールド接頭辞。category 名と一致する。 */
    val ALL_CATEGORIES: Set<String> = setOf("sudachi", "neologd")

    private inline fun <T> openObject(path: String, block: (ObjectInputStream) -> T): T {
        val fileInput = FileInputStream(File(assetsDir, path))
        val input = if (path.endsWith(".zip")) {
            ZipInputStream(BufferedInputStream(fileInput)).also {
                checkNotNull(it.nextEntry) { "no entry: $path" }
            }
        } else {
            BufferedInputStream(fileInput)
        }
        return ObjectInputStream(input).use(block)
    }

    fun install(engine: KanaKanjiEngine, selected: Set<String> = ALL_CATEGORIES) {
        val categories = listOf(
            "sudachi" to Triple("sudachi", "sudachi", true),
            "neologd" to Triple("neologd", "neologd", true),
        ).filter { (name, _) -> name in selected }
        categories.forEach { (prefix, spec) ->
            val (dir, suffix, zip) = spec
            val ext = if (zip) ".dat.zip" else ".dat"
            val tango = openObject("$dir/tango_$suffix$ext") { LOUDS().readExternalNotCompress(it) }
            val yomi = openObject("$dir/yomi_$suffix$ext") { LOUDSWithTermId().readExternalNotCompress(it) }
            val token = openObject("$dir/token_$suffix$ext") { TokenArray().also { ta -> ta.readExternal(it) } }
            // 拡張辞書の TokenArray にも POS テーブルが必要 (runtime の loadTokenArray と同じ)
            openObject("pos_table.dat") { token.readPOSTable(it) }
            val fields = mapOf(
                "TangoTrie" to tango,
                "YomiTrie" to yomi,
                "TokenArray" to token,
                "SuccinctBitVectorLBSYomi" to SuccinctBitVector(yomi.LBS),
                "SuccinctBitVectorIsLeaf" to SuccinctBitVector(yomi.isLeaf),
                "SuccinctBitVectorTokenArray" to SuccinctBitVector(token.bitvector),
                "SuccinctBitVectorLBSTango" to SuccinctBitVector(tango.LBS),
            )
            fields.forEach { (suffixName, value) ->
                val field = KanaKanjiEngine::class.java.getDeclaredField("$prefix$suffixName")
                field.isAccessible = true
                field.set(engine, value)
            }
        }
    }
}
