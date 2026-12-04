package net.pakutoma.jasmine.converter.jasmine_conversion

import android.content.Context
import android.os.SystemClock
import net.pakutoma.jasmine.setting_activity.AppPreference
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

enum class JasmineModelDownloadErrorKind {
    INSUFFICIENT_STORAGE,
    NOT_FOUND,
    NETWORK_ERROR,
    VALIDATION_ERROR,
    UNKNOWN,
}

sealed class JasmineModelDownloadState {
    data object Idle : JasmineModelDownloadState()

    data class FetchingFileList(
        val variant: JasmineModelVariant,
    ) : JasmineModelDownloadState()

    data class Downloading(
        val variant: JasmineModelVariant,
        val currentFileName: String,
        val currentFileIndex: Int,
        val totalFileCount: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val bytesPerSecond: Long,
    ) : JasmineModelDownloadState() {
        val progressPercent: Int
            get() = if (totalBytes > 0L) {
                ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }
    }

    data class Installing(
        val variant: JasmineModelVariant,
    ) : JasmineModelDownloadState()

    data class Completed(
        val variant: JasmineModelVariant,
        val installedInfo: JasmineInstalledModelInfo,
    ) : JasmineModelDownloadState()

    data class Cancelled(
        val variant: JasmineModelVariant,
    ) : JasmineModelDownloadState()

    data class Failed(
        val variant: JasmineModelVariant,
        val errorKind: JasmineModelDownloadErrorKind,
        val detailMessage: String?,
        val requiredBytes: Long? = null,
        val availableBytes: Long? = null,
    ) : JasmineModelDownloadState()

    val isActive: Boolean
        get() = this is FetchingFileList || this is Downloading || this is Installing
}

/**
 * Jasmine 変換モデルのダウンロード・インストール・削除を管理するアプリ全体シングルトン。
 * 画面回転や画面遷移後もダウンロード状態を維持し、完了/削除時には IME の即時リロードを通知する。
 */
@Singleton
class JasmineModelDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreference: AppPreference,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = HuggingFaceModelClient()

    private val _downloadState = MutableStateFlow<JasmineModelDownloadState>(JasmineModelDownloadState.Idle)
    val downloadState: StateFlow<JasmineModelDownloadState> = _downloadState.asStateFlow()

    private var activeJob: Job? = null

    fun currentSourceConfig(): JasmineModelSourceConfig =
        JasmineModelSourceConfig().normalized()

    fun inspectInstalledModel(): JasmineInstalledModelInfo {
        val info = JasmineModelStorage.inspectInstalledModel(modelDir())
        val fallbackVariantId = appPreference.jasmine_model_installed_variant_id.ifBlank { null }
        return if (info.isReady && info.variantId == null && fallbackVariantId != null) {
            info.copy(variantId = fallbackVariantId)
        } else {
            info
        }
    }

    fun availableStorageBytes(): Long? =
        JasmineModelStorage.availableStorageBytes(modelDir())

    fun startDownload(
        variant: JasmineModelVariant,
        enableConversionOnComplete: Boolean = false,
    ) {
        if (_downloadState.value.isActive) return
        val source = currentSourceConfig()
        val targetDir = modelDir()
        val stagingRoot = stagingRootDir()
        val stagingDir = JasmineModelStorage.stagingDirFor(stagingRoot, variant.id)

        activeJob = scope.launch {
            _downloadState.value = JasmineModelDownloadState.FetchingFileList(variant)
            try {
                val remoteFiles = client.fetchModelFiles(source, variant)
                val totalBytes = remoteFiles.sumOf { max(0L, it.sizeBytes) }

                // 既存ステージング済みバイト数を考慮した追加必要容量チェック
                val alreadyStagedBytes = computeAlreadyStagedBytes(stagingDir, remoteFiles)
                val additionalNeeded = max(0L, totalBytes - alreadyStagedBytes) + STORAGE_HEADROOM_BYTES
                val availableBytes = JasmineModelStorage.availableStorageBytes(targetDir)
                if (availableBytes != null && availableBytes < additionalNeeded) {
                    _downloadState.value = JasmineModelDownloadState.Failed(
                        variant = variant,
                        errorKind = JasmineModelDownloadErrorKind.INSUFFICIENT_STORAGE,
                        detailMessage = null,
                        requiredBytes = additionalNeeded,
                        availableBytes = availableBytes,
                    )
                    return@launch
                }

                // 別のバリアントの古いステージングがあれば整理して容量を空ける
                cleanupOtherStagingDirs(stagingRoot, keepVariantId = variant.id)
                stagingDir.mkdirs()

                var completedFilesBytes = 0L
                val speedStartTimeMs = SystemClock.elapsedRealtime()
                var speedBaseBytes = alreadyStagedBytes
                var lastSpeedTimeMs = speedStartTimeMs
                var lastSpeedBytes = alreadyStagedBytes
                var smoothedBytesPerSec = 0L

                remoteFiles.forEachIndexed { index, remoteFile ->
                    val destFile = File(stagingDir, remoteFile.fileName)
                    val fileExpectedSize = max(0L, remoteFile.sizeBytes)
                    _downloadState.value = JasmineModelDownloadState.Downloading(
                        variant = variant,
                        currentFileName = remoteFile.fileName,
                        currentFileIndex = index + 1,
                        totalFileCount = remoteFiles.size,
                        downloadedBytes = completedFilesBytes,
                        totalBytes = totalBytes,
                        bytesPerSecond = smoothedBytesPerSec,
                    )

                    client.downloadFile(
                        source = source,
                        remoteFile = remoteFile,
                        destinationFile = destFile,
                    ) { bytesInCurrentFile ->
                        val overallDownloaded = (completedFilesBytes + bytesInCurrentFile)
                            .coerceAtMost(if (totalBytes > 0L) totalBytes else Long.MAX_VALUE)
                        val nowMs = SystemClock.elapsedRealtime()
                        val deltaMs = nowMs - lastSpeedTimeMs
                        if (deltaMs >= SPEED_SAMPLE_INTERVAL_MS) {
                            val deltaBytes = max(0L, overallDownloaded - lastSpeedBytes)
                            val instantBps = (deltaBytes * 1000L) / deltaMs
                            smoothedBytesPerSec = if (smoothedBytesPerSec == 0L) {
                                instantBps
                            } else {
                                (smoothedBytesPerSec * 7L + instantBps * 3L) / 10L
                            }
                            lastSpeedTimeMs = nowMs
                            lastSpeedBytes = overallDownloaded
                        } else if (smoothedBytesPerSec == 0L && nowMs > speedStartTimeMs) {
                            val deltaBytes = max(0L, overallDownloaded - speedBaseBytes)
                            smoothedBytesPerSec = (deltaBytes * 1000L) / (nowMs - speedStartTimeMs)
                        }

                        _downloadState.value = JasmineModelDownloadState.Downloading(
                            variant = variant,
                            currentFileName = remoteFile.fileName,
                            currentFileIndex = index + 1,
                            totalFileCount = remoteFiles.size,
                            downloadedBytes = overallDownloaded,
                            totalBytes = totalBytes,
                            bytesPerSecond = smoothedBytesPerSec,
                        )
                    }

                    completedFilesBytes += if (fileExpectedSize > 0L) fileExpectedSize else destFile.length()
                }

                _downloadState.value = JasmineModelDownloadState.Installing(variant)
                JasmineModelStorage.promoteStagedModel(
                    stagingDir = stagingDir,
                    targetDir = targetDir,
                    variantId = variant.id,
                    sourceConfig = source,
                )
                onModelInstallCompleted(
                    variantId = variant.id,
                    enableConversionOnComplete = enableConversionOnComplete,
                )

                val installedInfo = inspectInstalledModel()
                _downloadState.value = JasmineModelDownloadState.Completed(
                    variant = variant,
                    installedInfo = installedInfo,
                )
            } catch (_: CancellationException) {
                Timber.i("Jasmine model download cancelled: variant=%s", variant.id)
                _downloadState.value = JasmineModelDownloadState.Cancelled(variant)
            } catch (e: Exception) {
                Timber.e(e, "Jasmine model download failed: variant=%s", variant.id)
                val kind = classifyError(e)
                _downloadState.value = JasmineModelDownloadState.Failed(
                    variant = variant,
                    errorKind = kind,
                    detailMessage = e.message,
                )
            }
        }
    }

    fun cancelDownload() {
        activeJob?.cancel()
        activeJob = null
    }

    fun resetStateIfTerminal() {
        if (!_downloadState.value.isActive) {
            _downloadState.value = JasmineModelDownloadState.Idle
        }
    }

    fun deleteInstalledModel(): Boolean {
        if (_downloadState.value.isActive) {
            cancelDownload()
        }
        val deleted = JasmineModelStorage.deleteInstalledModel(
            targetDir = modelDir(),
            stagingRoot = stagingRootDir(),
        )
        appPreference.jasmine_model_installed_variant_id = ""
        appPreference.jasmine_conversion_enable_preference = false
        notifyModelUpdated()
        _downloadState.value = JasmineModelDownloadState.Idle
        return deleted
    }

    internal fun onModelInstallCompleted(
        variantId: String,
        enableConversionOnComplete: Boolean,
    ) {
        appPreference.jasmine_model_installed_variant_id = variantId
        if (enableConversionOnComplete) {
            appPreference.jasmine_conversion_enable_preference = true
        }
        appPreference.initial_model_setup_completed = true
        notifyModelUpdated()
    }

    private fun notifyModelUpdated() {
        appPreference.jasmine_model_generation = appPreference.jasmine_model_generation + 1L
    }

    private fun modelDir(): File = JasmineModelStorage.modelDir(context)

    private fun stagingRootDir(): File = JasmineModelStorage.stagingRootDir(context)

    private fun computeAlreadyStagedBytes(
        stagingDir: File,
        remoteFiles: List<HuggingFaceRemoteFile>,
    ): Long {
        if (!stagingDir.isDirectory) return 0L
        var sum = 0L
        for (remote in remoteFiles) {
            val complete = File(stagingDir, remote.fileName)
            val part = File(stagingDir, "${remote.fileName}.part")
            sum += when {
                complete.isFile && remote.sizeBytes > 0L && complete.length() == remote.sizeBytes ->
                    complete.length()
                part.isFile && (remote.sizeBytes <= 0L || part.length() < remote.sizeBytes) ->
                    part.length()
                else -> 0L
            }
        }
        return sum
    }

    private fun cleanupOtherStagingDirs(stagingRoot: File, keepVariantId: String) {
        stagingRoot.listFiles()?.forEach { child ->
            if (child.isDirectory && child.name != keepVariantId) {
                child.deleteRecursively()
            }
        }
    }

    private fun classifyError(e: Exception): JasmineModelDownloadErrorKind = when (e) {
        is HuggingFaceModelClient.HttpStatusException -> when (e.statusCode) {
            HttpURLConnection.HTTP_NOT_FOUND,
            HttpURLConnection.HTTP_UNAUTHORIZED,
            HttpURLConnection.HTTP_FORBIDDEN -> JasmineModelDownloadErrorKind.NOT_FOUND
            else -> JasmineModelDownloadErrorKind.NETWORK_ERROR
        }
        is UnknownHostException -> JasmineModelDownloadErrorKind.NETWORK_ERROR
        is IOException -> {
            val msg = e.message.orEmpty().lowercase()
            when {
                "sha-256" in msg || "pack_version" in msg || "meta.txt" in msg || "missing" in msg ->
                    JasmineModelDownloadErrorKind.VALIDATION_ERROR
                "no space" in msg || "enospc" in msg ->
                    JasmineModelDownloadErrorKind.INSUFFICIENT_STORAGE
                else -> JasmineModelDownloadErrorKind.NETWORK_ERROR
            }
        }
        else -> JasmineModelDownloadErrorKind.UNKNOWN
    }

    companion object {
        private const val STORAGE_HEADROOM_BYTES = 64L * 1024L * 1024L
        private const val SPEED_SAMPLE_INTERVAL_MS = 500L
    }
}
