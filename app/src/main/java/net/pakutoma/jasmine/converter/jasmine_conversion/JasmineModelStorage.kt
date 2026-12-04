package net.pakutoma.jasmine.converter.jasmine_conversion

import android.content.Context
import android.os.StatFs
import com.google.gson.Gson
import net.pakutoma.jasmine.BuildConfig
import java.io.File
import java.io.IOException

data class JasmineInstalledModelInfo(
    val isReady: Boolean,
    val variantId: String?,
    val packVersion: Int?,
    val vocabSize: Int?,
    val vectorCount: Int?,
    val vectorDim: Int?,
    val w2vMode: String?,
    val totalBytes: Long,
    val fileCount: Int,
    val installedAtMillis: Long?,
    val repoId: String?,
    val revision: String?,
)

internal data class JasmineInstalledMetadata(
    val variantId: String,
    val repoId: String,
    val revision: String,
    val installedAtMillis: Long,
    val fileNames: List<String>,
)

/**
 * アプリ専用内部ストレージ (`noBackupFilesDir`) 配下の `jasmine_conversion/` とステージング領域を管理する。
 *
 * IME ([JasmineConversionRuntime]) は `meta.txt` と `model.txt` の両方が揃っているときにモデルを読み込む契約のため、
 * インストール・入替・削除のいずれの操作でも「最初に本番の `meta.txt` を消し、全ファイル配置後の最後に `meta.txt` を置く」
 * ことで中途半端なテーブル読み込みを防ぐ。
 */
object JasmineModelStorage {

    const val MODEL_DIR_NAME = "jasmine_conversion"
    const val STAGING_ROOT_NAME = "jasmine_conversion_staging"
    const val INSTALLED_METADATA_FILE = "installed_model.json"
    private const val META_FILE = "meta.txt"
    private const val MODEL_FILE = "model.txt"
    private const val PACK_REPORT_FILE = "pack_report.json"

    private val gson = Gson()

    private val REQUIRED_CORE_FILES = setOf(
        META_FILE,
        MODEL_FILE,
        "vocab.fc",
        "uni.v2",
        "df.v2",
    )

    private val ALLOWED_EXTENSIONS = setOf(
        "txt",
        "fc",
        "v2",
        "ef",
        "pef",
        "cnt",
        "bin",
        "sign",
        "weight",
        "nf4",
        "i8",
        "scale",
    )

    fun modelDir(context: Context): File =
        File(context.noBackupFilesDir, MODEL_DIR_NAME)

    fun stagingRootDir(context: Context): File =
        File(context.noBackupFilesDir, STAGING_ROOT_NAME)

    fun legacyExternalModelDir(context: Context): File? =
        context.getExternalFilesDir(null)?.let { File(it, MODEL_DIR_NAME) }

    /**
     * IME ランタイムが参照するモデルディレクトリを返す。
     * 通常はアプリ専用内部ストレージ ([modelDir]) のみを使用する。
     * 開発時の `adb push` 手動配置は [BuildConfig.DEBUG] かつ内部領域にモデル未配置の場合のみフォールバックする。
     */
    fun runtimeModelDir(context: Context): File {
        val internalDir = modelDir(context)
        if (isModelReady(internalDir)) return internalDir
        if (BuildConfig.DEBUG) {
            val externalDir = legacyExternalModelDir(context)
            if (externalDir != null && isModelReady(externalDir)) {
                return externalDir
            }
        }
        return internalDir
    }

    fun stagingDirFor(stagingRoot: File, variantId: String): File =
        File(stagingRoot, variantId)

    /**
     * Hugging Face リポジトリ上のファイル名が JasmineConversion のモデル構成ファイルかどうか判定する。
     * README.md / .gitattributes / LICENSE / pack_report.json などの付帯ファイルは除外する。
     */
    fun isModelAssetFileName(fileName: String): Boolean {
        if (fileName.isBlank() || fileName.startsWith(".")) return false
        if (fileName == META_FILE || fileName == MODEL_FILE) return true
        if (fileName == PACK_REPORT_FILE || fileName == INSTALLED_METADATA_FILE) return false
        if (fileName.endsWith(".md", ignoreCase = true) ||
            fileName.endsWith(".json", ignoreCase = true) ||
            fileName.equals("LICENSE", ignoreCase = true) ||
            fileName.equals("NOTICE", ignoreCase = true)
        ) {
            return false
        }
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()
        return ext in ALLOWED_EXTENSIONS && ext != "txt"
    }

    fun isModelReady(dir: File): Boolean =
        File(dir, META_FILE).isFile && File(dir, MODEL_FILE).isFile

    fun inspectInstalledModel(dir: File): JasmineInstalledModelInfo {
        val metaFile = File(dir, META_FILE)
        val modelFile = File(dir, MODEL_FILE)
        val isReady = metaFile.isFile && modelFile.isFile

        val files = dir.listFiles()?.filter { it.isFile && it.name != INSTALLED_METADATA_FILE }.orEmpty()
        val totalBytes = files.sumOf { it.length() }
        val metaMap = if (metaFile.isFile) parseMeta(metaFile) else emptyMap()
        val installedMeta = readInstalledMetadata(dir)

        return JasmineInstalledModelInfo(
            isReady = isReady,
            variantId = installedMeta?.variantId ?: inferVariantIdFromBytes(totalBytes, isReady),
            packVersion = metaMap["pack_version"]?.toIntOrNull(),
            vocabSize = metaMap["V"]?.toIntOrNull(),
            vectorCount = metaMap["vecs"]?.toIntOrNull(),
            vectorDim = metaMap["dim"]?.toIntOrNull(),
            w2vMode = metaMap["w2v_mode"],
            totalBytes = totalBytes,
            fileCount = files.size,
            installedAtMillis = installedMeta?.installedAtMillis,
            repoId = installedMeta?.repoId,
            revision = installedMeta?.revision,
        )
    }

    /**
     * ステージングディレクトリの内容を検証し、本番ディレクトリへ安全に配置する。
     */
    @Throws(IOException::class)
    fun promoteStagedModel(
        stagingDir: File,
        targetDir: File,
        variantId: String,
        sourceConfig: JasmineModelSourceConfig,
        installedAtMillis: Long = System.currentTimeMillis(),
    ) {
        validateStagedDirectory(stagingDir)

        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("Failed to create model directory: $targetDir")
        }

        val stagedFiles = stagingDir.listFiles()
            ?.filter { it.isFile && isModelAssetFileName(it.name) }
            .orEmpty()
        val stagedNames = stagedFiles.map { it.name }.toSet()

        // 1. IME が途中状態の表を読まないよう、本番の meta.txt を先に除去する
        val targetMeta = File(targetDir, META_FILE)
        if (targetMeta.exists() && !targetMeta.delete()) {
            throw IOException("Failed to remove previous meta.txt before model swap")
        }

        // 2. 新モデルに含まれない旧ファイルを削除する
        targetDir.listFiles()?.forEach { existing ->
            if (existing.isFile && existing.name !in stagedNames && existing.name != INSTALLED_METADATA_FILE) {
                existing.delete()
            }
        }

        // 3. meta.txt 以外の全ファイルを配置する
        for (stagedFile in stagedFiles) {
            if (stagedFile.name == META_FILE) continue
            moveOrCopyReplacing(stagedFile, File(targetDir, stagedFile.name))
        }

        // 4. 最後に meta.txt を配置し、IME から見て準備完了にする
        val stagedMeta = File(stagingDir, META_FILE)
        moveOrCopyReplacing(stagedMeta, targetMeta)

        // 5. インストール済みメタデータを記録
        val metadata = JasmineInstalledMetadata(
            variantId = variantId,
            repoId = sourceConfig.repoId,
            revision = sourceConfig.revision,
            installedAtMillis = installedAtMillis,
            fileNames = stagedNames.sorted(),
        )
        File(targetDir, INSTALLED_METADATA_FILE).writeText(gson.toJson(metadata))

        // 6. 空になったステージングディレクトリを掃除
        stagingDir.deleteRecursively()
    }

    /**
     * インストール済みモデルを削除する（先に meta.txt を削除）。
     */
    fun deleteInstalledModel(targetDir: File, stagingRoot: File? = null): Boolean {
        val metaFile = File(targetDir, META_FILE)
        if (metaFile.exists()) {
            metaFile.delete()
        }
        val deletedTarget = if (targetDir.exists()) targetDir.deleteRecursively() else true
        stagingRoot?.let {
            if (it.exists()) it.deleteRecursively()
        }
        return deletedTarget
    }

    fun clearStaging(stagingDir: File) {
        if (stagingDir.exists()) {
            stagingDir.deleteRecursively()
        }
    }

    fun availableStorageBytes(dir: File): Long? {
        val existing = generateSequence(dir) { it.parentFile }.firstOrNull { it.exists() } ?: return null
        return runCatching { StatFs(existing.absolutePath).availableBytes }.getOrNull()
    }

    @Throws(IOException::class)
    internal fun validateStagedDirectory(stagingDir: File) {
        for (required in REQUIRED_CORE_FILES) {
            val file = File(stagingDir, required)
            if (!file.isFile || file.length() <= 0L) {
                throw IOException("Required model file is missing or empty: $required")
            }
        }
        val meta = parseMeta(File(stagingDir, META_FILE))
        val packVersion = meta["pack_version"]?.toIntOrNull()
        if (packVersion != 2) {
            throw IOException("Unsupported model pack_version=$packVersion (expected 2)")
        }
        if (meta["V"]?.toIntOrNull() == null || meta["N"]?.toLongOrNull() == null) {
            throw IOException("meta.txt is missing required V or N entries")
        }
    }

    internal fun parseMeta(metaFile: File): Map<String, String> =
        runCatching {
            metaFile.readLines()
                .filter { '=' in it }
                .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        }.getOrDefault(emptyMap())

    private fun readInstalledMetadata(dir: File): JasmineInstalledMetadata? {
        val file = File(dir, INSTALLED_METADATA_FILE)
        if (!file.isFile) return null
        return runCatching {
            gson.fromJson(file.readText(), JasmineInstalledMetadata::class.java)
        }.getOrNull()
    }

    private fun inferVariantIdFromBytes(totalBytes: Long, isReady: Boolean): String? {
        if (!isReady || totalBytes <= 0L) return null
        val gb = totalBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return when {
            gb < 2.5 -> JasmineModelVariant.PACK_1GB.id
            gb < 7.5 -> JasmineModelVariant.PACK_5GB.id
            else -> JasmineModelVariant.PACK_10GB.id
        }
    }

    @Throws(IOException::class)
    private fun moveOrCopyReplacing(source: File, destination: File) {
        if (destination.exists() && !destination.delete()) {
            throw IOException("Failed to overwrite existing file: ${destination.name}")
        }
        if (source.renameTo(destination)) {
            return
        }
        source.inputStream().use { input ->
            destination.outputStream().use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        source.delete()
    }
}
