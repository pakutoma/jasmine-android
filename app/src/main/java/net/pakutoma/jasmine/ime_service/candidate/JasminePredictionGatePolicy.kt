package net.pakutoma.jasmine.ime_service.candidate

import net.pakutoma.jasmine.converter.engine.PredictionConfig
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineCompletionReranker
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineConversionRuntime
import net.pakutoma.jasmine.converter.session.CandidateQueryMode

/**
 * 1 回の候補クエリにおける Jasmine 変換・Jasmine 予測変換・英語予測の有効化判定。
 */
internal data class JasminePredictionGateDecision(
    val useUnifiedJasmineNBest: Boolean,
    val useJasminePrediction: Boolean,
    val useEnglishPrediction: Boolean,
) {
    /**
     * ベースの [PredictionConfig] に対し、このクエリでの英語予測有効状態を反映した設定を返す。
     */
    fun applyTo(baseConfig: PredictionConfig): PredictionConfig =
        if (baseConfig.englishPredictionEnabled == useEnglishPrediction) {
            baseConfig
        } else {
            baseConfig.copy(englishPredictionEnabled = useEnglishPrediction)
        }
}

/**
 * Jasmine 変換・Jasmine 予測変換・英語予測の実行条件を一元判定する純粋ポリシー。
 *
 * 英語予測は Jasmine 予測変換と同じ前提条件（モデル導入済み・Jasmine 変換 ON・Jasmine 予測 ON・
 * パスワード欄除外・カーソル右未確定文字列なし・NO_TAB_DEFAULT/PREDICTION モード）に加え、
 * `TYPE_TEXT_FLAG_NO_SUGGESTIONS` が指定されていない入力欄でのみ有効化する。
 *
 * [isModelAvailable] は、変換設定・モード・パスワード・入力長などの軽量な前提条件をすべて
 * 満たす場合にのみ遅延評価する。
 */
internal object JasminePredictionGatePolicy {

    fun resolve(
        input: String,
        mode: CandidateQueryMode,
        jasmineConversionEnabled: Boolean,
        jasminePredictionEnabled: Boolean,
        isPasswordInput: Boolean,
        isNoSuggestionsInput: Boolean,
        hasTailComposingText: Boolean,
        isModelAvailable: () -> Boolean,
    ): JasminePredictionGateDecision {
        val useUnifiedJasmineNBest =
            jasmineConversionEnabled &&
                mode != CandidateQueryMode.EISUKANA &&
                !isPasswordInput &&
                input.isNotEmpty() &&
                input.length <= JasmineConversionRuntime.MAX_READING &&
                isModelAvailable()
        val predictionContextAllowed =
            useUnifiedJasmineNBest &&
                jasminePredictionEnabled &&
                (mode == CandidateQueryMode.NO_TAB_DEFAULT || mode == CandidateQueryMode.PREDICTION) &&
                !hasTailComposingText
        val useJasminePrediction =
            predictionContextAllowed &&
                input.length in JasmineCompletionReranker.MIN_INPUT_LENGTH..JasmineCompletionReranker.MAX_INPUT_LENGTH
        val useEnglishPrediction =
            predictionContextAllowed &&
                !isNoSuggestionsInput
        return JasminePredictionGateDecision(
            useUnifiedJasmineNBest = useUnifiedJasmineNBest,
            useJasminePrediction = useJasminePrediction,
            useEnglishPrediction = useEnglishPrediction,
        )
    }
}
