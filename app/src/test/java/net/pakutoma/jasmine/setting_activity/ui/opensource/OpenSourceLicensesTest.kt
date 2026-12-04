package net.pakutoma.jasmine.setting_activity.ui.opensource

import de.psdev.licensesdialog.licenses.ApacheSoftwareLicense20
import de.psdev.licensesdialog.licenses.MITLicense
import net.pakutoma.jasmine.setting_activity.other.FineWeb2License
import net.pakutoma.jasmine.setting_activity.other.NeologdLicense
import net.pakutoma.jasmine.setting_activity.other.SudachiLicense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenSourceLicensesTest {

    @Test
    fun licenseSpecsHaveNoDuplicatesAndContainRequiredEntries() {
        val specs = OpenSourceFragment.buildLicenseSpecs()
        val labels = specs.map { it.label }
        assertEquals("Duplicate license labels found", labels.size, labels.toSet().size)

        val requiredLabels = listOf(
            "Sumire Japanese Keyboard",
            "com.google.android.flexbox:flexbox",
            "com.google.code.gson:gson",
            "com.jakewharton.timber:timber",
            "org.jetbrains.kotlinx:kotlinx-coroutines-core",
            "com.afollestad.material-dialogs:core:3.3.0",
            "com.afollestad.material-dialogs:color:3.3.0",
            "Mozc",
            "SudachiDict",
            "mecab-ipadic-neologd",
            "English Speller Database (ESDB)",
            "FineWeb English Corpus",
            "FineWeb-2 Japanese Corpus",
        )
        requiredLabels.forEach { required ->
            assertTrue("Missing license entry: $required", required in labels)
        }

        // 誤記修正の確認
        val coroutines = specs.first { it.label == "org.jetbrains.kotlinx:kotlinx-coroutines-core" }
        assertTrue(coroutines.copyright.contains("JetBrains"))
        assertFalse(coroutines.copyright.contains("Wellington Costa"))
        assertTrue(coroutines.licenseFactory() is ApacheSoftwareLicense20)

        val dialogsCore = specs.first { it.label == "com.afollestad.material-dialogs:core:3.3.0" }
        assertTrue(dialogsCore.licenseFactory() is ApacheSoftwareLicense20)

        val sumire = specs.first { it.label == "Sumire Japanese Keyboard" }
        assertTrue(sumire.licenseFactory() is MITLicense)
        assertTrue(sumire.copyright.contains("Kazuma Naka"))
    }

    @Test
    fun customLicenseClassesProvideNonEmptyTextsAndAttributions() {
        val sudachi = SudachiLicense()
        assertTrue(sudachi.readFullTextFromResources(null).contains("UniDic"))
        assertTrue(sudachi.readFullTextFromResources(null).contains("FineWeb-2"))

        val neologd = NeologdLicense()
        val neologdFull = neologd.readFullTextFromResources(null)
        assertTrue(neologdFull.contains("株式会社はてな"))
        assertTrue(neologdFull.contains("日本郵便株式会社"))
        assertTrue(neologdFull.contains("スナフキん"))
        assertTrue(neologdFull.contains("工藤拓"))
        assertFalse(neologdFull.contains("&quot;"))

        val fw2 = FineWeb2License()
        assertTrue(fw2.readFullTextFromResources(null).contains("https://opendatacommons.org/licenses/by/1-0/"))
    }
}
