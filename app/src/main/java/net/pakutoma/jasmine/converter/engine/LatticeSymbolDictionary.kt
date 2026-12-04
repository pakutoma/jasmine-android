package net.pakutoma.jasmine.converter.engine

import net.pakutoma.jasmine.Louds.LOUDS
import net.pakutoma.jasmine.Louds.with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.dictionary.TokenArray
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.ObjectInputStream

/**
 * 格子にだけ入れる記号の辞書 (assets/symbol_lattice。tools/dictionary/symbol_lattice.tsv から pakutoma/jasmine-tools の dict/app_dict で生成する)。
 * 候補の記号の辞書 (assets/symbol、jasmine の元の辞書) とは別で、設定の辞書の差し替えの対象にしない。
 */
class LatticeSymbolDictionary(
    val tangoTrie: LOUDS,
    val yomiTrie: LOUDSWithTermId,
    val tokenArray: TokenArray,
) {
    val succinctBitVectorLBSYomi = SuccinctBitVector(yomiTrie.LBS)
    val succinctBitVectorIsLeafYomi = SuccinctBitVector(yomiTrie.isLeaf)
    val succinctBitVectorTokenArray = SuccinctBitVector(tokenArray.bitvector)
    val succinctBitVectorTangoLBS = SuccinctBitVector(tangoTrie.LBS)

    companion object {
        /** open は assets の中のパス (symbol_lattice/…、pos_table.dat) を開く。 */
        fun load(open: (String) -> InputStream): LatticeSymbolDictionary {
            fun <T> read(path: String, block: (ObjectInputStream) -> T): T =
                ObjectInputStream(BufferedInputStream(open(path))).use(block)
            val tango = read("symbol_lattice/tango_symbol.dat") { LOUDS().readExternalNotCompress(it) }
            val yomi = read("symbol_lattice/yomi_symbol.dat") { LOUDSWithTermId().readExternalNotCompress(it) }
            val token = read("symbol_lattice/token_symbol.dat") { input -> TokenArray().also { it.readExternal(input) } }
            read("pos_table.dat") { token.readPOSTable(it) }
            return LatticeSymbolDictionary(tango, yomi, token)
        }
    }
}
