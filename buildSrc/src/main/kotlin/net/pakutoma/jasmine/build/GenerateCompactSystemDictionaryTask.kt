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
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.ObjectInputStream
import java.util.BitSet
import java.util.zip.ZipInputStream

@CacheableTask
abstract class GenerateCompactSystemDictionaryTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val posTableFile: RegularFileProperty

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val systemTangoFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val systemYomiFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val systemTokenFile: RegularFileProperty

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val singleKanjiTangoFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val singleKanjiYomiFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val singleKanjiTokenFile: RegularFileProperty

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val emojiTangoFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val emojiYomiFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val emojiTokenFile: RegularFileProperty

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val emoticonTangoFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val emoticonYomiFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val emoticonTokenFile: RegularFileProperty

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val symbolTangoFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val symbolYomiFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val symbolTokenFile: RegularFileProperty

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val readingCorrectionTangoFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val readingCorrectionYomiFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val readingCorrectionTokenFile: RegularFileProperty

    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val englishReadingFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val englishWordFile: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val englishTokenFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    private data class DictionaryTripleSource(
        val id: Int,
        val zipped: Boolean,
        val tango: File,
        val yomi: File,
        val token: File,
    )

    private class PackedInt(
        val size: Int,
        val minimum: Int,
        val bitWidth: Int,
        val words: LongArray,
    )

    private class PackedChar(
        val alphabet: CharArray,
        val indices: PackedInt,
    )

    private class SuccinctIndex(
        val totalOnes: Int,
        val bigBlockRanks: IntArray,
        val smallBlockRanks: ByteArray,
    )

    private class CompiledDictionary(
        val id: Int,
        val tango: List<Any>,
        val yomi: List<Any>,
        val token: List<Any>,
        val tangoLabels: PackedChar,
        val yomiLabels: PackedChar,
        val termIds: PackedInt,
        val nodeIds: PackedInt,
    )

    @TaskAction
    fun generate() {
        val triples = listOf(
            DictionaryTripleSource(0, true, systemTangoFile.get().asFile, systemYomiFile.get().asFile, systemTokenFile.get().asFile),
            DictionaryTripleSource(1, false, singleKanjiTangoFile.get().asFile, singleKanjiYomiFile.get().asFile, singleKanjiTokenFile.get().asFile),
            DictionaryTripleSource(2, false, emojiTangoFile.get().asFile, emojiYomiFile.get().asFile, emojiTokenFile.get().asFile),
            DictionaryTripleSource(3, false, emoticonTangoFile.get().asFile, emoticonYomiFile.get().asFile, emoticonTokenFile.get().asFile),
            DictionaryTripleSource(4, false, symbolTangoFile.get().asFile, symbolYomiFile.get().asFile, symbolTokenFile.get().asFile),
            DictionaryTripleSource(5, false, readingCorrectionTangoFile.get().asFile, readingCorrectionYomiFile.get().asFile, readingCorrectionTokenFile.get().asFile),
        )

        val posTable = readObjects(posTableFile.get().asFile, zipped = false, objectCount = 2)
        val posLeftIds = posTable[0] as ShortArray
        val posRightIds = posTable[1] as ShortArray

        val dictionaries = triples.map { source ->
            val tango = readObjects(source.tango, source.zipped, 3)
            val yomi = readObjects(source.yomi, source.zipped, 4)
            val token = readObjects(source.token, source.zipped, 4)
            CompiledDictionary(
                id = source.id,
                tango = tango,
                yomi = yomi,
                token = token,
                tangoLabels = packChars(tango[2] as CharArray),
                yomiLabels = packChars(yomi[2] as CharArray),
                termIds = packInts(yomi[3] as IntArray),
                nodeIds = packInts(token[2] as IntArray),
            )
        }

        val rootOutDir = outputDir.get().asFile
        val destination = rootOutDir.resolve("system/system.compact.kdict")
        destination.parentFile.mkdirs()
        DataOutputStream(BufferedOutputStream(FileOutputStream(destination))).use { output ->
            output.writeInt(0x4B445331) // KDS1
            output.writeInt(3)
            output.writeInt(dictionaries.size)
            for (dictionary in dictionaries) {
                val tango = dictionary.tango
                val yomi = dictionary.yomi
                val token = dictionary.token
                output.writeInt(dictionary.id)
                writeBitSet(output, tango[0] as BitSet)
                writeBitSet(output, tango[1] as BitSet)
                writePackedChar(output, dictionary.tangoLabels)
                writeBitSet(output, yomi[0] as BitSet)
                writeBitSet(output, yomi[1] as BitSet)
                writePackedChar(output, dictionary.yomiLabels)
                writePackedInt(output, dictionary.termIds)
                writeShortArray(output, token[0] as ShortArray)
                writeShortArray(output, token[1] as ShortArray)
                writePackedInt(output, dictionary.nodeIds)
                writeBitSet(output, token[3] as BitSet)
                writeShortArray(output, posLeftIds)
                writeShortArray(output, posRightIds)
                writeSuccinctIndex(output, yomi[0] as BitSet)
                writeSuccinctIndex(output, yomi[1] as BitSet)
                writeSuccinctIndex(output, token[3] as BitSet)
                writeSuccinctIndex(output, tango[0] as BitSet)
            }
        }
        if (destination.length() <= 0L) {
            throw GradleException("Compact system dictionary was not generated")
        }

        val englishReading = readObjects(englishReadingFile.get().asFile, zipped = true, objectCount = 4)
        val englishWord = readObjects(englishWordFile.get().asFile, zipped = false, objectCount = 3)
        val englishToken = readObjects(englishTokenFile.get().asFile, zipped = true, objectCount = 3)
        val englishDestination = rootOutDir.resolve("english/english.compact.kdict")
        englishDestination.parentFile.mkdirs()
        DataOutputStream(BufferedOutputStream(FileOutputStream(englishDestination))).use { output ->
            output.writeInt(0x4B444531) // KDE1
            output.writeInt(1)
            writeBitSet(output, englishReading[0] as BitSet)
            writeBitSet(output, englishReading[1] as BitSet)
            writeCharArray(output, englishReading[2] as CharArray)
            writeIntArray(output, englishReading[3] as IntArray)
            writeBitSet(output, englishWord[0] as BitSet)
            writeBitSet(output, englishWord[1] as BitSet)
            writeCharArray(output, englishWord[2] as CharArray)
            writeShortArray(output, englishToken[0] as ShortArray)
            writeIntArray(output, englishToken[1] as IntArray)
            writeBitSet(output, englishToken[2] as BitSet)
            writeSuccinctIndex(output, englishReading[0] as BitSet)
            writeSuccinctIndex(output, englishReading[1] as BitSet)
            writeSuccinctIndex(output, englishWord[0] as BitSet)
            writeSuccinctIndex(output, englishToken[2] as BitSet)
        }
        if (englishDestination.length() <= 0L) {
            throw GradleException("Compact English dictionary was not generated")
        }
    }

    private fun readObjects(source: File, zipped: Boolean, objectCount: Int): List<Any> {
        var input: InputStream = BufferedInputStream(FileInputStream(source))
        if (zipped) {
            val zip = ZipInputStream(input)
            var entry = zip.nextEntry
            while (entry != null && entry.isDirectory) {
                entry = zip.nextEntry
            }
            if (entry == null) {
                zip.close()
                throw GradleException("${source.name} has no readable ZIP entry")
            }
            input = zip
        }
        val result = ArrayList<Any>(objectCount)
        ObjectInputStream(input).use { objectInput ->
            for (index in 0 until objectCount) {
                result.add(objectInput.readObject())
            }
        }
        return result
    }

    private fun packInts(values: IntArray): PackedInt {
        var minimum = 0
        var maximum = 0
        if (values.isNotEmpty()) {
            minimum = values[0]
            maximum = values[0]
            for (index in 1 until values.size) {
                val value = values[index]
                if (value < minimum) minimum = value
                if (value > maximum) maximum = value
            }
        }
        val range = maximum.toLong() - minimum.toLong()
        val bitWidth = if (range == 0L) 0 else java.lang.Long.SIZE - java.lang.Long.numberOfLeadingZeros(range)
        val wordCount = if (bitWidth == 0 || values.isEmpty()) {
            0
        } else {
            ((values.size.toLong() * bitWidth + 63L) / 64L).toInt()
        }
        val words = LongArray(wordCount)
        if (bitWidth > 0) {
            for (index in values.indices) {
                val encoded = values[index].toLong() - minimum.toLong()
                val bitIndex = index.toLong() * bitWidth
                val wordIndex = (bitIndex ushr 6).toInt()
                val shift = (bitIndex and 63L).toInt()
                words[wordIndex] = words[wordIndex] or (encoded shl shift)
                if (shift + bitWidth > java.lang.Long.SIZE) {
                    words[wordIndex + 1] = words[wordIndex + 1] or (encoded ushr (java.lang.Long.SIZE - shift))
                }
            }
        }
        return PackedInt(values.size, minimum, bitWidth, words)
    }

    private fun packChars(values: CharArray): PackedChar {
        val present = BooleanArray(Char.MAX_VALUE.code + 1)
        for (value in values) {
            present[value.code] = true
        }
        var alphabetSize = 0
        for (p in present) {
            if (p) alphabetSize++
        }
        val alphabet = CharArray(alphabetSize)
        val indexByChar = IntArray(present.size)
        var alphabetIndex = 0
        for (charCode in present.indices) {
            if (!present[charCode]) continue
            alphabet[alphabetIndex] = charCode.toChar()
            indexByChar[charCode] = alphabetIndex++
        }
        val bitWidth = if (alphabetSize <= 1) {
            0
        } else {
            Integer.SIZE - Integer.numberOfLeadingZeros(alphabetSize - 1)
        }
        val wordCount = if (bitWidth == 0 || values.isEmpty()) {
            0
        } else {
            ((values.size.toLong() * bitWidth + 63L) / 64L).toInt()
        }
        val words = LongArray(wordCount)
        if (bitWidth > 0) {
            for (index in values.indices) {
                val encoded = indexByChar[values[index].code].toLong()
                val bitIndex = index.toLong() * bitWidth
                val wordIndex = (bitIndex ushr 6).toInt()
                val shift = (bitIndex and 63L).toInt()
                words[wordIndex] = words[wordIndex] or (encoded shl shift)
                if (shift + bitWidth > java.lang.Long.SIZE) {
                    words[wordIndex + 1] = words[wordIndex + 1] or (encoded ushr (java.lang.Long.SIZE - shift))
                }
            }
        }
        return PackedChar(
            alphabet = alphabet,
            indices = PackedInt(values.size, 0, bitWidth, words),
        )
    }

    private fun buildSuccinctIndex(bitSet: BitSet): SuccinctIndex {
        val bitWords = bitSet.toLongArray()
        // CompactSystemDictionaryReader reconstructs with BitSet.valueOf(words), whose
        // capacity is exactly the serialized word count on Android. Generate ranks for
        // that representation, not the desktop JVM BitSet's spare internal capacity.
        val bitSize = bitWords.size * java.lang.Long.SIZE
        val bigBlockCount = (bitSize + 255) / 256
        val smallBlockCount = (bitSize + 7) / 8
        val bigBlockRanks = IntArray(bigBlockCount)
        val smallBlockRanks = ByteArray(smallBlockCount)
        var rank = 0
        for (smallIndex in 0 until smallBlockCount) {
            val bigIndex = smallIndex / 32
            if ((smallIndex and 31) == 0) {
                bigBlockRanks[bigIndex] = rank
            }
            smallBlockRanks[smallIndex] = (rank - bigBlockRanks[bigIndex]).toByte()
            val wordIndex = smallIndex / 8
            val shift = (smallIndex and 7) * 8
            val byteBits = if (wordIndex < bitWords.size) {
                (bitWords[wordIndex] ushr shift) and 0xFFL
            } else {
                0L
            }
            rank += java.lang.Long.bitCount(byteBits)
        }
        return SuccinctIndex(rank, bigBlockRanks, smallBlockRanks)
    }

    private fun writeLongArray(output: DataOutputStream, values: LongArray) {
        output.writeInt(values.size)
        for (value in values) output.writeLong(value)
    }

    private fun writeShortArray(output: DataOutputStream, values: ShortArray) {
        output.writeInt(values.size)
        for (value in values) output.writeShort(value.toInt())
    }

    private fun writeIntArray(output: DataOutputStream, values: IntArray) {
        output.writeInt(values.size)
        for (value in values) output.writeInt(value)
    }

    private fun writeCharArray(output: DataOutputStream, values: CharArray) {
        output.writeInt(values.size)
        for (value in values) output.writeChar(value.code)
    }

    private fun writeByteArray(output: DataOutputStream, values: ByteArray) {
        output.writeInt(values.size)
        output.write(values)
    }

    private fun writeBitSet(output: DataOutputStream, value: BitSet) {
        writeLongArray(output, value.toLongArray())
    }

    private fun writePackedInt(output: DataOutputStream, packed: PackedInt) {
        output.writeInt(packed.size)
        output.writeInt(packed.minimum)
        output.writeInt(packed.bitWidth)
        writeLongArray(output, packed.words)
    }

    private fun writePackedChar(output: DataOutputStream, packed: PackedChar) {
        output.writeInt(packed.alphabet.size)
        for (value in packed.alphabet) output.writeChar(value.code)
        writePackedInt(output, packed.indices)
    }

    private fun writeSuccinctIndex(output: DataOutputStream, bitSet: BitSet) {
        val index = buildSuccinctIndex(bitSet)
        output.writeInt(index.totalOnes)
        writeIntArray(output, index.bigBlockRanks)
        writeByteArray(output, index.smallBlockRanks)
    }
}
