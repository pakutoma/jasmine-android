package net.pakutoma.jasmine.extension_dictionaries

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import org.junit.After
import org.junit.Before
import org.junit.Test

class BuildExtensionDictionaryTest {

    private lateinit var kanaKanjiEngine: KanaKanjiEngine

    @Before
    fun setup() {
        kanaKanjiEngine = KanaKanjiEngine()
        kanaKanjiEngine.buildSudachiDictionary(ApplicationProvider.getApplicationContext())
        kanaKanjiEngine.buildNeologdDictionary(ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() {
        kanaKanjiEngine.releaseSudachiDictionary()
        kanaKanjiEngine.releaseNeologdDictionary()
    }

    @Test
    fun buildSudachiDictionaryTest() = runBlocking {
        val candidates = kanaKanjiEngine.getCleanSudachi("あぎょう")
        println("clean sudachi: $candidates")
        assert(kanaKanjiEngine.isSudachiDictionaryInitialized())
    }

    @Test
    fun buildNeologdDictionaryTest() = runBlocking {
        val candidates = kanaKanjiEngine.getNeologd("あぎょう")
        println("neologd: $candidates")
        assert(kanaKanjiEngine.isNeologdDictionaryInitialized())
    }
}
