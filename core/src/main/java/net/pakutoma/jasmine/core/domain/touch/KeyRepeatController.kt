package net.pakutoma.jasmine.core.domain.touch

import android.os.Handler
import android.os.Looper

/**
 * 遅延タスク実行の抽象スケジューラ（ホスト単体テストで決定的に差し替え可能）。
 */
interface RepeatScheduler {
    fun postDelayed(delayMs: Long, action: Runnable)
    fun removeCallbacks(action: Runnable)
}

/**
 * メインスレッドの [Handler] を用いる本番用スケジューラ。
 */
class MainLooperRepeatScheduler(
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : RepeatScheduler {
    override fun postDelayed(delayMs: Long, action: Runnable) {
        handler.postDelayed(action, delayMs.coerceAtLeast(0L))
    }

    override fun removeCallbacks(action: Runnable) {
        handler.removeCallbacks(action)
    }
}

/**
 * 削除キー・左右カーソルキー等で共通利用する長押しリピートタイマー制御クラス。
 *
 * - 初回は [initialDelayMs] 経過後に [onFirstLongPress] を 1 回発火する。
 * - その後は [cancel] されるまで [repeatIntervalMs] 間隔で [onRepeat] を連続発火する。
 * - すべての終了経路（離上・キャンセル・フリック移動・非表示・デタッチ等）から [cancel] を
 *   呼ぶことで暴走を確実に防ぐ。
 */
class KeyRepeatController(
    private val scheduler: RepeatScheduler = MainLooperRepeatScheduler(),
    private val defaultInitialDelayMs: Long = DEFAULT_INITIAL_DELAY_MS,
    private val defaultRepeatIntervalMs: Long = DEFAULT_REPEAT_INTERVAL_MS,
) {
    private var activeToken: Long = 0L
    private var activeRunnable: Runnable? = null
    private var activeOnRepeatEnd: (() -> Unit)? = null

    /**
     * 現在の押下セッションで既に初回長押しが発火したかどうか。
     * `ACTION_UP` 時に通常タップを二重発火させない判定に用いる。
     */
    var hasTriggeredLongPress: Boolean = false
        private set

    val isRunning: Boolean
        get() = activeRunnable != null

    fun start(
        initialDelayMs: Long = defaultInitialDelayMs,
        repeatIntervalMs: Long = defaultRepeatIntervalMs,
        onFirstLongPress: () -> Unit,
        onRepeat: () -> Unit = onFirstLongPress,
        onRepeatEnd: (() -> Unit)? = null,
    ) {
        cancel()
        val token = ++activeToken
        val safeInitialDelay = initialDelayMs.coerceAtLeast(1L)
        val safeRepeatInterval = repeatIntervalMs.coerceAtLeast(1L)
        activeOnRepeatEnd = onRepeatEnd

        lateinit var repeatRunnable: Runnable
        repeatRunnable = Runnable {
            if (activeToken != token) return@Runnable
            onRepeat()
            if (activeToken == token) {
                activeRunnable = repeatRunnable
                scheduler.postDelayed(safeRepeatInterval, repeatRunnable)
            }
        }

        val initialRunnable = Runnable {
            if (activeToken != token) return@Runnable
            hasTriggeredLongPress = true
            onFirstLongPress()
            if (activeToken == token) {
                activeRunnable = repeatRunnable
                scheduler.postDelayed(safeRepeatInterval, repeatRunnable)
            }
        }

        activeRunnable = initialRunnable
        scheduler.postDelayed(safeInitialDelay, initialRunnable)
    }

    /**
     * 進行中のタイマーを即時停止する。
     *
     * 初回長押しが既に発火していた場合のみ、[start] に渡された `onRepeatEnd` を 1 回呼び出す。
     *
     * @return 停止前に初回長押しが発火していた場合 true
     */
    fun cancel(): Boolean {
        val triggered = hasTriggeredLongPress
        val onEnd = activeOnRepeatEnd
        activeToken += 1L
        activeRunnable?.let { scheduler.removeCallbacks(it) }
        activeRunnable = null
        activeOnRepeatEnd = null
        hasTriggeredLongPress = false
        if (triggered) {
            onEnd?.invoke()
        }
        return triggered
    }

    companion object {
        const val DEFAULT_INITIAL_DELAY_MS = 400L
        const val DEFAULT_REPEAT_INTERVAL_MS = 50L
    }
}
