package net.pakutoma.jasmine.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.preference.PreferenceManager
import kotlinx.coroutines.runBlocking
import net.pakutoma.jasmine.database.AppDatabase
import net.pakutoma.jasmine.setting_activity.AppPreference
import timber.log.Timber

/**
 * Android Auto Backup / 端末移行時に設定とユーザー辞書のみを対象とし、
 * ユーザー辞書のオプトアウト設定を反映する BackupAgent。
 *
 * Android はバックアップ／復元時にアプリを restricted mode で起動し、
 * `@HiltAndroidApp` 付きのカスタム Application ではなく素の `android.app.Application` を使用するため、
 * Hilt (`EntryPointAccessors`) に依存せず [AppDatabase.open] で直接 DB にアクセスする。
 */
open class JasmineBackupAgent : BackupAgent() {

    override fun onBackup(
        oldState: ParcelFileDescriptor?,
        data: BackupDataOutput?,
        newState: ParcelFileDescriptor?,
    ) = Unit

    override fun onRestore(
        data: BackupDataInput?,
        appVersionCode: Int,
        newState: ParcelFileDescriptor?,
    ) = Unit

    internal open fun openDatabase(context: Context): AppDatabase = AppDatabase.open(context)

    internal open fun performSuperFullBackup(data: FullBackupDataOutput?) {
        super.onFullBackup(data)
    }

    override fun onFullBackup(data: FullBackupDataOutput?) {
        val includeUserDictionary = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(AppPreference.BACKUP_USER_DICTIONARY_KEY, true)
        try {
            runCatching {
                runBlocking {
                    UserDictionaryBackupStore.prepareForBackup(
                        filesDir = filesDir,
                        includeUserDictionary = includeUserDictionary,
                        wordsProvider = {
                            val db = openDatabase(this@JasmineBackupAgent)
                            try {
                                db.userWordDao().getAllSuspend()
                            } finally {
                                db.close()
                            }
                        },
                    )
                }
            }.onFailure { error ->
                Timber.w(error, "Failed to prepare user dictionary backup snapshot")
                UserDictionaryBackupStore.clearSnapshot(filesDir)
            }
            performSuperFullBackup(data)
        } finally {
            UserDictionaryBackupStore.clearSnapshot(filesDir)
        }
    }

    override fun onRestoreFinished() {
        super.onRestoreFinished()
        if (!UserDictionaryBackupStore.snapshotFile(filesDir).isFile) {
            return
        }
        try {
            runBlocking {
                val db = openDatabase(this@JasmineBackupAgent)
                try {
                    UserDictionaryBackupStore.restoreFromBackup(
                        filesDir = filesDir,
                        insertWords = { words -> db.userWordDao().insertAll(words) },
                    )
                } finally {
                    db.close()
                }
            }
        } catch (error: Throwable) {
            Timber.w(error, "Failed to restore user dictionary backup snapshot")
        } finally {
            UserDictionaryBackupStore.clearSnapshot(filesDir)
        }
    }
}
