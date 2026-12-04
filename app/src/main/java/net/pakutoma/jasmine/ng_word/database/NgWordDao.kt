package net.pakutoma.jasmine.ng_word.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NgWordDao {
    @Query("SELECT * FROM ng_word ORDER BY id DESC")
    suspend fun getAll(): List<NgWord>

    @Query("SELECT * FROM ng_word ORDER BY id DESC")
    fun getAllFlow(): Flow<List<NgWord>>

    @Query("SELECT * FROM ng_word WHERE yomi = :yomi AND tango = :tango LIMIT 1")
    suspend fun find(yomi: String, tango: String): NgWord?

    @Query("SELECT * FROM ng_word WHERE yomi = :yomi ORDER BY id DESC")
    suspend fun getByYomi(yomi: String): List<NgWord>

    @Query(
        """
        SELECT * 
        FROM ng_word 
        WHERE :searchYomi LIKE yomi || '%' 
        ORDER BY LENGTH(yomi) DESC
    """
    )
    suspend fun findCommonPrefixes(searchYomi: String): List<NgWord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: NgWord): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entities: List<NgWord>): List<Long>

    @Transaction
    suspend fun insertAllIgnoringDuplicates(entities: List<NgWord>): Int {
        if (entities.isEmpty()) return 0
        val existingKeys = getAll()
            .mapTo(HashSet()) { it.yomi to it.tango }
        val toInsert = ArrayList<NgWord>(entities.size)
        for (entity in entities) {
            val key = entity.yomi to entity.tango
            if (existingKeys.add(key)) {
                toInsert.add(NgWord(yomi = entity.yomi, tango = entity.tango))
            }
        }
        if (toInsert.isEmpty()) return 0
        insertAll(toInsert)
        return toInsert.size
    }

    @Delete
    suspend fun delete(entity: NgWord)

    @Query("DELETE FROM ng_word")
    suspend fun deleteAll()
}
