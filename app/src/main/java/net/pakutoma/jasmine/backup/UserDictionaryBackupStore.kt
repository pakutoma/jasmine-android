package net.pakutoma.jasmine.backup

import net.pakutoma.jasmine.user_dictionary.database.UserWord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Android Auto Backup / 端末移行でユーザー辞書を明示的に含める・オプトアウトするための
 * スナップショット管理ユーティリティ。
 */
object UserDictionaryBackupStore {
    const val BACKUP_DIR_NAME = "backup"
    const val BACKUP_FILE_NAME = "user_dictionary.json"
    const val BACKUP_RELATIVE_PATH = "$BACKUP_DIR_NAME/$BACKUP_FILE_NAME"
    private const val FORMAT_VERSION = 1

    fun snapshotFile(filesDir: File): File = File(File(filesDir, BACKUP_DIR_NAME), BACKUP_FILE_NAME)

    suspend fun prepareForBackup(
        filesDir: File,
        includeUserDictionary: Boolean,
        wordsProvider: suspend () -> List<UserWord>,
    ): Boolean {
        val target = snapshotFile(filesDir)
        if (!includeUserDictionary) {
            clearSnapshot(filesDir)
            return false
        }
        val words = wordsProvider()
            .filter { it.word.isNotBlank() && it.reading.isNotBlank() }
        val entries = JSONArray()
        words.forEach { word ->
            entries.put(
                JSONObject()
                    .put("word", word.word)
                    .put("reading", word.reading)
                    .put("posIndex", word.posIndex)
                    .put("posScore", word.posScore)
            )
        }
        val payload = JSONObject()
            .put("version", FORMAT_VERSION)
            .put("words", entries)

        val parent = target.parentFile ?: return false
        if (!parent.exists()) {
            parent.mkdirs()
        }
        val tempFile = File(parent, "$BACKUP_FILE_NAME.tmp")
        tempFile.writeText(payload.toString(), Charsets.UTF_8)
        if (target.exists() && !target.delete()) {
            tempFile.delete()
            return false
        }
        if (!tempFile.renameTo(target)) {
            tempFile.copyTo(target, overwrite = true)
            tempFile.delete()
        }
        return true
    }

    suspend fun restoreFromBackup(
        filesDir: File,
        insertWords: suspend (List<UserWord>) -> Unit,
    ): Int {
        val target = snapshotFile(filesDir)
        if (!target.isFile) return 0
        return try {
            val root = runCatching {
                JSONObject(target.readText(Charsets.UTF_8))
            }.getOrNull() ?: return 0
            val entries = root.optJSONArray("words") ?: return 0
            val restored = ArrayList<UserWord>(entries.length())
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: continue
                val word = entry.optString("word", "").trim()
                val reading = entry.optString("reading", "").trim()
                if (word.isEmpty() || reading.isEmpty()) continue
                restored += UserWord(
                    word = word,
                    reading = reading,
                    posIndex = entry.optInt("posIndex", 0),
                    posScore = entry.optInt("posScore", 0),
                )
            }
            if (restored.isNotEmpty()) {
                insertWords(restored)
            }
            restored.size
        } finally {
            clearSnapshot(filesDir)
        }
    }

    fun clearSnapshot(filesDir: File) {
        val target = snapshotFile(filesDir)
        if (target.exists()) {
            target.delete()
        }
        val temp = File(target.parentFile, "$BACKUP_FILE_NAME.tmp")
        if (temp.exists()) {
            temp.delete()
        }
    }
}
