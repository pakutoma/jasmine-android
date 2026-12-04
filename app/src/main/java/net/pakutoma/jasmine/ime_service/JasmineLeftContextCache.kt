package net.pakutoma.jasmine.ime_service

/**
 * JasmineConversion 用の左文脈（カーソル直前の確定済み文字列）を未確定入力セッション単位でキャッシュする。
 *
 * 1 つの未確定セッション中に文字を追加・編集している間、未確定領域より左側の確定済み文字列は変化しない。
 * セッション先頭の 1 回だけメインスレッド上で `InputConnection.getTextBeforeCursor` を呼び出してキャッシュし、
 * 後続の打鍵で別スレッドから `InputConnection` IPC を連打・並行実行しないようにする。
 *
 * すべてのメソッドはメインスレッドから呼び出すことを前提とする。
 */
internal class JasmineLeftContextCache(
    private val maxLeftContextChars: Int = DEFAULT_MAX_LEFT_CONTEXT_CHARS,
) {
    private var cachedConnection: Any? = null
    private var cachedLeftContext: String? = null
    private var cachedCandidatesStart: Int? = null

    /**
     * キャッシュ済みの左文脈を返す。未取得または接続先が変わっている場合は [readTextBeforeCursor] で
     * 1 回だけ取得し、結果をキャッシュして返す。
     *
     * [readTextBeforeCursor] が `null`（タイムアウトや非対応エディタ等）を返した場合も、
     * 同じ未確定セッション内で同期問い合わせを連続させないよう空文字 `""` をキャッシュする。
     */
    fun getOrFetch(
        connectionKey: Any?,
        composingLength: Int,
        readTextBeforeCursor: (length: Int) -> CharSequence?,
    ): String {
        if (connectionKey == null) {
            invalidate()
            return ""
        }
        val cached = cachedLeftContext
        if (cached != null && cachedConnection === connectionKey) {
            return cached
        }
        val safeComposingLength = composingLength.coerceAtLeast(0)
        val raw = readTextBeforeCursor(safeComposingLength + maxLeftContextChars)
        val resolved = raw?.let { extractLeftContext(it.toString(), safeComposingLength) } ?: ""
        cachedConnection = connectionKey
        cachedLeftContext = resolved
        return resolved
    }

    /**
     * `onUpdateSelection` の通知を受けて必要に応じてキャッシュを無効化する。
     *
     * - 未確定領域が存在しない場合は、確定や外部カーソル移動・アプリ側テキスト変更が起きた可能性があるため無効化する。
     * - 未確定領域が存在する場合でも、未確定開始位置（[candidatesStart]）が前回から変化していれば
     *   左側の確定済みテキストが書き換わった可能性があるため無効化する。
     */
    fun onSelectionUpdated(candidatesStart: Int, candidatesEnd: Int) {
        if (candidatesStart < 0 || candidatesEnd < 0) {
            invalidate()
            return
        }
        val previousStart = cachedCandidatesStart
        if (previousStart != null && previousStart != candidatesStart) {
            invalidate()
        }
        cachedCandidatesStart = candidatesStart
    }

    /** キャッシュと追跡中の未確定開始位置を破棄する。 */
    fun invalidate() {
        cachedConnection = null
        cachedLeftContext = null
        cachedCandidatesStart = null
    }

    companion object {
        const val DEFAULT_MAX_LEFT_CONTEXT_CHARS = 100

        /**
         * `getTextBeforeCursor(composingLength + maxLeftContextChars, 0)` の戻り値から、
         * 未確定文字列を除外した現在行の左文脈（最後の改行より後ろ）を抽出する。
         */
        fun extractLeftContext(textBeforeCursor: String, composingLength: Int): String {
            return textBeforeCursor
                .dropLast(composingLength.coerceAtLeast(0))
                .substringAfterLast('\n')
        }
    }
}
