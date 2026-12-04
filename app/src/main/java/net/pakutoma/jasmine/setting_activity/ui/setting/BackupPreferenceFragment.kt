package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.backup.UserDictionaryBackupStore
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.NgWordRepository
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.setting_activity.ui.user_dictionary.OtherDictFormat
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import javax.inject.Inject

@AndroidEntryPoint
class BackupPreferenceFragment : CommonPreferenceFragment() {

    private data class ImportSummary(
        val insertedCount: Int,
        val skippedCount: Int,
    )

    private data class OtherDictImportSummary(
        val parsedCount: Int,
        val insertedCount: Int,
    )

    override val preferencesXmlRes: Int = R.xml.pref_backup

    @Inject
    lateinit var userDictionaryRepository: UserDictionaryRepository

    @Inject
    lateinit var learnRepository: LearnRepository

    @Inject
    lateinit var ngWordRepository: NgWordRepository

    private var pendingOtherDictFormat: OtherDictFormat = OtherDictFormat.AUTO

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString(STATE_PENDING_OTHER_DICT_FORMAT)?.let { formatName ->
            pendingOtherDictFormat = OtherDictFormat.entries.firstOrNull { it.name == formatName }
                ?: OtherDictFormat.AUTO
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PENDING_OTHER_DICT_FORMAT, pendingOtherDictFormat.name)
    }

    private val settingsExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri == null) return@registerForActivityResult
            val appContext = requireContext().applicationContext
            runCatching {
                val json = AppPreference.exportAllToJson()
                writeTextToUri(appContext, uri, json)
            }.onSuccess {
                showToast(getString(R.string.success_to_export_string))
            }.onFailure {
                showToast(getString(R.string.fail_to_export_string))
            }
        }

    private val settingsImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            val appContext = requireContext().applicationContext
            runCatching {
                val json = readTextFromUri(appContext, uri)
                AppPreference.importAllFromJson(json, replaceAll = true)
                AppPreference.migratePredictionLookaheadPreferenceIfNeeded()
            }.onSuccess {
                showToast(getString(R.string.pref_backup_import_success))
                requireActivity().recreate()
            }.onFailure {
                showToast(getString(R.string.fail_to_import_string))
            }
        }

    private val userDictionaryExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            if (uri != null) exportUserDictionary(uri)
        }

    private val userDictionaryImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importUserDictionary(uri)
        }

    private val otherDictImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importOtherDictionary(uri, pendingOtherDictFormat)
        }

    private val learnDictionaryExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) exportLearnDictionary(uri)
        }

    private val ngWordExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null) exportNgWordDictionary(uri)
        }

    private val ngWordImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importNgWordDictionary(uri)
        }

    override fun onCommonPreferencesCreated() {
        findPreference<SwitchPreferenceCompat>(AppPreference.BACKUP_USER_DICTIONARY_KEY)
            ?.setOnPreferenceChangeListener { _, newValue ->
                if (newValue == false) {
                    UserDictionaryBackupStore.clearSnapshot(requireContext().filesDir)
                }
                true
            }

        findPreference<Preference>("pref_backup_export")?.setOnPreferenceClickListener {
            val fileName = "jasmine_prefs_backup_${System.currentTimeMillis()}.json"
            settingsExportLauncher.launch(fileName)
            true
        }

        findPreference<Preference>("pref_backup_import")?.setOnPreferenceClickListener {
            settingsImportLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
            true
        }

        findPreference<Preference>("pref_backup_user_dictionary_export")?.setOnPreferenceClickListener {
            userDictionaryExportLauncher.launch("user_dictionary_backup.txt")
            true
        }

        findPreference<Preference>("pref_backup_user_dictionary_import")?.setOnPreferenceClickListener {
            userDictionaryImportLauncher.launch(arrayOf("*/*"))
            true
        }

        findPreference<Preference>("pref_backup_user_dictionary_other_import")?.setOnPreferenceClickListener {
            showOtherDictImportDialog()
            true
        }

        findPreference<Preference>("pref_backup_learn_dictionary_export")?.setOnPreferenceClickListener {
            learnDictionaryExportLauncher.launch("learned_dictionary_backup.json")
            true
        }

        findPreference<Preference>("pref_backup_ng_word_export")?.setOnPreferenceClickListener {
            ngWordExportLauncher.launch("ng_words.json")
            true
        }

        findPreference<Preference>("pref_backup_ng_word_import")?.setOnPreferenceClickListener {
            ngWordImportLauncher.launch(arrayOf("*/*"))
            true
        }
    }

    private fun showOtherDictImportDialog() {
        val items = arrayOf(
            getString(R.string.other_dict_format_auto),
            getString(R.string.other_dict_format_google_jp_input),
            getString(R.string.other_dict_format_microsoft_ime),
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.other_dict_import_dialog_title)
            .setItems(items) { _, which ->
                pendingOtherDictFormat = when (which) {
                    1 -> OtherDictFormat.GOOGLE_JP_INPUT
                    2 -> OtherDictFormat.MICROSOFT_IME
                    else -> OtherDictFormat.AUTO
                }
                otherDictImportLauncher.launch(
                    arrayOf("text/plain", "text/tab-separated-values", "text/*", "*/*")
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun exportUserDictionary(uri: Uri) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withContext(Dispatchers.IO + NonCancellable) {
                runCatching {
                    val words = userDictionaryRepository.allWordsSuspend()
                    if (words.isEmpty()) return@runCatching false
                    writeTextToUri(appContext, uri, DictionaryBackupCodec.encodeUserWords(words))
                    true
                }
            }
            if (!isAdded) return@launch
            result.onSuccess { exported ->
                showToast(
                    getString(
                        if (exported) R.string.success_to_export_string
                        else R.string.there_is_no_word_to_export
                    )
                )
            }.onFailure {
                showToast(getString(R.string.fail_to_export_string))
            }
        }
    }

    private fun importUserDictionary(uri: Uri) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withContext(Dispatchers.IO + NonCancellable) {
                runCatching {
                    val json = readTextFromUri(appContext, uri)
                    val decoded = DictionaryBackupCodec.decodeUserWords(json)
                    val insertedCount = if (decoded.entries.isNotEmpty()) {
                        userDictionaryRepository.insertAll(decoded.entries)
                    } else {
                        0
                    }
                    ImportSummary(
                        insertedCount = insertedCount,
                        skippedCount = decoded.skippedCount,
                    )
                }
            }
            if (!isAdded) return@launch
            result.onSuccess { summary ->
                showImportToast(summary.insertedCount, summary.skippedCount)
            }.onFailure {
                showToast(getString(R.string.fail_to_import_string), Toast.LENGTH_LONG)
            }
        }
    }

    private fun importOtherDictionary(uri: Uri, format: OtherDictFormat) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withContext(Dispatchers.IO + NonCancellable) {
                runCatching {
                    val bytes = readBytesFromUri(appContext, uri)
                    val words = DictionaryBackupCodec.decodeOtherDictionaryBytes(bytes, format)
                    val insertedCount = if (words.isNotEmpty()) {
                        userDictionaryRepository.insertAll(words)
                    } else {
                        0
                    }
                    OtherDictImportSummary(
                        parsedCount = words.size,
                        insertedCount = insertedCount,
                    )
                }
            }
            if (!isAdded) return@launch
            result.onSuccess { summary ->
                if (summary.parsedCount == 0) {
                    showToast(getString(R.string.other_dict_import_no_entries), Toast.LENGTH_LONG)
                } else {
                    showToast(
                        "${summary.insertedCount}${getString(R.string.import_text_string)}",
                        Toast.LENGTH_LONG,
                    )
                }
            }.onFailure {
                showToast(getString(R.string.fail_to_import_string), Toast.LENGTH_LONG)
            }
        }
    }

    private fun exportLearnDictionary(uri: Uri) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withContext(Dispatchers.IO + NonCancellable) {
                runCatching {
                    val entries = learnRepository.allSuspend()
                    if (entries.isEmpty()) return@runCatching false
                    writeTextToUri(appContext, uri, DictionaryBackupCodec.encodeLearnedCandidates(entries))
                    true
                }
            }
            if (!isAdded) return@launch
            result.onSuccess { exported ->
                showToast(
                    getString(
                        if (exported) R.string.success_to_export_string
                        else R.string.there_is_no_word_to_export
                    )
                )
            }.onFailure {
                showToast(getString(R.string.fail_to_export_string))
            }
        }
    }

    private fun exportNgWordDictionary(uri: Uri) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withContext(Dispatchers.IO + NonCancellable) {
                runCatching {
                    val words = ngWordRepository.getAllNgWords()
                    if (words.isEmpty()) return@runCatching false
                    writeTextToUri(appContext, uri, DictionaryBackupCodec.encodeNgWords(words))
                    true
                }
            }
            if (!isAdded) return@launch
            result.onSuccess { exported ->
                showToast(
                    getString(
                        if (exported) R.string.success_to_export_string
                        else R.string.there_is_no_word_to_export
                    )
                )
            }.onFailure {
                showToast(getString(R.string.fail_to_export_string))
            }
        }
    }

    private fun importNgWordDictionary(uri: Uri) {
        val appContext = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withContext(Dispatchers.IO + NonCancellable) {
                runCatching {
                    val json = readTextFromUri(appContext, uri)
                    val decoded = DictionaryBackupCodec.decodeNgWords(json)
                    val insertedCount = if (decoded.entries.isNotEmpty()) {
                        ngWordRepository.addNgWords(decoded.entries)
                    } else {
                        0
                    }
                    ImportSummary(
                        insertedCount = insertedCount,
                        skippedCount = decoded.skippedCount,
                    )
                }
            }
            if (!isAdded) return@launch
            result.onSuccess { summary ->
                showImportToast(summary.insertedCount, summary.skippedCount)
            }.onFailure {
                showToast(getString(R.string.fail_to_import_string), Toast.LENGTH_LONG)
            }
        }
    }

    private fun readBytesFromUri(context: Context, uri: Uri): ByteArray {
        val resolver = context.contentResolver
        return resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Cannot open input stream")
    }

    private fun readTextFromUri(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        resolver.openInputStream(uri).use { input ->
            if (input == null) error("Cannot open input stream")
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
                return reader.readText()
            }
        }
    }

    private fun writeTextToUri(context: Context, uri: Uri, text: String) {
        val resolver = context.contentResolver
        val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: resolver.openOutputStream(uri)
        stream.use { out ->
            if (out == null) error("Cannot open output stream")
            OutputStreamWriter(out, Charsets.UTF_8).use { writer ->
                writer.write(text)
                writer.flush()
            }
        }
    }

    private fun showImportToast(
        insertedCount: Int,
        skippedCount: Int,
        duration: Int = Toast.LENGTH_SHORT,
    ) {
        val message = if (skippedCount > 0) {
            getString(R.string.backup_import_result_with_skipped, insertedCount, skippedCount)
        } else {
            "$insertedCount${getString(R.string.import_text_string)}"
        }
        showToast(message, duration)
    }

    private fun showToast(message: String, duration: Int = Toast.LENGTH_SHORT) {
        val ctx = context ?: return
        if (!isAdded) return
        Toast.makeText(ctx, message, duration).show()
    }

    companion object {
        private const val STATE_PENDING_OTHER_DICT_FORMAT = "pending_other_dict_format"
    }
}
