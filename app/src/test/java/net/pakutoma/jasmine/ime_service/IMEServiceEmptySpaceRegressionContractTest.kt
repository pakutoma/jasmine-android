package net.pakutoma.jasmine.ime_service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IMEServiceEmptySpaceRegressionContractTest {

    @Test
    fun imeServiceDoesNotShadowTopLevelResolveEmptySpaceForCurrentMode() {
        val source = imeServiceSource()
        assertFalse(
            "IMEService must not declare resolveEmptySpaceForCurrentMode because it shadows SpaceKeyResolverKt.resolveEmptySpaceForCurrentMode and causes StackOverflowError",
            source.contains("fun resolveEmptySpaceForCurrentMode(")
        )
        assertFalse(
            "IMEService bytecode must not contain a shadowing resolveEmptySpaceForCurrentMode method",
            IMEService::class.java.declaredMethods.any { it.name == "resolveEmptySpaceForCurrentMode" }
        )
    }

    @Test
    fun emptySpaceActionUsesExplicitInputModeInsteadOfMainLayoutBinding() {
        val source = imeServiceSource()

        val emptySpaceAction = source.functionBody(
            start = "private fun setSpaceKeyActionEnglishAndNumberEmpty(",
            end = "private var isFirstClickHasStringTail"
        )
        assertTrue(emptySpaceAction.contains("currentInputMode: InputMode"))
        assertFalse(emptySpaceAction.contains("mainLayoutBinding"))
        assertTrue(emptySpaceAction.contains("resolveEmptySpaceForCurrentMode("))
        assertTrue(emptySpaceAction.contains("currentInputMode = currentInputMode"))

        val normalSpaceClick = source.functionBody(
            start = "private fun handleSpaceKeyClick(",
            end = "private fun handleForceHalfWidthSpaceOrConvert("
        )
        assertTrue(normalSpaceClick.contains("currentInputMode = currentTenkeyInputMode(mainView)"))

        val physicalSpace = source.functionBody(
            start = "private fun handleJapaneseSpaceFloating(",
            end = "private fun handleJapaneseDpadLeft("
        )
        assertTrue(physicalSpace.contains("currentInputMode = currentInputModeForSession"))
    }

    @Test
    fun processCandidateTreatsEnglishAndEnglishTypoCandidatesAsFullReplacement() {
        val source = imeServiceSource()
        val processCandidate = source.functionBody(
            start = "private fun processCandidate(",
            end = "private fun commitLearnedCandidate("
        )
        val fullReplacementBranch = processCandidate.substringBefore("commitAndClearInput(candidate.string)")
        assertTrue(fullReplacementBranch.contains("CANDIDATE_TYPE_ENGLISH.toInt()"))
        assertTrue(fullReplacementBranch.contains("CANDIDATE_TYPE_ENGLISH_TYPO.toInt()"))
    }

    private fun imeServiceSource(): String =
        listOf(
            File("app/src/main/java/net/pakutoma/jasmine/ime_service/IMEService.kt"),
            File("src/main/java/net/pakutoma/jasmine/ime_service/IMEService.kt")
        ).first { it.isFile }.readText()

    private fun String.functionBody(start: String, end: String): String {
        val startIndex = indexOf(start)
        require(startIndex >= 0) { "Missing start marker: $start" }
        val endIndex = indexOf(end, startIndex + start.length)
        require(endIndex >= 0) { "Missing end marker: $end" }
        return substring(startIndex, endIndex)
    }
}
