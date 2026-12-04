package net.pakutoma.jasmine.build

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlin.math.min
import kotlin.math.sqrt

@CacheableTask
abstract class GenerateCompactConnectionMatrixTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val connectionMatrixZip: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val zipFile = connectionMatrixZip.get().asFile
        val denseBytes: ByteArray = ZipInputStream(FileInputStream(zipFile)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null && entry.isDirectory) {
                entry = zip.nextEntry
            }
            if (entry == null) {
                throw GradleException("connectionId.dat.zip has no readable entry")
            }
            zip.readBytes()
        }

        if ((denseBytes.size and 1) != 0) {
            throw GradleException("connection matrix byte size must be even: ${denseBytes.size}")
        }
        val entryCount = denseBytes.size / 2
        val matrixSize = sqrt(entryCount.toDouble()).toInt()
        if (matrixSize * matrixSize != entryCount || matrixSize > 0xFFFF) {
            throw GradleException("connection matrix is not a UInt16-sized square: $entryCount")
        }

        fun valueAt(rid: Int, lid: Int): Int {
            val offset = 2 * (rid * matrixSize + lid)
            return ((denseBytes[offset].toInt() and 0xFF) shl 8) or (denseBytes[offset + 1].toInt() and 0xFF)
        }

        val modeValues = IntArray(matrixSize)
        val counts = IntArray(0x10000)
        val touchedValues = IntArray(matrixSize)
        for (rid in 0 until matrixSize) {
            var touchedCount = 0
            var mode = 0
            var modeCount = -1
            for (lid in 0 until matrixSize) {
                val value = valueAt(rid, lid)
                if (value == 30000) continue
                if (counts[value] == 0) {
                    touchedValues[touchedCount++] = value
                }
                val count = ++counts[value]
                if (count > modeCount) {
                    mode = value
                    modeCount = count
                }
            }
            if (modeCount < 0) {
                throw GradleException("connection matrix row $rid contains only invalid costs")
            }
            modeValues[rid] = mode
            for (i in 0 until touchedCount) {
                counts[touchedValues[i]] = 0
            }
        }

        val chunkBitCount = (matrixSize + 7) / 8
        val chunkBytes = ((chunkBitCount + 31) / 32) * 4
        val output = ByteArrayOutputStream(denseBytes.size / 2)
        output.write(0xAB)
        output.write(0xCD)
        writeUInt16Le(output, 1) // Exact costs: no quantization.
        writeUInt16Le(output, matrixSize)
        writeUInt16Le(output, matrixSize)
        for (mode in modeValues) {
            writeUInt16Le(output, mode)
        }
        if ((matrixSize and 1) != 0) {
            writeUInt16Le(output, 0)
        }

        val chunkBitsOffsets = IntArray(matrixSize)
        val compactBitsOffsets = IntArray(matrixSize)
        val valuesOffsets = IntArray(matrixSize)
        val chunkRankStarts = IntArray(matrixSize)
        val compactRankStarts = IntArray(matrixSize)
        val rankPrefixes = IntList(matrixSize * 16)

        fun appendRankPrefixes(bits: ByteArray, length: Int) {
            var cumulative = 0
            var blockOffset = 0
            while (blockOffset < length) {
                rankPrefixes.add(cumulative)
                val blockEnd = min(blockOffset + 32, length)
                var wordOffset = blockOffset
                while (wordOffset < blockEnd) {
                    val word = (bits[wordOffset].toInt() and 0xFF) or
                        ((bits[wordOffset + 1].toInt() and 0xFF) shl 8) or
                        ((bits[wordOffset + 2].toInt() and 0xFF) shl 16) or
                        ((bits[wordOffset + 3].toInt() and 0xFF) shl 24)
                    cumulative += Integer.bitCount(word)
                    wordOffset += 4
                }
                blockOffset += 32
            }
        }

        val chunkBits = ByteArray(chunkBytes)
        val compactBits = ByteArrayOutputStream(chunkBitCount + 4)
        val values = ByteArrayOutputStream(matrixSize * 2)
        for (rid in 0 until matrixSize) {
            chunkBits.fill(0)
            compactBits.reset()
            values.reset()
            var valueCount = 0
            val modeValue = modeValues[rid]
            for (chunk in 0 until chunkBitCount) {
                var compactByte = 0
                val chunkStart = chunk * 8
                val bitLimit = min(8, matrixSize - chunkStart)
                for (bit in 0 until bitLimit) {
                    val value = valueAt(rid, chunkStart + bit)
                    if (value != modeValue) {
                        compactByte = compactByte or (1 shl bit)
                    }
                }
                if (compactByte == 0) continue
                chunkBits[chunk ushr 3] = (chunkBits[chunk ushr 3].toInt() or (1 shl (chunk and 7))).toByte()
                compactBits.write(compactByte)
                for (bit in 0 until bitLimit) {
                    if ((compactByte and (1 shl bit)) == 0) continue
                    writeUInt16Le(values, valueAt(rid, chunkStart + bit))
                    valueCount++
                }
            }
            while ((compactBits.size() and 3) != 0) compactBits.write(0)
            if ((valueCount and 1) != 0) writeUInt16Le(values, 0)
            writeUInt16Le(output, compactBits.size())
            writeUInt16Le(output, values.size())
            chunkBitsOffsets[rid] = output.size()
            output.write(chunkBits)
            compactBitsOffsets[rid] = output.size()
            val compactBitsBytes = compactBits.toByteArray()
            output.write(compactBitsBytes)
            valuesOffsets[rid] = output.size()
            values.writeTo(output)
            chunkRankStarts[rid] = rankPrefixes.size
            appendRankPrefixes(chunkBits, chunkBits.size)
            compactRankStarts[rid] = rankPrefixes.size
            appendRankPrefixes(compactBitsBytes, compactBitsBytes.size)
        }

        val rootOutDir = outputDir.get().asFile
        val destination = rootOutDir.resolve("connection/connection.compact")
        destination.parentFile.mkdirs()
        val outputBytes = output.toByteArray()
        destination.writeBytes(outputBytes)
        if (destination.length() >= denseBytes.size.toLong()) {
            throw GradleException(
                "compact connection matrix did not shrink: ${destination.length()} >= ${denseBytes.size}"
            )
        }

        val indexDestination = rootOutDir.resolve("connection/connection.compact.index")
        indexDestination.parentFile.mkdirs()
        DataOutputStream(BufferedOutputStream(FileOutputStream(indexDestination))).use { index ->
            index.writeInt(0x4B434931) // KCI1
            index.writeInt(1)
            index.writeInt(matrixSize)
            index.writeInt(entryCount)
            index.writeInt(chunkBytes)
            writeShortArray(index, modeValues)
            writeIntArray(index, chunkBitsOffsets)
            writeIntArray(index, compactBitsOffsets)
            writeIntArray(index, valuesOffsets)
            writeIntArray(index, chunkRankStarts)
            writeIntArray(index, compactRankStarts)
            index.writeInt(rankPrefixes.size)
            for (i in 0 until rankPrefixes.size) {
                index.writeInt(rankPrefixes[i])
            }
        }
    }

    private fun writeUInt16Le(output: ByteArrayOutputStream, value: Int) {
        if (value < 0 || value > 0xFFFF) {
            throw GradleException("UInt16 out of range: $value")
        }
        output.write(value and 0xFF)
        output.write((value ushr 8) and 0xFF)
    }

    private fun writeShortArray(output: DataOutputStream, values: IntArray) {
        output.writeInt(values.size)
        for (value in values) output.writeShort(value)
    }

    private fun writeIntArray(output: DataOutputStream, values: IntArray) {
        output.writeInt(values.size)
        for (value in values) output.writeInt(value)
    }

    private class IntList(initialCapacity: Int) {
        private var data = IntArray(initialCapacity.coerceAtLeast(16))
        var size: Int = 0
            private set

        fun add(value: Int) {
            if (size == data.size) {
                data = data.copyOf(data.size * 2)
            }
            data[size++] = value
        }

        operator fun get(index: Int): Int = data[index]
    }
}
