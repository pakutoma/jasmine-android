package net.pakutoma.jasmine.converter

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.dictionary_override.DictionaryBinaryReader
import net.pakutoma.jasmine.dictionary_override.DictionaryFileKey
import net.pakutoma.jasmine.dictionary_override.DictionaryOverrideStore
import net.pakutoma.jasmine.dictionary_override.DictionaryOverrideValidator
import net.pakutoma.jasmine.dictionary_override.DictionarySourceResolver
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProductionConnectionMatrixRegressionTest {

    @Test
    fun dictionaryBinaryReaderLoadsAndCachesExactCompactConnectionMatrix() {
        val reader = productionDictionaryReader()

        val first = reader.loadConnectionMatrix(DictionaryFileKey.CONNECTION_ID)
        val second = reader.loadConnectionMatrix(DictionaryFileKey.CONNECTION_ID)

        assertSame(first, second)
        assertEquals(first.matrixSize * first.matrixSize, first.entryCount)
        assertFalse(first.javaClass.name.contains("ShortArrayCostTable"))
    }

    @Test
    fun productionConnectionMatrixKeepsCandidateOrder() = runBlocking {
        val productionMatrix = productionDictionaryReader().loadConnectionMatrix(DictionaryFileKey.CONNECTION_ID)
        val productionEngine = TestEngineFactory.create(connectionMatrix = productionMatrix)
        val referenceEngine = TestEngineFactory.create()
        val userDictionaryRepository = mock<UserDictionaryRepository>()
        whenever(userDictionaryRepository.commonPrefixSearchInUserDict(any())).thenReturn(emptyList())

        regressionInputs.forEach { input ->
            val expected = referenceEngine.convertForRegression(input, userDictionaryRepository)
            val actual = productionEngine.convertForRegression(input, userDictionaryRepository)

            assertEquals("candidates changed for $input", expected, actual)
        }
    }

    @Test
    fun conversionProducesExpectedSentenceWithMozcParityEnabled() = runBlocking {
        val engine = TestEngineFactory.create()
        val userDictionaryRepository = mock<UserDictionaryRepository>()
        whenever(userDictionaryRepository.commonPrefixSearchInUserDict(any())).thenReturn(emptyList())

        val result = engine.convertForRegression(
            input = "きょうはいいてんきですね",
            userDictionaryRepository = userDictionaryRepository,
        )

        assertEquals("今日はいい天気ですね", result.first().string)
    }

    private suspend fun KanaKanjiEngine.convertForRegression(
        input: String,
        userDictionaryRepository: UserDictionaryRepository,
    ): List<Candidate> =
        getCandidates(
            input = input,
            n = 20,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = null,
            enableTypoCorrectionJapaneseFlick = false,
            enableTypoCorrectionQwertyEnglish = false,
            typoCorrectionOffsetScore = 3000,
            beamWidth = 20,
        )

    private fun productionDictionaryReader(): DictionaryBinaryReader {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = DictionaryOverrideStore(context, DictionaryOverrideValidator())
        return DictionaryBinaryReader(
            resolver = DictionarySourceResolver(context, store),
            store = store,
        )
    }

    private companion object {
        val regressionInputs = listOf(
            "きょう",
            "きょうはいいてんきですね",
            "とうきょうとちよだく",
            "けいたいでにほんごをへんかんする",
            "わたしはきのうともだちとえきまえであいました",
            "このあぷりのへんかんこうほをこうそくにしたい",
        )
    }
}
