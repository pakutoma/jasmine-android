package net.pakutoma.jasmine.converter

import android.content.Context
import android.os.Debug
import android.os.SystemClock
import android.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.ime_service.di.KanaKanjiEngineEntryPoint
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest
import kotlin.system.measureNanoTime

@RunWith(AndroidJUnit4::class)
class ConversionPerformanceInstrumentedProbeTest {
    @Test
    fun measureProductionDiConversionPerformance() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("conversionPerfProbe") == "true")

        val label = arguments.getString("conversionPerfLabel") ?: "instrumented"
        val warmup = arguments.getString("conversionPerfWarmup")?.toIntOrNull() ?: 2
        val iterations = arguments.getString("conversionPerfIterations")?.toIntOrNull() ?: 10
        val inputs = listOf(
            "きょう",
            "きょうはいいてんきですね",
            "とうきょうとちよだく",
            "けいたいでにほんごをへんかんする",
            "わたしはきのうともだちとえきまえであいました",
            "このあぷりのへんかんこうほをこうそくにしたい",
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        lateinit var entryPoint: KanaKanjiEngineEntryPoint
        val entryPointResolveNs = measureNanoTime {
            entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext,
                KanaKanjiEngineEntryPoint::class.java,
            )
        }
        lateinit var engine: KanaKanjiEngine
        lateinit var userDictionaryRepository: UserDictionaryRepository
        val productionSingletonResolveNs = measureNanoTime {
            engine = entryPoint.kanaKanjiEngine()
            userDictionaryRepository = entryPoint.userDictionaryRepository()
        }

        suspend fun convert(input: String): List<Candidate> {
            return engine.convertForProbe(
                input = input,
                userDictionaryRepository = userDictionaryRepository,
            )
        }

        val firstResults = LinkedHashMap<String, List<Candidate>>()
        val firstConversionNs = inputs.associateWith { input ->
            measureNanoTime {
                firstResults[input] = convert(input)
            }
        }

        repeat(warmup) {
            inputs.forEach { input ->
                convert(input)
            }
        }
        Runtime.getRuntime().gc()
        SystemClock.sleep(500)
        val pssBeforeKb = Debug.getPss()

        val warmResults = LinkedHashMap<String, List<Candidate>>()
        val warmConversionNs = inputs.associateWith { input ->
            measureNanoTime {
                repeat(iterations) {
                    warmResults[input] = convert(input)
                }
            }
        }

        val continuousInput = "このあぷりのへんかんこうほをこうそくにしたい"
        var continuousResult: List<Candidate> = emptyList()
        val continuousElapsedNs = measureNanoTime {
            repeat(iterations) {
                continuousResult = convert(continuousInput)
            }
        }
        Runtime.getRuntime().gc()
        SystemClock.sleep(500)
        val pssAfterKb = Debug.getPss()

        val report = buildString {
            appendLine("label=$label")
            appendLine("warmup=$warmup")
            appendLine("iterations=$iterations")
            appendLine("pssBeforeKb=$pssBeforeKb")
            appendLine("pssAfterKb=$pssAfterKb")
            appendLine("pssDeltaKb=${pssAfterKb - pssBeforeKb}")
            appendLine("entryPointResolveNs=$entryPointResolveNs")
            appendLine("productionSingletonResolveNs=$productionSingletonResolveNs")
            appendLine("fingerprint=${warmResults.fingerprint()}")
            appendLine("firstConversionUs")
            firstConversionNs.forEach { (input, elapsedNs) ->
                appendLine("$input\t${elapsedNs / 1_000.0}")
            }
            appendLine("warmAvgConversionUs")
            warmConversionNs.forEach { (input, elapsedNs) ->
                appendLine("$input\t${elapsedNs / iterations / 1_000.0}")
            }
            appendLine("sameInputContinuousAvgUs")
            appendLine("$continuousInput\t${continuousElapsedNs / iterations / 1_000.0}")
            appendLine("firstCandidates")
            firstResults.forEach { (input, candidates) ->
                appendLine("$input\t${candidates.take(12).joinToString(" / ") { "${it.string}:${it.score}" }}")
            }
            appendLine("warmCandidates")
            warmResults.forEach { (input, candidates) ->
                appendLine("$input\t${candidates.take(12).joinToString(" / ") { "${it.string}:${it.score}" }}")
            }
            appendLine("sameInputContinuousCandidates")
            appendLine("$continuousInput\t${continuousResult.take(12).joinToString(" / ") { "${it.string}:${it.score}" }}")
        }

        val outputDir = File(context.filesDir, "conversion-perf").apply { mkdirs() }
        File(outputDir, "$label.txt").writeText(report)
        println(report)
    }

    private suspend fun KanaKanjiEngine.convertForProbe(
        input: String,
        userDictionaryRepository: UserDictionaryRepository,
    ): List<Candidate> =
        getCandidates(
            input = input,
            n = 4,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = null,
            enableTypoCorrectionJapaneseFlick = false,
            enableTypoCorrectionQwertyEnglish = false,
            typoCorrectionOffsetScore = 3000,
            beamWidth = 20,
        )

    private fun Map<String, List<Candidate>>.fingerprint(): String {
        val payload = entries.joinToString("\n") { (input, candidates) ->
            input + "\t" + candidates.joinToString("\u001f") {
                listOf(
                    it.string,
                    it.type.toString(),
                    it.length.toString(),
                    it.score.toString(),
                    it.yomi.orEmpty(),
                    it.leftId?.toString().orEmpty(),
                    it.rightId?.toString().orEmpty(),
                ).joinToString("\u001e")
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
