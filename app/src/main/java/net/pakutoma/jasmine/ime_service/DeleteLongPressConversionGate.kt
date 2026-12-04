package net.pakutoma.jasmine.ime_service

import net.pakutoma.jasmine.ime_service.models.CandidateShowFlag

/**
 * 削除キー長押し連続削除中の未確定表示と非同期変換結果適用を制御するゲート。
 *
 * - リピート中は生の未確定文字列のみ描画し、毎回の非同期候補結果の UI 適用を抑止する。
 * - 指を離した（[finishRepeat]）直後から最終リフレッシュの収集開始（[onCandidateRefreshStarted]）
 *   までの微小な隙間にも古い非同期結果が割り込まないよう、抑止状態は収集開始まで維持する。
 */
internal class DeleteLongPressConversionGate {
    @Volatile
    private var repeating = false

    @Volatile
    private var candidateResultsSuspended = false

    @Synchronized
    fun beginRepeat(): Boolean {
        if (repeating) return false
        repeating = true
        candidateResultsSuspended = true
        return true
    }

    fun shouldRenderRawComposing(input: String): Boolean {
        return repeating && input.isNotEmpty()
    }

    fun mayApplyCandidateResult(): Boolean = !candidateResultsSuspended

    /**
     * 長押しリピートを終了し、指を離した後に 1 回だけ発行する最終リフレッシュ種別を返す。
     *
     * 候補結果の抑止はここでは解除せず、[onCandidateRefreshStarted] で解除する。
     */
    @Synchronized
    fun finishRepeat(input: String): CandidateShowFlag? {
        if (!repeating) return null
        repeating = false
        return if (input.isEmpty()) {
            CandidateShowFlag.Idle
        } else {
            CandidateShowFlag.Updating
        }
    }

    /**
     * `candidateRefreshRequests.collectLatest` の収集開始時に呼ぶ。
     *
     * リピート中に届いたリクエストではゲートを開かず、終了後の最終リフレッシュ収集開始時のみ再開放する。
     */
    @Synchronized
    fun onCandidateRefreshStarted() {
        if (!repeating) {
            candidateResultsSuspended = false
        }
    }

    /**
     * 入力セッション終了・破棄時のフェイルセーフ。
     * 万一終了コールバックを取りこぼしても変換抑止が固着しないよう即座にリセットする。
     */
    @Synchronized
    fun forceReset() {
        repeating = false
        candidateResultsSuspended = false
    }
}
