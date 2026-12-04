package net.pakutoma.jasmine.converter

import android.content.Context
import android.os.Debug
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.ime_service.di.KanaKanjiEngineEntryPoint
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.ceil
import kotlin.system.measureNanoTime

@RunWith(AndroidJUnit4::class)
class PrefixConversionPerformanceInstrumentedTest {

    @Test
    fun measureExactReportedInputAsItIsTyped() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("prefixConversionPerfProbe") == "true")
        val label = arguments.getString("conversionPerfLabel") ?: "prefix-conversion"
        val sessions = arguments.getString("conversionPerfIterations")?.toIntOrNull() ?: 30
        val candidateReportLimit = arguments.getString("conversionPerfCandidateLimit")?.toIntOrNull() ?: 12
        val nBest = arguments.getString("conversionPerfNBest")?.toIntOrNull() ?: 4
        val flickTypoCorrectionEnabled =
            arguments.getString("conversionPerfFlickTypoCorrection") == "true"
        val input = arguments.getString("conversionPerfInput")
            ?: "わたしのなまえはなかのかもしれないですね"
        val prefixes = input.indices.map { input.substring(0, it + 1) }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            KanaKanjiEngineEntryPoint::class.java,
        )
        val engine = entryPoint.kanaKanjiEngine()
        val repository = entryPoint.userDictionaryRepository()

        val firstElapsed = runSession(
            engine, repository, prefixes,
            flickTypoCorrectionEnabled, nBest,
        ).first
        repeat(2) {
            runSession(
                engine, repository, prefixes,
                flickTypoCorrectionEnabled,
                nBest,
            )
        }
        Runtime.getRuntime().gc()
        val usedHeapBefore = usedHeapBytes()
        val nativeHeapBefore = Debug.getNativeHeapAllocatedSize()
        val bytesBefore = runtimeStat("art.gc.bytes-allocated")
        val gcBefore = runtimeStat("art.gc.gc-count")
        val sessionTotals = ArrayList<Double>(sessions)
        val perPrefix = Array(prefixes.size) { ArrayList<Double>(sessions) }
        var finalCandidates: List<Candidate> = emptyList()
        repeat(sessions) {
            val (totalMs, measurements) = runSession(
                engine, repository, prefixes,
                flickTypoCorrectionEnabled,
                nBest,
            )
            sessionTotals += totalMs
            measurements.forEachIndexed { index, measurement ->
                perPrefix[index] += measurement.elapsedMs
                if (index == prefixes.lastIndex) finalCandidates = measurement.candidates
            }
        }
        val allocatedBytes = runtimeStat("art.gc.bytes-allocated") - bytesBefore
        val gcCount = runtimeStat("art.gc.gc-count") - gcBefore
        val usedHeapAfter = usedHeapBytes()
        val nativeHeapAfter = Debug.getNativeHeapAllocatedSize()
        Runtime.getRuntime().gc()
        Thread.sleep(100)
        val usedHeapAfterGc = usedHeapBytes()
        val nativeHeapAfterGc = Debug.getNativeHeapAllocatedSize()
        engine.convertForProbe(
            "ん", repository,
            flickTypoCorrectionEnabled,
            nBest,
        )
        val coldRebuildCandidates = engine.convertForProbe(
            input, repository,
            flickTypoCorrectionEnabled,
            nBest,
        )
        assertEquals(
            coldRebuildCandidates.take(12).candidateFingerprint(),
            finalCandidates.take(12).candidateFingerprint(),
        )
        val cancellationJob = async(Dispatchers.Default) {
            engine.convertForProbe(
                input.repeat(20), repository,
                flickTypoCorrectionEnabled,
                nBest,
            )
        }
        delay(1)
        val cancellationWasRunning = cancellationJob.isActive
        val cancellationLatencyNs = measureNanoTime { cancellationJob.cancelAndJoin() }

        val report = buildString {
            appendLine("label=$label")
            appendLine("device=${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} API ${android.os.Build.VERSION.SDK_INT}")
            appendLine("input=$input")
            appendLine("prefixCount=${prefixes.size}")
            appendLine("sessions=$sessions")
            appendLine("nBest=$nBest")
            appendLine("flickTypoCorrectionEnabled=$flickTypoCorrectionEnabled")
            appendLine("firstTypingTotalMs=$firstElapsed")
            appendLine("warmTypingTotalP50Ms=${percentile(sessionTotals, 0.50)}")
            appendLine("warmTypingTotalP95Ms=${percentile(sessionTotals, 0.95)}")
            appendLine("warmTypingTotalMaxMs=${sessionTotals.maxOrNull()}")
            appendLine("allocatedBytesPerSession=${allocatedBytes / sessions}")
            appendLine("allocatedBytesPerConversion=${allocatedBytes / (sessions * prefixes.size)}")
            appendLine("managedHeapBeforeBytes=$usedHeapBefore")
            appendLine("managedHeapAfterBytes=$usedHeapAfter")
            appendLine("managedHeapDeltaBytes=${usedHeapAfter - usedHeapBefore}")
            appendLine("managedHeapAfterGcBytes=$usedHeapAfterGc")
            appendLine("managedHeapRetainedDeltaBytes=${usedHeapAfterGc - usedHeapBefore}")
            appendLine("nativeHeapBeforeBytes=$nativeHeapBefore")
            appendLine("nativeHeapAfterBytes=$nativeHeapAfter")
            appendLine("nativeHeapDeltaBytes=${nativeHeapAfter - nativeHeapBefore}")
            appendLine("nativeHeapAfterGcBytes=$nativeHeapAfterGc")
            appendLine("nativeHeapRetainedDeltaBytes=${nativeHeapAfterGc - nativeHeapBefore}")
            appendLine("gcCount=$gcCount")
            appendLine("incrementalMatchesColdRebuild=true")
            appendLine("cancellationWasRunning=$cancellationWasRunning")
            appendLine("cancellationLatencyMs=${cancellationLatencyNs / 1_000_000.0}")
            appendLine("prefixMeasurementsMs")
            prefixes.forEachIndexed { index, prefix ->
                val values = perPrefix[index]
                appendLine("${prefix.length}\t$prefix\tavg=${values.average()}\tp50=${percentile(values, 0.50)}\tp95=${percentile(values, 0.95)}\tmax=${values.maxOrNull()}")
            }
            appendLine("finalCandidates")
            finalCandidates.take(candidateReportLimit).forEach {
                appendLine("${it.string}\t${it.score}\t${it.yomi.orEmpty()}\ttype=${it.type}\tlength=${it.length}")
            }
        }
        val outputDir = File(context.filesDir, "conversion-perf").apply { mkdirs() }
        File(outputDir, "$label.txt").writeText(report)
        println(report)
    }

    private suspend fun runSession(
        engine: KanaKanjiEngine,
        repository: UserDictionaryRepository,
        prefixes: List<String>,
        flickTypoCorrectionEnabled: Boolean,
        nBest: Int,
    ): Pair<Double, List<Measurement>> {
        val measurements = ArrayList<Measurement>(prefixes.size)
        val totalNs = measureNanoTime {
            prefixes.forEach { prefix ->
                lateinit var candidates: List<Candidate>
                val elapsedNs = measureNanoTime {
                    candidates = engine.convertForProbe(
                        prefix, repository,
                        flickTypoCorrectionEnabled,
                        nBest,
                    )
                }
                measurements += Measurement(elapsedNs / 1_000_000.0, candidates)
            }
        }
        return totalNs / 1_000_000.0 to measurements
    }

    private suspend fun KanaKanjiEngine.convertForProbe(
        input: String,
        repository: UserDictionaryRepository,
        flickTypoCorrectionEnabled: Boolean,
        nBest: Int,
    ): List<Candidate> {
        return getCandidates(
            input = input,
            n = nBest,
            userDictionaryRepository = repository,
            learnRepository = null,
            enableTypoCorrectionJapaneseFlick = flickTypoCorrectionEnabled,
            enableTypoCorrectionQwertyEnglish = false,
            typoCorrectionOffsetScore = 3000,
            beamWidth = 20,
        )
    }

    private fun runtimeStat(name: String): Long = Debug.getRuntimeStat(name)?.toLongOrNull() ?: 0L

    private fun usedHeapBytes(): Long = Runtime.getRuntime().run { totalMemory() - freeMemory() }

    private fun percentile(values: List<Double>, fraction: Double): Double {
        if (values.isEmpty()) return Double.NaN
        val sorted = values.sorted()
        return sorted[(ceil(sorted.size * fraction).toInt() - 1).coerceIn(sorted.indices)]
    }

    private data class Measurement(val elapsedMs: Double, val candidates: List<Candidate>)

    private fun List<Candidate>.candidateFingerprint(): List<String> = map {
        "${it.string}\u001f${it.score}\u001f${it.yomi.orEmpty()}\u001f${it.type}"
    }
}
