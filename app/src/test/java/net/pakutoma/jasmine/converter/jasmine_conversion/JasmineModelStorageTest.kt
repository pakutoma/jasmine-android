package net.pakutoma.jasmine.converter.jasmine_conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class JasmineModelStorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun isModelAssetFileNameFiltersCorrectly() {
        val allowed = listOf(
            "meta.txt",
            "model.txt",
            "vocab.fc",
            "uni.v2",
            "df.v2",
            "cwn1.v2",
            "w1.off.ef",
            "w2.id.pef",
            "w2.cnt",
            "chars.bin",
            "vec_in.nf4",
            "vec_in.i8",
            "vec_in.scale",
            "vec_sym.sign",
            "vec_sym.weight",
        )
        allowed.forEach { name ->
            assertTrue("Expected $name to be allowed", JasmineModelStorage.isModelAssetFileName(name))
        }

        val rejected = listOf(
            "README.md",
            ".gitattributes",
            ".DS_Store",
            "LICENSE",
            "NOTICE",
            "pack_report.json",
            "installed_model.json",
            "SHA256SUMS.txt",
            "notes.txt",
            "config.json",
        )
        rejected.forEach { name ->
            assertFalse("Expected $name to be rejected", JasmineModelStorage.isModelAssetFileName(name))
        }
    }

    @Test
    fun promoteStagedModelReplacesStaleFilesAndRecordsMetadata() {
        val stagingDir = tempFolder.newFolder("staging_1gb")
        val targetDir = tempFolder.newFolder("jasmine_conversion")

        // 事前に旧ファイルを置いておく
        File(targetDir, "stale_old_table.ovf").writeText("old")
        File(targetDir, "meta.txt").writeText("pack_version=1\n")

        writeValidStagedModel(stagingDir, extraFiles = mapOf("w1.off.ef" to "efdata", "vec_in.nf4" to "vecdata"))

        val source = JasmineModelSourceConfig(repoId = "pakutoma/test-repo", revision = "v1")
        JasmineModelStorage.promoteStagedModel(
            stagingDir = stagingDir,
            targetDir = targetDir,
            variantId = JasmineModelVariant.PACK_1GB.id,
            sourceConfig = source,
            installedAtMillis = 123456789L,
        )

        assertFalse("Staging dir should be cleaned up", stagingDir.exists())
        assertFalse("Stale file should be deleted", File(targetDir, "stale_old_table.ovf").exists())
        assertTrue(JasmineModelStorage.isModelReady(targetDir))
        assertTrue(File(targetDir, "w1.off.ef").isFile)
        assertTrue(File(targetDir, "vec_in.nf4").isFile)

        val info = JasmineModelStorage.inspectInstalledModel(targetDir)
        assertTrue(info.isReady)
        assertEquals("1gb", info.variantId)
        assertEquals(2, info.packVersion)
        assertEquals(10000, info.vocabSize)
        assertEquals(5000, info.vectorCount)
        assertEquals(256, info.vectorDim)
        assertEquals("svdp5_nf4", info.w2vMode)
        assertEquals(7, info.fileCount)
        assertEquals(123456789L, info.installedAtMillis)
        assertEquals("pakutoma/test-repo", info.repoId)
        assertEquals("v1", info.revision)
    }

    @Test
    fun promoteStagedModelFailsValidationWithoutTouchingExistingTarget() {
        val stagingDir = tempFolder.newFolder("staging_broken")
        val targetDir = tempFolder.newFolder("jasmine_conversion_existing")

        writeValidStagedModel(targetDir)
        // pack_version=1 の壊れたステージング
        writeValidStagedModel(stagingDir, packVersion = 1)

        try {
            JasmineModelStorage.promoteStagedModel(
                stagingDir = stagingDir,
                targetDir = targetDir,
                variantId = "1gb",
                sourceConfig = JasmineModelSourceConfig(),
            )
            fail("Expected IOException for unsupported pack_version")
        } catch (_: IOException) {
            // expected
        }

        // 既存の本番モデルが無傷であること
        val info = JasmineModelStorage.inspectInstalledModel(targetDir)
        assertTrue(info.isReady)
        assertEquals(2, info.packVersion)
    }

    @Test
    fun deleteInstalledModelRemovesTargetAndStaging() {
        val stagingRoot = tempFolder.newFolder("staging_root")
        val stagingChild = File(stagingRoot, "5gb").apply { mkdirs() }
        File(stagingChild, "w3.id.pef.part").writeText("partial")
        val targetDir = tempFolder.newFolder("jasmine_conversion_del")
        writeValidStagedModel(targetDir)

        assertTrue(JasmineModelStorage.isModelReady(targetDir))
        assertTrue(JasmineModelStorage.deleteInstalledModel(targetDir, stagingRoot))
        assertFalse(JasmineModelStorage.isModelReady(targetDir))
        assertFalse(targetDir.exists())
        assertFalse(stagingRoot.exists())
    }

    private fun writeValidStagedModel(
        dir: File,
        packVersion: Int = 2,
        extraFiles: Map<String, String> = emptyMap(),
    ) {
        File(dir, "meta.txt").writeText(
            """
            pack_version=$packVersion
            V=10000
            N=500000
            vecs=5000
            dim=256
            id_bits=21
            char_bits=16
            w2v_mode=svdp5_nf4
            w2v_which=sym
            """.trimIndent()
        )
        File(dir, "model.txt").writeText("tree\nversion=v4\n")
        File(dir, "vocab.fc").writeText("vocab")
        File(dir, "uni.v2").writeText("uni")
        File(dir, "df.v2").writeText("df")
        extraFiles.forEach { (name, content) ->
            File(dir, name).writeText(content)
        }
    }
}
