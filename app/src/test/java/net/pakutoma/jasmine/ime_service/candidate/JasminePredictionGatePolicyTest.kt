package net.pakutoma.jasmine.ime_service.candidate

import android.text.InputType
import android.view.inputmethod.EditorInfo
import kotlinx.coroutines.test.runTest
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.converter.engine.PredictionAggressiveness
import net.pakutoma.jasmine.converter.engine.PredictionConfig
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineCompletionReranker
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineConversionRuntime
import net.pakutoma.jasmine.converter.session.CandidateQueryMode
import net.pakutoma.jasmine.converter.session.KanaKanjiConversionSession
import net.pakutoma.jasmine.converter.session.KanaKanjiQueryRequest
import net.pakutoma.jasmine.ime_service.extensions.getCurrentInputTypeForIME2
import net.pakutoma.jasmine.ime_service.extensions.hasNoSuggestionsFlag
import net.pakutoma.jasmine.ime_service.extensions.isPassword
import net.pakutoma.jasmine.ime_service.state.InputTypeForIME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class JasminePredictionGatePolicyTest {

    @Test
    fun enablesEnglishPredictionInDefaultAndPredictionModesWhenJasminePredictionIsActive() {
        val baseConfig = PredictionConfig(
            japanesePredictionEnabled = false,
            englishPredictionEnabled = false,
            showSymbolCandidates = true,
            showEmojiCandidates = false,
            aggressiveness = PredictionAggressiveness.AGGRESSIVE,
        )

        listOf(CandidateQueryMode.NO_TAB_DEFAULT, CandidateQueryMode.PREDICTION).forEach { mode ->
            val decision = JasminePredictionGatePolicy.resolve(
                input = "jas",
                mode = mode,
                jasmineConversionEnabled = true,
                jasminePredictionEnabled = true,
                isPasswordInput = false,
                isNoSuggestionsInput = false,
                hasTailComposingText = false,
                isModelAvailable = { true },
            )

            assertTrue("Expected unified N-best enabled for $mode", decision.useUnifiedJasmineNBest)
            assertTrue("Expected Jasmine prediction enabled for $mode", decision.useJasminePrediction)
            assertTrue("Expected English prediction enabled for $mode", decision.useEnglishPrediction)

            val effective = decision.applyTo(baseConfig)
            assertTrue(effective.englishPredictionEnabled)
            assertFalse(effective.japanesePredictionEnabled)
            assertTrue(effective.showSymbolCandidates)
            assertFalse(effective.showEmojiCandidates)
            assertEquals(PredictionAggressiveness.AGGRESSIVE, effective.aggressiveness)
        }
    }

    @Test
    fun keepsEnglishPredictionEnabledAcrossValidInputLengthsOutsideJapaneseCompletionWindow() {
        val shortDecision = JasminePredictionGatePolicy.resolve(
            input = "j",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        assertTrue(shortDecision.useUnifiedJasmineNBest)
        assertEquals(1 >= JasmineCompletionReranker.MIN_INPUT_LENGTH, shortDecision.useJasminePrediction)
        assertTrue(shortDecision.useEnglishPrediction)

        val longInput = "a".repeat(JasmineCompletionReranker.MAX_INPUT_LENGTH + 1)
        assertTrue(longInput.length <= JasmineConversionRuntime.MAX_READING)
        val longDecision = JasminePredictionGatePolicy.resolve(
            input = longInput,
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        assertTrue(longDecision.useUnifiedJasmineNBest)
        assertFalse(longDecision.useJasminePrediction)
        assertTrue(longDecision.useEnglishPrediction)
    }

    @Test
    fun disablesEnglishPredictionWhenJasminePredictionToggleIsOff() {
        val decision = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = false,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )

        assertTrue(decision.useUnifiedJasmineNBest)
        assertFalse(decision.useJasminePrediction)
        assertFalse(decision.useEnglishPrediction)

        val effective = decision.applyTo(PredictionConfig(englishPredictionEnabled = true))
        assertFalse(effective.englishPredictionEnabled)
    }

    @Test
    fun disablesEnglishPredictionWhenConversionDisabledOrModelMissing() {
        val conversionOff = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = false,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        assertFalse(conversionOff.useUnifiedJasmineNBest)
        assertFalse(conversionOff.useJasminePrediction)
        assertFalse(conversionOff.useEnglishPrediction)

        val modelMissing = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { false },
        )
        assertFalse(modelMissing.useUnifiedJasmineNBest)
        assertFalse(modelMissing.useJasminePrediction)
        assertFalse(modelMissing.useEnglishPrediction)
    }

    @Test
    fun disablesEnglishPredictionInPasswordFieldOrWithTailComposingText() {
        val passwordDecision = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = true,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        assertFalse(passwordDecision.useUnifiedJasmineNBest)
        assertFalse(passwordDecision.useJasminePrediction)
        assertFalse(passwordDecision.useEnglishPrediction)

        val tailDecision = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = true,
            isModelAvailable = { true },
        )
        assertTrue(tailDecision.useUnifiedJasmineNBest)
        assertFalse(tailDecision.useJasminePrediction)
        assertFalse(tailDecision.useEnglishPrediction)
    }

    @Test
    fun disablesEnglishPredictionWhenEditorInfoHasNoSuggestionsFlagIncludingActionNext() {
        val romajiKeyEditorInfo = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_NEXT
        }
        val classifiedInputType = getCurrentInputTypeForIME2(romajiKeyEditorInfo)
        assertEquals(InputTypeForIME.TextNextLine, classifiedInputType)
        assertFalse(classifiedInputType.isPassword())
        assertTrue(romajiKeyEditorInfo.hasNoSuggestionsFlag())

        listOf(CandidateQueryMode.NO_TAB_DEFAULT, CandidateQueryMode.PREDICTION).forEach { mode ->
            val decision = JasminePredictionGatePolicy.resolve(
                input = "hel",
                mode = mode,
                jasmineConversionEnabled = true,
                jasminePredictionEnabled = true,
                isPasswordInput = classifiedInputType.isPassword(),
                isNoSuggestionsInput = romajiKeyEditorInfo.hasNoSuggestionsFlag(),
                hasTailComposingText = false,
                isModelAvailable = { true },
            )
            assertTrue(decision.useUnifiedJasmineNBest)
            assertTrue(decision.useJasminePrediction)
            assertFalse("Expected English prediction disabled for $mode", decision.useEnglishPrediction)
            assertFalse(decision.applyTo(PredictionConfig(englishPredictionEnabled = true)).englishPredictionEnabled)
        }
    }

    @Test
    fun defersModelAvailabilityCheckUntilLightweightPreconditionsPass() {
        var checkCount = 0
        val countChecks: () -> Boolean = {
            checkCount += 1
            true
        }

        // 変換 OFF
        JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = false,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = countChecks,
        )
        // 英数カナモード
        JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.EISUKANA,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = countChecks,
        )
        // パスワード欄
        JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = true,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = countChecks,
        )
        // 空入力
        JasminePredictionGatePolicy.resolve(
            input = "",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = countChecks,
        )
        // 最大長超過
        JasminePredictionGatePolicy.resolve(
            input = "a".repeat(JasmineConversionRuntime.MAX_READING + 1),
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = countChecks,
        )
        assertEquals(0, checkCount)

        // すべての前提条件を満たすときだけ 1 回だけ評価される
        val activeDecision = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = countChecks,
        )
        assertEquals(1, checkCount)
        assertTrue(activeDecision.useUnifiedJasmineNBest)
        assertTrue(activeDecision.useEnglishPrediction)
    }

    @Test
    fun disablesEnglishPredictionInConversionAndEisukanaModes() {
        val conversionDecision = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.CONVERSION,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        assertTrue(conversionDecision.useUnifiedJasmineNBest)
        assertFalse(conversionDecision.useJasminePrediction)
        assertFalse(conversionDecision.useEnglishPrediction)

        val eisukanaDecision = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.EISUKANA,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        assertFalse(eisukanaDecision.useUnifiedJasmineNBest)
        assertFalse(eisukanaDecision.useJasminePrediction)
        assertFalse(eisukanaDecision.useEnglishPrediction)
    }

    @Test
    fun disablesAllWhenInputIsEmptyOrExceedsMaxReading() {
        val emptyDecision = JasminePredictionGatePolicy.resolve(
            input = "",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        assertFalse(emptyDecision.useUnifiedJasmineNBest)
        assertFalse(emptyDecision.useJasminePrediction)
        assertFalse(emptyDecision.useEnglishPrediction)

        val tooLongDecision = JasminePredictionGatePolicy.resolve(
            input = "a".repeat(JasmineConversionRuntime.MAX_READING + 1),
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        assertFalse(tooLongDecision.useUnifiedJasmineNBest)
        assertFalse(tooLongDecision.useJasminePrediction)
        assertFalse(tooLongDecision.useEnglishPrediction)
    }

    @Test
    fun sessionReceivesEffectiveEnglishPredictionFlagPerRuntimeStateAndMode() = runTest {
        val engine = mock<KanaKanjiEngine>()
        whenever(
            engine.getCandidatesOriginal(
                input = any(),
                n = any(),
                userDictionaryRepository = anyOrNull(),
                learnRepository = anyOrNull(),
                enableTypoCorrectionJapaneseFlick = any(),
                enableTypoCorrectionQwertyEnglish = any(),
                typoCorrectionOffsetScore = any(),
                beamWidth = any(),
                predictionConfig = any(),
                fullSentenceResolver = anyOrNull(),
            )
        ).thenReturn(emptyList())
        whenever(
            engine.getCandidatesEnglishKana(
                input = any(),
                predictionConfig = any(),
            )
        ).thenReturn(emptyList())

        val session = KanaKanjiConversionSession(engine)
        val baseConfig = PredictionConfig(
            japanesePredictionEnabled = false,
            englishPredictionEnabled = false,
        )

        val enabledGate = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        session.query(
            KanaKanjiQueryRequest(
                input = "jas",
                mode = CandidateQueryMode.NO_TAB_DEFAULT,
                n = 4,
                userDictionaryRepository = null,
                learnRepository = null,
                typoCorrectionJapaneseFlickEnabled = false,
                typoCorrectionQwertyEnglishEnabled = false,
                typoCorrectionOffsetScore = 3000,
                beamWidth = 20,
                predictionConfig = enabledGate.applyTo(baseConfig),
            )
        )

        val disabledGate = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = false,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        session.query(
            KanaKanjiQueryRequest(
                input = "jas",
                mode = CandidateQueryMode.NO_TAB_DEFAULT,
                n = 4,
                userDictionaryRepository = null,
                learnRepository = null,
                typoCorrectionJapaneseFlickEnabled = false,
                typoCorrectionQwertyEnglishEnabled = false,
                typoCorrectionOffsetScore = 3000,
                beamWidth = 20,
                predictionConfig = disabledGate.applyTo(baseConfig),
            )
        )

        val noSuggestionsGate = JasminePredictionGatePolicy.resolve(
            input = "hel",
            mode = CandidateQueryMode.NO_TAB_DEFAULT,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = true,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        session.query(
            KanaKanjiQueryRequest(
                input = "hel",
                mode = CandidateQueryMode.NO_TAB_DEFAULT,
                n = 4,
                userDictionaryRepository = null,
                learnRepository = null,
                typoCorrectionJapaneseFlickEnabled = false,
                typoCorrectionQwertyEnglishEnabled = false,
                typoCorrectionOffsetScore = 3000,
                beamWidth = 20,
                predictionConfig = noSuggestionsGate.applyTo(baseConfig),
            )
        )

        val eisukanaGate = JasminePredictionGatePolicy.resolve(
            input = "jas",
            mode = CandidateQueryMode.EISUKANA,
            jasmineConversionEnabled = true,
            jasminePredictionEnabled = true,
            isPasswordInput = false,
            isNoSuggestionsInput = false,
            hasTailComposingText = false,
            isModelAvailable = { true },
        )
        session.query(
            KanaKanjiQueryRequest(
                input = "jas",
                mode = CandidateQueryMode.EISUKANA,
                n = 4,
                userDictionaryRepository = null,
                learnRepository = null,
                typoCorrectionJapaneseFlickEnabled = false,
                typoCorrectionQwertyEnglishEnabled = false,
                typoCorrectionOffsetScore = 3000,
                beamWidth = 20,
                predictionConfig = eisukanaGate.applyTo(baseConfig),
            )
        )

        val originalConfigCaptor = argumentCaptor<PredictionConfig>()
        verify(engine, org.mockito.kotlin.times(3)).getCandidatesOriginal(
            input = any(),
            n = any(),
            userDictionaryRepository = anyOrNull(),
            learnRepository = anyOrNull(),
            enableTypoCorrectionJapaneseFlick = any(),
            enableTypoCorrectionQwertyEnglish = any(),
            typoCorrectionOffsetScore = any(),
            beamWidth = any(),
            predictionConfig = originalConfigCaptor.capture(),
            fullSentenceResolver = anyOrNull(),
        )
        assertTrue(originalConfigCaptor.allValues[0].englishPredictionEnabled)
        assertFalse(originalConfigCaptor.allValues[1].englishPredictionEnabled)
        assertFalse(originalConfigCaptor.allValues[2].englishPredictionEnabled)

        val eisukanaConfigCaptor = argumentCaptor<PredictionConfig>()
        verify(engine).getCandidatesEnglishKana(
            input = any(),
            predictionConfig = eisukanaConfigCaptor.capture(),
        )
        assertFalse(eisukanaConfigCaptor.firstValue.englishPredictionEnabled)
    }
}
