package net.pakutoma.jasmine.build

import groovy.json.JsonOutput
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

/**
 * Manual generator for `app/src/main/assets/mozc/{segmenter,node_attribute_by_lid}.dat`
 * and their JSON manifests from `tools/mozc_segmenter` `.def` rule files + `app/src/main/assets/id.def`.
 *
 * Intentionally NOT wired to `preBuild`; run `./gradlew :app:generateMozcSegmenterData`
 * only when updating the `.def` rule files or `id.def`.
 */
abstract class GenerateMozcSegmenterDataTask : DefaultTask() {

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val boundaryDef: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val segmenterDef: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val specialPosDef: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val idDef: RegularFileProperty

    @get:OutputFile abstract val segmenterDat: RegularFileProperty
    @get:OutputFile abstract val segmenterManifest: RegularFileProperty
    @get:OutputFile abstract val nodeAttributeDat: RegularFileProperty
    @get:OutputFile abstract val nodeAttributeManifest: RegularFileProperty

    private data class SegmenterRule(val left: Pattern, val right: Pattern, val result: Boolean)
    private data class BoundaryRule(val pattern: Pattern, val cost: Int)
    private class StateTable(val table: IntArray, val size: Int)

    @TaskAction
    fun generate() {
        val segmenterDatFile = segmenterDat.get().asFile
        segmenterDatFile.parentFile.mkdirs()

        val featuresById = ArrayList<String>()
        idDef.get().asFile.forEachLine(StandardCharsets.UTF_8) { line ->
            if (!isDataLine(line)) return@forEachLine
            val fields = line.trim().split(WHITESPACE_REGEX, limit = 2)
            if (fields.size < 2) return@forEachLine
            val id = fields[0].toInt()
            while (featuresById.size <= id) {
                featuresById.add("")
            }
            featuresById[id] = fields[1]
        }
        val idFeatureCount = featuresById.size
        specialPosDef.get().asFile.forEachLine(StandardCharsets.UTF_8) { line ->
            if (isDataLine(line)) {
                featuresById.add(line.trim().split(WHITESPACE_REGEX)[0])
            }
        }
        if (featuresById.isEmpty()) {
            throw GradleException("id.def has no POS features")
        }

        val segmenterRules = ArrayList<SegmenterRule>()
        segmenterDef.get().asFile.forEachLine(StandardCharsets.UTF_8) { line ->
            if (!isDataLine(line)) return@forEachLine
            val fields = line.trim().split(WHITESPACE_REGEX)
            if (fields.size < 3) {
                throw GradleException("Invalid segmenter rule: $line")
            }
            segmenterRules.add(
                SegmenterRule(
                    left = Pattern.compile(patternToSegmenterRegexp(fields[0])),
                    right = Pattern.compile(patternToSegmenterRegexp(fields[1])),
                    result = fields[2].equals("true", ignoreCase = true),
                )
            )
        }

        // Precompute rule match bitsets per feature to turn O(L * R * rules) regex matching into O((L + R) * rules + L * R).
        val ruleCount = segmenterRules.size
        val featureCount = featuresById.size
        val leftMatches = Array(featureCount) { BooleanArray(ruleCount) }
        val rightMatches = Array(featureCount) { BooleanArray(ruleCount) }
        for (id in 1 until featureCount) {
            val feature = featuresById[id]
            val lm = leftMatches[id]
            val rm = rightMatches[id]
            for (r in 0 until ruleCount) {
                val rule = segmenterRules[r]
                lm[r] = rule.left.matcher(feature).lookingAt()
                rm[r] = rule.right.matcher(feature).lookingAt()
            }
        }
        val ruleResults = BooleanArray(ruleCount) { segmenterRules[it].result }

        val lSize = featureCount
        val rSize = featureCount
        val originalMatrix = ByteArray((lSize + 1) * (rSize + 1))
        for (rid in 0..lSize) {
            val ridValid = rid in 1 until featureCount
            val lm = if (ridValid) leftMatches[rid] else null
            for (lid in 0..rSize) {
                val boundary = if (!ridValid || lid !in 1 until featureCount) {
                    true
                } else {
                    val rm = rightMatches[lid]
                    var matched = true
                    for (r in 0 until ruleCount) {
                        if (lm!![r] && rm[r]) {
                            matched = ruleResults[r]
                            break
                        }
                    }
                    matched
                }
                originalMatrix[rid + lSize * lid] = if (boundary) 1 else 0
            }
        }

        val lState = buildStateTable(lSize + 1) { rid ->
            val bytes = ByteArray(rSize + 1)
            for (lid in 0..rSize) {
                bytes[lid] = originalMatrix[rid + lSize * lid]
            }
            String(bytes, StandardCharsets.ISO_8859_1)
        }
        val rState = buildStateTable(rSize + 1) { lid ->
            val bytes = ByteArray(lSize + 1)
            for (rid in 0..lSize) {
                bytes[rid] = originalMatrix[rid + lSize * lid]
            }
            String(bytes, StandardCharsets.ISO_8859_1)
        }

        val bitCount = lState.size * rState.size
        val bitArrayData = ByteArray(4 * (1 + (bitCount shr 5)))
        for (rid in 0..lSize) {
            val lCompressed = lState.table[rid]
            for (lid in 0..rSize) {
                val originalIndex = rid + lSize * lid
                if (originalMatrix[originalIndex].toInt() != 0) {
                    val compressedIndex = lCompressed + lState.size * rState.table[lid]
                    val byteIdx = compressedIndex ushr 3
                    bitArrayData[byteIdx] = (bitArrayData[byteIdx].toInt() or (1 shl (compressedIndex and 0x07))).toByte()
                }
            }
        }

        val prefixPatterns = ArrayList<BoundaryRule>()
        val suffixPatterns = ArrayList<BoundaryRule>()
        boundaryDef.get().asFile.forEachLine(StandardCharsets.UTF_8) { line ->
            if (!isDataLine(line)) return@forEachLine
            val fields = line.trim().split(WHITESPACE_REGEX)
            if (fields.size < 3) {
                throw GradleException("Invalid boundary rule: $line")
            }
            val target = fields[0]
            val pattern = Pattern.compile(patternToBoundaryRegexp(fields[1]))
            val cost = fields[2].toInt()
            if (cost < 0 || cost > 0xFFFF) {
                throw GradleException("Boundary cost out of range: $line")
            }
            when (target) {
                "PREFIX" -> prefixPatterns.add(BoundaryRule(pattern, cost))
                "SUFFIX" -> suffixPatterns.add(BoundaryRule(pattern, cost))
                else -> throw GradleException("Invalid boundary target: $line")
            }
        }

        val boundaryData = IntArray(featureCount * 2)
        for (id in 0 until idFeatureCount) {
            val feature = featuresById[id]
            boundaryData[id * 2] = costFor(prefixPatterns, feature)
            boundaryData[id * 2 + 1] = costFor(suffixPatterns, feature)
        }

        val segmenterOut = ByteArrayOutputStream()
        segmenterOut.write("MSGM".toByteArray(StandardCharsets.US_ASCII))
        writeUInt32(segmenterOut, 1L)
        writeUInt32(segmenterOut, lState.size.toLong())
        writeUInt32(segmenterOut, rState.size.toLong())
        writeUInt32(segmenterOut, lState.table.size.toLong())
        writeUInt32(segmenterOut, rState.table.size.toLong())
        writeUInt32(segmenterOut, bitArrayData.size.toLong())
        writeUInt32(segmenterOut, boundaryData.size.toLong())
        for (value in lState.table) writeUInt16(segmenterOut, value)
        for (value in rState.table) writeUInt16(segmenterOut, value)
        segmenterOut.write(bitArrayData)
        for (value in boundaryData) writeUInt16(segmenterOut, value)
        segmenterDatFile.writeBytes(segmenterOut.toByteArray())

        val particleNames = listOf("助詞", "係助詞", "格助詞", "副助詞", "接続助詞", "終助詞", "並立助詞")
        val attributes = IntArray(idFeatureCount)
        val startsWithParticleLids = ArrayList<Int>()
        for (id in 0 until idFeatureCount) {
            val feature = featuresById[id]
            if (particleNames.any { feature.contains(it) }) {
                attributes[id] = 1
                startsWithParticleLids.add(id)
            }
        }
        if (startsWithParticleLids.isEmpty()) {
            throw GradleException("node_attribute_by_lid has no STARTS_WITH_PARTICLE IDs")
        }
        val attributeOut = ByteArrayOutputStream()
        attributeOut.write("MNAT".toByteArray(StandardCharsets.US_ASCII))
        writeUInt32(attributeOut, 1L)
        writeUInt32(attributeOut, attributes.size.toLong())
        for (value in attributes) writeUInt32(attributeOut, value.toLong())
        nodeAttributeDat.get().asFile.apply {
            parentFile.mkdirs()
            writeBytes(attributeOut.toByteArray())
        }

        val segmenterManifestMap = linkedMapOf<String, Any>(
            "format" to "mozc_segmenter",
            "version" to 1,
            "source" to linkedMapOf(
                "boundary_def" to "src/data/rules/boundary.def",
                "segmenter_def" to "src/data/rules/segmenter.def",
            ),
            "matrix" to linkedMapOf(
                "l_num_elements" to lState.size,
                "r_num_elements" to rState.size,
                "l_table_size" to lState.table.size,
                "r_table_size" to rState.table.size,
                "bitarray_size" to bitArrayData.size,
                "boundary_data_size" to boundaryData.size,
            ),
        )
        segmenterManifest.get().asFile.writeText(
            JsonOutput.prettyPrint(JsonOutput.toJson(segmenterManifestMap)) + "\n",
            StandardCharsets.UTF_8,
        )

        val nodeAttributeManifestMap = linkedMapOf<String, Any>(
            "format" to "mozc_node_attribute_by_lid",
            "version" to 1,
            "source" to "id.def",
            "starts_with_particle_count" to startsWithParticleLids.size,
            "starts_with_particle_lids" to startsWithParticleLids,
        )
        nodeAttributeManifest.get().asFile.writeText(
            JsonOutput.prettyPrint(JsonOutput.toJson(nodeAttributeManifestMap)) + "\n",
            StandardCharsets.UTF_8,
        )
    }

    private fun buildStateTable(tableSize: Int, rowBuilder: (Int) -> String): StateTable {
        val compressedByRow = LinkedHashMap<String, Int>()
        val table = IntArray(tableSize)
        for (id in 0 until tableSize) {
            val row = rowBuilder(id)
            val compressedId = compressedByRow.getOrPut(row) { compressedByRow.size }
            table[id] = compressedId
        }
        return StateTable(table, compressedByRow.size)
    }

    private fun costFor(patterns: List<BoundaryRule>, feature: String): Int {
        for (entry in patterns) {
            if (entry.pattern.matcher(feature).find()) {
                return entry.cost
            }
        }
        return 0
    }

    private fun isDataLine(line: String): Boolean {
        val trimmed = line.trim()
        return trimmed.isNotEmpty() && !trimmed.startsWith("#")
    }

    private fun patternToSegmenterRegexp(pattern: String): String =
        pattern.replace("*", "[^,]+")

    private fun patternToBoundaryRegexp(pattern: String): String {
        var regexp = "^" + pattern.replace("*", "[^,]+")
        if (!regexp.endsWith(",")) {
            regexp += "(?:,|$)"
        }
        return regexp
    }

    private fun writeUInt16(out: ByteArrayOutputStream, value: Int) {
        if (value < 0 || value > 0xFFFF) {
            throw GradleException("UInt16 out of range: $value")
        }
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
    }

    private fun writeUInt32(out: ByteArrayOutputStream, value: Long) {
        if (value < 0 || value > 0xFFFFFFFFL) {
            throw GradleException("UInt32 out of range: $value")
        }
        out.write((value and 0xFFL).toInt())
        out.write(((value ushr 8) and 0xFFL).toInt())
        out.write(((value ushr 16) and 0xFFL).toInt())
        out.write(((value ushr 24) and 0xFFL).toInt())
    }

    companion object {
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}
