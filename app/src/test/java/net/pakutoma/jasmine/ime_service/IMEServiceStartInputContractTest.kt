package net.pakutoma.jasmine.ime_service

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IMEServiceStartInputContractTest {

    @Test
    fun onStartInputFinishesEditorComposingTextAfterResettingImeState() {
        val source = imeServiceSource()
        val onStartInput = source.functionBody(
            start = "override fun onStartInput(",
            end = "private fun startKanaKanjiConversionSession(",
        ).stripLineComments()

        val restorePreviewOnRestartMatch = Regex(
            """if\s*\(\s*restarting\s*\)\s*\{\s*flickInputPreviewCoordinator\.cancel\(restore\s*=\s*true\)\s*\}""",
        ).find(onStartInput)
        val resetPreviewIndex = onStartInput.indexOf("flickInputPreviewCoordinator.resetForEditorSession()")
        val resetFlagsIndex = onStartInput.indexOf("resetAllFlags()")
        val finishComposingIndex = onStartInput.indexOf("finishComposingText()")

        assertTrue(
            "onStartInput must restore active flick preview before resetting when restarting in the same field",
            restorePreviewOnRestartMatch != null,
        )
        assertTrue("onStartInput must reset flick preview session", resetPreviewIndex >= 0)
        assertTrue("onStartInput must reset IME flags", resetFlagsIndex >= 0)
        assertTrue("onStartInput must finish leftover editor composing text", finishComposingIndex >= 0)
        assertTrue(
            "preview restoration on restart must run before resetForEditorSession()",
            restorePreviewOnRestartMatch!!.range.first < resetPreviewIndex,
        )
        assertTrue(
            "finishComposingText() must run after resetForEditorSession() so preview suppression is cleared",
            resetPreviewIndex < finishComposingIndex,
        )
        assertTrue(
            "finishComposingText() must run after resetAllFlags()",
            resetFlagsIndex < finishComposingIndex,
        )
    }

    private fun imeServiceSource(): String =
        listOf(
            File("app/src/main/java/net/pakutoma/jasmine/ime_service/IMEService.kt"),
            File("src/main/java/net/pakutoma/jasmine/ime_service/IMEService.kt"),
        ).first { it.isFile }.readText()

    private fun String.functionBody(start: String, end: String): String {
        val startIndex = indexOf(start)
        require(startIndex >= 0) { "Missing start marker: $start" }
        val endIndex = indexOf(end, startIndex + start.length)
        require(endIndex >= 0) { "Missing end marker: $end" }
        return substring(startIndex, endIndex)
    }

    private fun String.stripLineComments(): String =
        lineSequence()
            .map { line -> line.substringBefore("//") }
            .joinToString("\n")
}
