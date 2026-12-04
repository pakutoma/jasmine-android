package net.pakutoma.jasmine.converter.mozc

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets

class MozcSegmenterDataReaderTest {

    @Test
    fun readsBundledSegmenterData() {
        val data = FileInputStream(asset("mozc/segmenter.dat")).use {
            MozcSegmenterDataReader().read(it)
        }

        assertTrue(data.lNumElements > 0)
        assertTrue(data.rNumElements > 0)
        assertTrue(data.lTable.isNotEmpty())
        assertTrue(data.rTable.isNotEmpty())
        assertTrue(data.bitArrayData.isNotEmpty())
        assertTrue(data.boundaryData.isNotEmpty())
    }

    @Test
    fun rejectsInvalidMagic() {
        val bytes = asset("mozc/segmenter.dat").readBytes()
        bytes[0] = 'B'.code.toByte()

        assertThrows(IllegalArgumentException::class.java) {
            MozcSegmenterDataReader().read(ByteArrayInputStream(bytes))
        }
    }

    @Test
    fun segmenterRejectsOutOfRangeIds() {
        val data = FileInputStream(asset("mozc/segmenter.dat")).use {
            MozcSegmenterDataReader().read(it)
        }
        val segmenter = MozcSegmenter(data)

        assertThrows(IllegalArgumentException::class.java) {
            segmenter.isBoundary(rid = data.lTable.size, lid = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            segmenter.isBoundary(rid = 0, lid = data.rTable.size)
        }
    }

    @Test
    fun readsNodeAttributeTable() {
        val table = FileInputStream(asset("mozc/node_attribute_by_lid.dat")).use {
            MozcNodeAttributeTableReader().read(it)
        }

        assertEquals(1, table.attributesFor(16))
        assertEquals(0, table.attributesFor(Int.MAX_VALUE))
    }

    @Test
    fun segmenterAndNodeAttributeManifestsMatchBundledBinaries() {
        val segmenterFile = asset("mozc/segmenter.dat")
        val data = FileInputStream(segmenterFile).use { MozcSegmenterDataReader().read(it) }
        val expectedSize = 4L + 7L * 4L +
            data.lTable.size * 2L +
            data.rTable.size * 2L +
            data.bitArrayData.size.toLong() +
            data.boundaryData.size * 2L
        assertEquals(expectedSize, segmenterFile.length())
        assertTrue(data.boundaryData.size >= 2 * (maxOf(data.lTable.size, data.rTable.size) - 1))

        val segmenterManifest = JsonParser.parseString(
            asset("mozc/segmenter_manifest.json").readText(StandardCharsets.UTF_8)
        ).asJsonObject
        val matrix = segmenterManifest.getAsJsonObject("matrix")
        assertEquals(data.lNumElements, matrix.get("l_num_elements").asInt)
        assertEquals(data.rNumElements, matrix.get("r_num_elements").asInt)
        assertEquals(data.lTable.size, matrix.get("l_table_size").asInt)
        assertEquals(data.rTable.size, matrix.get("r_table_size").asInt)
        assertEquals(data.bitArrayData.size, matrix.get("bitarray_size").asInt)
        assertEquals(data.boundaryData.size, matrix.get("boundary_data_size").asInt)

        val nodeAttributeManifest = JsonParser.parseString(
            asset("mozc/node_attribute_manifest.json").readText(StandardCharsets.UTF_8)
        ).asJsonObject
        val particleCount = nodeAttributeManifest.get("starts_with_particle_count").asInt
        assertTrue(particleCount > 0)
        val table = FileInputStream(asset("mozc/node_attribute_by_lid.dat")).use {
            MozcNodeAttributeTableReader().read(it)
        }
        val particleLids = nodeAttributeManifest.getAsJsonArray("starts_with_particle_lids")
        assertEquals(particleCount, particleLids.size())
        for (element in particleLids) {
            assertEquals(1, table.attributesFor(element.asInt))
        }
    }

    private fun asset(path: String): File {
        val candidates = listOf(
            File("app/src/main/assets", path),
            File("src/main/assets", path),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Missing test asset: $path")
    }
}
