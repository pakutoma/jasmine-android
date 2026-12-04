package net.pakutoma.jasmine.repository

import net.pakutoma.jasmine.core.data.clicked_symbol.SymbolMode
import net.pakutoma.jasmine.symbol_keyboard.data.clicked_symbol.ClickedSymbol
import net.pakutoma.jasmine.clicked_symbol.database.ClickedSymbolDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton


/**
 * net.pakutoma.jasmine.symbol_keyboard.data.ClickedSymbolOrigin.ClickedSymbolOrigin の挿入・取得を行うリポジトリ
 */
@Singleton
class ClickedSymbolRepository @Inject constructor(
    private val dao: ClickedSymbolDao
) {
    /**
     * 引数の mode と symbol から net.pakutoma.jasmine.symbol_keyboard.data.ClickedSymbolOrigin.ClickedSymbolOrigin を生成して DB に保存する
     */
    suspend fun insert(mode: SymbolMode, symbol: String) = withContext(Dispatchers.IO) {
        val entity = ClickedSymbol(
            mode = mode,
            symbol = symbol
        )
        dao.insert(entity)
    }

    /**
     * すべての net.pakutoma.jasmine.symbol_keyboard.data.ClickedSymbolOrigin.ClickedSymbolOrigin を取得する
     * タイムスタンプ降順で返される
     */
    suspend fun getAll(): List<ClickedSymbol> = withContext(Dispatchers.IO) {
        dao.getAll()
    }

    suspend fun delete(mode: SymbolMode, symbol: String) = withContext(Dispatchers.IO) {
        dao.deleteByModeAndSymbol(mode.name, symbol)
    }
}
