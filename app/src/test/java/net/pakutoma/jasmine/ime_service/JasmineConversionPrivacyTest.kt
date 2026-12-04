package net.pakutoma.jasmine.ime_service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class JasmineConversionPrivacyTest {

    private fun readRepoFile(relativePathFromRoot: String): String {
        val candidates = listOf(
            File(relativePathFromRoot),
            File("..", relativePathFromRoot),
        )
        return candidates.first { it.isFile }.readText()
    }

    @Test
    fun timberDebugTreeIsPlantedOnlyInDebugBuilds() {
        val src = readRepoFile("app/src/main/java/net/pakutoma/jasmine/setting_activity/Application.kt")
        assertTrue(
            "Application.kt must gate Timber.plant with BuildConfig.DEBUG",
            src.contains("if (BuildConfig.DEBUG)") && src.contains("Timber.plant(Timber.DebugTree())"),
        )
    }

    @Test
    fun conversionAndKeyboardSourcesDoNotCallAndroidUtilLogDirectly() {
        val targets = listOf(
            "app/src/main/java/net/pakutoma/jasmine/converter/jasmine_conversion/JasmineConversionRuntime.kt",
            "tenkey/src/main/java/net/pakutoma/jasmine/tenkey/TenKey.kt",
            "tenkey/src/main/java/net/pakutoma/jasmine/tenkey/number_panel/NumberSymbolPanelView.kt",
            "core/src/main/java/net/pakutoma/jasmine/core/domain/extensions/Drawable.kt",
        )
        for (path in targets) {
            val src = readRepoFile(path)
            assertFalse("$path must not import android.util.Log", src.contains("import android.util.Log"))
            assertFalse("$path must not call Log.d directly", src.contains("Log.d("))
            assertFalse("$path must not call Log.i directly", src.contains("Log.i("))
            assertFalse("$path must not call Log.e directly", src.contains("Log.e("))
        }
    }

    @Test
    fun passwordFieldsSkipJasmineConversionAndLeftContext() {
        val src = readRepoFile("app/src/main/java/net/pakutoma/jasmine/ime_service/IMEService.kt")
        val withFirstBlock = src.substringAfter("private suspend fun withJasmineConversionFirst(")
            .substringBefore("private suspend fun getJasmineConversionLeftContext(")
        val leftContextBlock = src.substringAfter("private suspend fun getJasmineConversionLeftContext(")
            .substringBefore("private suspend fun getLeftContext(")

        assertTrue(
            "withJasmineConversionFirst must skip password fields",
            withFirstBlock.contains("currentInputType.isPassword()"),
        )
        assertTrue(
            "getJasmineConversionLeftContext must skip password fields",
            leftContextBlock.contains("currentInputType.isPassword()"),
        )
    }
}
