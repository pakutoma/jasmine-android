package net.pakutoma.jasmine.setting_activity

import android.app.Application
import net.pakutoma.jasmine.BuildConfig
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber
import java.io.File

@HiltAndroidApp
class Application : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        val dexOutputDir: File = codeCacheDir
        dexOutputDir.setReadOnly()
        cleanupLegacyClipboardHistoryFiles()
        cleanupLegacySystemUserDictionaryFiles()
    }

    private fun cleanupLegacyClipboardHistoryFiles() {
        val legacyDir = File(filesDir, "clipboard_history")
        if (!legacyDir.exists()) return
        Thread(
            {
                runCatching { legacyDir.deleteRecursively() }
            },
            "jasmine-legacy-clipboard-cleanup",
        ).start()
    }

    private fun cleanupLegacySystemUserDictionaryFiles() {
        val legacyDir = File(filesDir, "system_user_dictionary")
        if (!legacyDir.exists()) return
        Thread(
            {
                runCatching { legacyDir.deleteRecursively() }
            },
            "jasmine-legacy-system-user-dict-cleanup",
        ).start()
    }
}
