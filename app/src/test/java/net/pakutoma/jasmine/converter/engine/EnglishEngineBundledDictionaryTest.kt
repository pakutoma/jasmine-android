package net.pakutoma.jasmine.converter.engine

import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import net.pakutoma.jasmine.converter.compact.CompactEnglishDictionaryReader
import net.pakutoma.jasmine.converter.english.louds.LOUDS
import net.pakutoma.jasmine.converter.english.louds.louds_with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.converter.english.tokenArray.TokenArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.ObjectInputStream
import java.nio.ByteBuffer
import java.util.zip.ZipInputStream

class EnglishEngineBundledDictionaryTest {

    companion object {
        private lateinit var reading: LOUDSWithTermId
        private lateinit var word: LOUDS
        private lateinit var token: TokenArray
        private lateinit var readingLbs: SuccinctBitVector
        private lateinit var readingLeaf: SuccinctBitVector
        private lateinit var wordLbs: SuccinctBitVector
        private lateinit var tokenBits: SuccinctBitVector
        private lateinit var engine: EnglishEngine

        private fun assetsDir(): File =
            listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }

        private fun <T> openObject(path: String, block: (ObjectInputStream) -> T): T {
            val file = File(assetsDir(), path)
            val stream = FileInputStream(file).let { f ->
                if (path.endsWith(".zip")) {
                    ZipInputStream(BufferedInputStream(f)).also { checkNotNull(it.nextEntry) }
                } else {
                    BufferedInputStream(f)
                }
            }
            return ObjectInputStream(stream).use(block)
        }

        @JvmStatic
        @BeforeClass
        fun setUpClass() {
            reading = openObject("english/reading.dat.zip") {
                LOUDSWithTermId().readExternalNotCompress(it)
            }
            word = openObject("english/word.dat") {
                LOUDS().readExternalNotCompress(it)
            }
            token = openObject("english/token.dat.zip") {
                TokenArray().readExternal(it)
            }
            readingLbs = SuccinctBitVector(reading.LBS)
            readingLeaf = SuccinctBitVector(reading.isLeaf)
            wordLbs = SuccinctBitVector(word.LBS)
            tokenBits = SuccinctBitVector(token.bitvector)
            engine = EnglishEngine().apply {
                buildEngine(
                    englishReadingLOUDS = reading,
                    englishWordLOUDS = word,
                    englishTokenArray = token,
                    englishSuccinctBitVectorLBSReading = readingLbs,
                    englishSuccinctBitVectorLBSWord = wordLbs,
                    englishSuccinctBitVectorReadingIsLeaf = readingLeaf,
                    englishSuccinctBitVectorTokenArray = tokenBits,
                )
            }
        }
    }

    @Test
    fun allReadingLeavesResolveToValidNonEmptyTokens() {
        val totalLeaves = reading.isLeaf.cardinality()
        assertTrue("Expected >100k English readings, got $totalLeaves", totalLeaves > 100_000)
        assertEquals(totalLeaves, reading.termIdsSaved.size)

        var resolvedLeaves = 0
        var resolvedTokens = 0
        var nodeIndex = reading.isLeaf.nextSetBit(0)
        while (nodeIndex >= 0) {
            val termId = reading.getTermId(nodeIndex, readingLeaf)
            assertTrue("Invalid termId $termId at nodeIndex=$nodeIndex", termId > 0)
            val entries = token.getListDictionaryByYomiTermId(termId, tokenBits)
            assertTrue("Empty tokens for termId=$termId", entries.isNotEmpty())
            for (entry in entries) {
                assertTrue("Cost out of expected range: ${entry.wordCost}", entry.wordCost in 500..25000)
                if (entry.nodeId != -1) {
                    val surface = word.getLetter(entry.nodeId, wordLbs)
                    assertTrue("Empty surface for nodeId=${entry.nodeId}", surface.isNotEmpty())
                }
                resolvedTokens++
            }
            resolvedLeaves++
            nodeIndex = reading.isLeaf.nextSetBit(nodeIndex + 1)
        }
        assertEquals(totalLeaves, resolvedLeaves)
        assertTrue("Expected resolvedTokens >= totalLeaves", resolvedTokens >= totalLeaves)
    }

    @Test
    fun predictiveSearchReturnsHighFrequencyWordsAndProperCasing() {
        val theCandidates = engine.getCandidates("th").map { it.string }
        assertTrue("Expected 'the' in 'th' candidates: $theCandidates", "the" in theCandidates)

        val onCandidates = engine.getCandidates("on").map { it.string }
        assertTrue("Expected 'on' in 'on' candidates: $onCandidates", "on" in onCandidates)

        val helpCandidates = engine.getCandidates("hel").map { it.string }
        assertTrue("Expected 'help' in 'hel' candidates: $helpCandidates", "help" in helpCandidates)

        val helloCandidates = engine.getCandidates("hell").map { it.string }
        assertTrue("Expected 'hello' in 'hell' candidates: $helloCandidates", "hello" in helloCandidates)

        val dontCandidates = engine.getCandidates("don").map { it.string }
        assertTrue("Expected \"don't\" in 'don' candidates: $dontCandidates", "don't" in dontCandidates)

        val cantCandidates = engine.getCandidates("cant").map { it.string }
        assertTrue("Expected \"can't\" in 'cant' candidates: $cantCandidates", "can't" in cantCandidates)

        val goodCandidates = engine.getCandidates("goo").map { it.string }
        assertTrue("Expected 'good' in 'goo' candidates: $goodCandidates", "good" in goodCandidates)

        val googleCandidates = engine.getCandidates("goog").map { it.string }
        assertTrue("Expected 'Google' in 'goog' candidates: $googleCandidates", "Google" in googleCandidates)

        val iphoneCandidates = engine.getCandidates("iph").map { it.string }
        assertTrue("Expected 'iPhone' in 'iph' candidates: $iphoneCandidates", "iPhone" in iphoneCandidates)

        val englishCandidates = engine.getCandidates("eng").map { it.string }
        assertTrue("Expected 'English' in 'eng' candidates: $englishCandidates", "English" in englishCandidates)

        val januaryCandidates = engine.getCandidates("jan").map { it.string }
        assertTrue("Expected 'January' in 'jan' candidates: $januaryCandidates", "January" in januaryCandidates)

        val iCandidates = engine.getCandidates("i").map { it.string }
        assertTrue("Expected 'I' in 'i' candidates: $iCandidates", "I" in iCandidates)
    }

    @Test
    fun noSuggestTabooWordsAreExcludedFromDictionary() {
        val blockedReadings = listOf(
            "fuck", "fucks", "fucked", "fucking", "fucker", "fuckers",
            "shit", "shits", "asshole", "assholes", "bullshit", "motherfucker",
        )
        for (blocked in blockedReadings) {
            val nodeIndex = reading.getNodeIndex(blocked, readingLbs)
            val isPresent = nodeIndex > 0 && reading.isLeaf[nodeIndex]
            assertFalse("Expected NOSUGGEST word '$blocked' to be excluded", isPresent)
        }
    }

    @Test
    fun noisyShortReadingsAreExcludedWhileCoreShortWordsRemain() {
        for (excluded in listOf("s", "m", "p", "th", "rd", "nd", "ja", "au", "nt", "hm")) {
            val nodeIndex = reading.getNodeIndex(excluded, readingLbs)
            val isPresent = nodeIndex > 0 && reading.isLeaf[nodeIndex]
            assertFalse("Expected noisy short reading '$excluded' to be excluded", isPresent)
        }
        for (kept in listOf("a", "i", "to", "of", "on", "ok", "ai", "im", "id")) {
            val nodeIndex = reading.getNodeIndex(kept, readingLbs)
            val isPresent = nodeIndex > 0 && reading.isLeaf[nodeIndex]
            assertTrue("Expected core short reading '$kept' to remain", isPresent)
        }
    }

    @Test
    fun typoCorrectionReturnsExpectedCorrections() {
        val candidates = engine.getCandidates("helo", enableTypoCorrection = true).map { it.string }
        assertTrue("Expected non-empty candidates for 'helo'", candidates.isNotEmpty())
        val typoCandidates = engine.getCandidates("teh", enableTypoCorrection = true).map { it.string }
        assertTrue("Expected non-empty candidates for 'teh'", typoCandidates.isNotEmpty())
        val exactTypo = engine.getCandidates("wrold", enableTypoCorrection = true).map { it.string }
        assertTrue("Expected 'wrold' fallback present", "wrold" in exactTypo)
    }

    @Test
    fun compactEnglishDictionaryMatchesBundledAssetsWhenGenerated() {
        val fromProp = System.getProperty("jasmine.compactSystemDictionaryDir")
            ?.let { File(it, "english/english.compact.kdict") }
        val compactFile = listOfNotNull(
            fromProp,
            File("build/generated/assets/generateDebugCompactSystemDictionary/english/english.compact.kdict"),
            File("app/build/generated/assets/generateDebugCompactSystemDictionary/english/english.compact.kdict"),
            File("build/generated/compactSystemDictionary/assets/english/english.compact.kdict"),
            File("app/build/generated/compactSystemDictionary/assets/english/english.compact.kdict"),
        ).firstOrNull { it.isFile } ?: return

        val compact = CompactEnglishDictionaryReader.read(ByteBuffer.wrap(compactFile.readBytes()))
        val compactEngine = EnglishEngine().apply {
            buildEngine(
                englishReadingLOUDS = compact.readingTrie,
                englishWordLOUDS = compact.wordTrie,
                englishTokenArray = compact.tokenArray,
                englishSuccinctBitVectorLBSReading = compact.readingLbsIndex,
                englishSuccinctBitVectorLBSWord = compact.wordLbsIndex,
                englishSuccinctBitVectorReadingIsLeaf = compact.readingLeafIndex,
                englishSuccinctBitVectorTokenArray = compact.tokenIndex,
            )
        }
        for (query in listOf("i", "th", "hel", "don", "goo", "iph", "jan")) {
            assertEquals(
                "Compact vs serialized mismatch for '$query'",
                engine.getCandidates(query),
                compactEngine.getCandidates(query),
            )
        }
        assertFalse(compactEngine.getCandidates("a").isEmpty())
    }
}
