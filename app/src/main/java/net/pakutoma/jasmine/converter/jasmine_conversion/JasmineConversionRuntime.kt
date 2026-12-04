package net.pakutoma.jasmine.converter.jasmine_conversion

import android.content.ComponentCallbacks2
import android.content.res.AssetManager
import android.os.SystemClock
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import net.pakutoma.jasmine.BuildConfig
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import timber.log.Timber
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * IME から JasmineConversion を呼ぶ口。表とモデルは外部ファイルの jasmine_conversion/ (tools/jasmine_conversion_push.sh で配置)。
 * 置いていなければ何もしない (今の変換のまま)。
 *
 * すべての JasmineConversionTables / JasmineConversionDraftConverter 操作を単一ワーカースレッド (JasmineConversion-Worker) 上で直列実行することで、
 * 1) TableCache がスレッド数倍に増殖するのを防止 (単一キャッシュ上限固定)
 * 2) ホットパス無ロックによる高速性を維持
 * 3) onFinishInputView 60 秒後および onTrimMemory 時の MADV_DONTNEED / キャッシュ解放をレース無く実行
 * する。
 */
class JasmineConversionRuntime(
    private val dir: File,
    private val completionRerankerLoader: (() -> JasmineCompletionReranker?)? = null,
) {
    constructor(dir: File, assetManager: AssetManager) : this(
        dir = dir,
        completionRerankerLoader = { JasmineCompletionReranker.openFromAssets(assetManager) },
    )

    private val workerExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "JasmineConversion-Worker").apply { isDaemon = true }
    }
    private val workerDispatcher = workerExecutor.asCoroutineDispatcher()

    private var tables: JasmineConversionTables? = null
    @Volatile
    private var converter: JasmineConversionDraftConverter? = null
    @Volatile
    private var loadTried = false
    private var completionReranker: JasmineCompletionReranker? = null
    private var completionRerankerLoadTried = false
    private var idleReleaseFuture: ScheduledFuture<*>? = null

    /** モデルが読み込み済み、またはディスク上にモデルファイルが存在する場合に true。 */
    fun isModelAvailable(): Boolean {
        if (converter != null) return true
        if (loadTried) return false
        return File(dir, "meta.txt").isFile && File(dir, "model.txt").isFile
    }

    private fun converterOnWorker(): JasmineConversionDraftConverter? {
        if (!loadTried) {
            loadTried = true
            if (File(dir, "meta.txt").isFile && File(dir, "model.txt").isFile) {
                val t0 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
                val loaded = runCatching {
                    val tbl = JasmineConversionTables(dir)
                    val mdl = LightGbmModel(File(dir, "model.txt"))
                    tbl to JasmineConversionDraftConverter(tbl, mdl)
                }.onFailure { err -> Timber.tag(TAG).e(err, "load failed: %s", dir) }.getOrNull()
                if (loaded != null) {
                    tables = loaded.first
                    converter = loaded.second
                    if (BuildConfig.DEBUG) {
                        Timber.tag(TAG).i(
                            "loaded=true %dms dir=%s V=%d vecs=%d dim=%d %s",
                            SystemClock.elapsedRealtime() - t0,
                            dir,
                            loaded.first.V,
                            loaded.first.vecs,
                            loaded.first.dim,
                            loaded.first.madviseSummary,
                        )
                    }
                } else if (BuildConfig.DEBUG) {
                    Timber.tag(TAG).i("loaded=false %dms dir=%s", SystemClock.elapsedRealtime() - t0, dir)
                }
            } else {
                Timber.tag(TAG).i("no tables/model in %s", dir)
            }
        }
        return converter
    }

    /** 左文脈 left のもとでの reading の JasmineConversion の 1 位。表がない・経路がない・長すぎるときは null。 */
    suspend fun convert(
        engine: KanaKanjiEngine,
        userDictionaryRepository: UserDictionaryRepository?,
        left: String,
        reading: String,
    ): String? {
        if (reading.isEmpty() || reading.length > MAX_READING) return null
        val t0 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L
        val (lattice, _) = engine.getDraftLatticeWords(
            input = reading,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = null,
        )
        val t1 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L
        val table = engine.connectionCostTable()
        val paths = convertNBestFromLattice(
            lattice = lattice,
            connection = table::cost,
            left = left,
            reading = reading,
            nBest = 1,
            latticeBuildNs = t1 - t0,
        )
        return paths?.firstOrNull()?.surface
    }

    /**
     * 既に構築済みの格子語列 [lattice] から JasmineConversion の上位 [nBest] 件を生成する。
     * 表がない・経路がない・入力が長すぎる・例外時は null を返し、呼び出し側で従来 Viterbi へフォールバックさせる。
     */
    suspend fun convertNBestFromLattice(
        lattice: List<KanaKanjiEngine.DraftLatticeWord>,
        connection: (Int, Int) -> Int,
        left: String,
        reading: String,
        nBest: Int,
        latticeBuildNs: Long = 0L,
    ): List<JasmineConversionDraftConverter.ConversionPath>? {
        if (reading.isEmpty() || reading.length > MAX_READING || nBest <= 0 || lattice.isEmpty()) {
            return null
        }
        val words = lattice.map {
            JasmineConversionDraftConverter.Word(
                start = it.start,
                len = it.readingLength,
                surface = it.surface,
                lid = it.leftId.toInt(),
                rid = it.rightId.toInt(),
                cost = it.cost,
            )
        }
        return withContext(workerDispatcher) {
            cancelIdleReleaseOnWorker()
            val conv = converterOnWorker() ?: return@withContext null
            val t2 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L
            val out = runCatching { conv.convertNBest(left, reading, words, connection, nBest = nBest) }
                .onFailure { err -> Timber.tag(TAG).e(err, "convertNBest failed") }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
            if (BuildConfig.DEBUG) {
                val t3 = SystemClock.elapsedRealtimeNanos()
                Timber.tag(TAG).i(
                    "len=%d left=%d words=%d nBest=%d lattice=%dms jasmine=%dms",
                    reading.length,
                    left.length,
                    words.size,
                    out?.size ?: 0,
                    latticeBuildNs / 1_000_000,
                    (t3 - t2) / 1_000_000,
                )
            }
            out
        }
    }

    private fun completionRerankerOnWorker(): JasmineCompletionReranker? {
        if (!completionRerankerLoadTried) {
            completionRerankerLoadTried = true
            val loader = completionRerankerLoader ?: return null
            val t0 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtime() else 0L
            completionReranker = runCatching { loader() }
                .onFailure { err -> Timber.tag(TAG).e(err, "completion reranker load failed") }
                .getOrNull()
            if (BuildConfig.DEBUG) {
                Timber.tag(TAG).i(
                    "completionReranker loaded=%s %dms",
                    completionReranker != null,
                    SystemClock.elapsedRealtime() - t0,
                )
            }
        }
        return completionReranker
    }

    /**
     * 既に構築済みの格子語列 [lattice] から JasmineConversion の上位 [nBest] 件を生成し、
     * 予測補完候補 [completions] がある場合は同一ワーカースレッド上でステートレス GBDT リランキングを適用する。
     */
    suspend fun convertNBestWithCompletionsFromLattice(
        lattice: List<KanaKanjiEngine.DraftLatticeWord>,
        connection: (Int, Int) -> Int,
        left: String,
        reading: String,
        nBest: Int,
        completions: List<KanaKanjiEngine.SystemCompletionHit>,
        latticeBuildNs: Long = 0L,
    ): List<JasmineCompletionReranker.RankedSuggestion>? {
        if (reading.isEmpty() || reading.length > MAX_READING || nBest <= 0 || lattice.isEmpty()) {
            return null
        }
        val words = lattice.map {
            JasmineConversionDraftConverter.Word(
                start = it.start,
                len = it.readingLength,
                surface = it.surface,
                lid = it.leftId.toInt(),
                rid = it.rightId.toInt(),
                cost = it.cost,
            )
        }
        return withContext(workerDispatcher) {
            cancelIdleReleaseOnWorker()
            val conv = converterOnWorker() ?: return@withContext null
            val tbl = tables
            val t2 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L
            val exactPaths = runCatching { conv.convertNBest(left, reading, words, connection, nBest = nBest) }
                .onFailure { err -> Timber.tag(TAG).e(err, "convertNBest failed") }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: return@withContext null
            val t3 = if (BuildConfig.DEBUG) SystemClock.elapsedRealtimeNanos() else 0L

            val reranker = if (completions.isNotEmpty() && tbl != null) {
                completionRerankerOnWorker()
            } else {
                null
            }
            val ranked = if (reranker != null && tbl != null) {
                runCatching {
                    reranker.rank(
                        tables = tbl,
                        converter = conv,
                        connection = connection,
                        left = left,
                        reading = reading,
                        exactPaths = exactPaths,
                        completions = completions,
                    )
                }.onFailure { err ->
                    Timber.tag(TAG).e(err, "completion rerank failed; falling back to exact paths")
                }.getOrNull()?.takeIf { it.isNotEmpty() }
            } else {
                null
            } ?: exactPaths.mapIndexed { idx, path ->
                JasmineCompletionReranker.RankedSuggestion(
                    surface = path.surface,
                    exactPath = path,
                    completionHit = null,
                    score = -idx.toDouble(),
                )
            }

            if (BuildConfig.DEBUG) {
                val t4 = SystemClock.elapsedRealtimeNanos()
                Timber.tag(TAG).i(
                    "len=%d left=%d words=%d nBest=%d compHits=%d out=%d lattice=%dms jasmine=%dms rerank=%.2fms",
                    reading.length,
                    left.length,
                    words.size,
                    exactPaths.size,
                    completions.size,
                    ranked.size,
                    latticeBuildNs / 1_000_000,
                    (t3 - t2) / 1_000_000,
                    (t4 - t3) / 1_000_000.0,
                )
            }
            ranked
        }
    }

    private fun cancelIdleReleaseOnWorker() {
        idleReleaseFuture?.cancel(false)
        idleReleaseFuture = null
    }

    /** キーボード再表示時: 保留中の 60 秒アイドル MADV_DONTNEED タイマーをキャンセルする。 */
    fun onStartInputView() {
        if (workerExecutor.isShutdown) return
        workerExecutor.execute { cancelIdleReleaseOnWorker() }
    }

    /** キーボード非表示時: 60 秒再表示が無ければ巨大コールドテーブルへ MADV_DONTNEED を実行する。 */
    fun onFinishInputView() {
        if (workerExecutor.isShutdown) return
        workerExecutor.execute {
            cancelIdleReleaseOnWorker()
            if (tables == null) return@execute
            idleReleaseFuture = workerExecutor.schedule(
                {
                    idleReleaseFuture = null
                    val tbl = tables ?: return@schedule
                    converter?.clearDecisionCache()
                    val (cnt, bytes) = tbl.releaseColdPages()
                    Timber.tag(TAG).i("idle60s MADV_DONTNEED: buffers=%d bytes=%dMiB", cnt, bytes / (1024 * 1024))
                },
                IDLE_RELEASE_DELAY_SEC,
                TimeUnit.SECONDS,
            )
        }
    }

    /** システムメモリ逼迫・UI 非表示時: 即座に MADV_DONTNEED とキャッシュ解放を実行して LMKD を回避する。 */
    fun onTrimMemory(level: Int) {
        if (workerExecutor.isShutdown) return
        val shouldRelease =
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        if (!shouldRelease) return
        workerExecutor.execute {
            cancelIdleReleaseOnWorker()
            val tbl = tables ?: return@execute
            tbl.clearCaches()
            converter?.clearDecisionCache()
            val (cnt, bytes) = tbl.releaseColdPages()
            Timber.tag(TAG).i("onTrimMemory(level=%d) MADV_DONTNEED+clearCache: buffers=%d bytes=%dMiB", level, cnt, bytes / (1024 * 1024))
        }
    }

    /**
     * モデルのダウンロード・切替・削除後に呼び出し、現在の表とキャッシュを安全に解放して
     * 次回変換時にディスク上の最新モデルを再読み込みさせる。
     */
    fun reload() {
        if (workerExecutor.isShutdown) return
        workerExecutor.execute {
            cancelIdleReleaseOnWorker()
            converter?.clearDecisionCache()
            tables?.clearCaches()
            tables?.releaseColdPages()
            tables = null
            converter = null
            loadTried = false
            Timber.tag(TAG).i("reloaded (cleared cached tables/model for next conversion): dir=%s", dir)
        }
    }

    fun onDestroy() {
        if (workerExecutor.isShutdown) return
        runCatching {
            workerExecutor.execute {
                cancelIdleReleaseOnWorker()
                converter?.clearDecisionCache()
                tables?.clearCaches()
                tables?.releaseColdPages()
            }
            workerExecutor.shutdown()
        }
    }

    companion object {
        private const val TAG = "JasmineConversion"
        const val MAX_READING = 100
        private const val IDLE_RELEASE_DELAY_SEC = 60L
    }
}
