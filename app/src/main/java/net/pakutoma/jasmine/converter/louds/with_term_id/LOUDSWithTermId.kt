package net.pakutoma.jasmine.Louds.with_term_id

import net.pakutoma.jasmine.bitset.rank0
import net.pakutoma.jasmine.bitset.rank1
import net.pakutoma.jasmine.bitset.rank1Common
import net.pakutoma.jasmine.bitset.rank1CommonShort
import net.pakutoma.jasmine.bitset.select0Common
import net.pakutoma.jasmine.bitset.select0CommonShort
import net.pakutoma.jasmine.bitset.select1
import net.pakutoma.jasmine.connection_id.deflate
import net.pakutoma.jasmine.connection_id.inflate
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import net.pakutoma.jasmine.converter.compact.PackedCharArray
import net.pakutoma.jasmine.converter.compact.PackedIntArray
import net.pakutoma.jasmine.converter.graph.FlickDir
import net.pakutoma.jasmine.converter.graph.KanaFlickLayout
import net.pakutoma.jasmine.converter.graph.TypoCandidate
import net.pakutoma.jasmine.converter.graph.TypoCategory
import net.pakutoma.jasmine.converter.graph.TypoCorrectionResult
import net.pakutoma.jasmine.toBitSet
import net.pakutoma.jasmine.toByteArray
import net.pakutoma.jasmine.toByteArrayFromListChar
import net.pakutoma.jasmine.toListChar
import net.pakutoma.jasmine.toListInt
import java.io.IOException
import java.io.ObjectInput
import java.io.ObjectOutput
import java.util.BitSet
import java.util.concurrent.ConcurrentHashMap


class LOUDSWithTermId {

    data class CommonPrefixSearchResult(
        val yomi: String,
        val nodeIndex: Int,
    )

    data class CommonPrefixSearchProgress(
        val results: List<CommonPrefixSearchResult>,
        val nodeIndex: Int,
    )

    data class TypoSearchState(
        val nodeIndex: Int,
        val penaltyUsed: Int,
        val depth: Int,
        val yomi: String = "",
    )

    data class TypoSearchProgress(
        val results: List<TypoCorrectionResult>,
        val terminalStates: List<TypoSearchState>,
        val acceptedPenalties: Map<String, Int>,
    )

    val LBSTemp: MutableList<Boolean> = arrayListOf()
    var LBS: BitSet = BitSet()
    var labels: CharArray = charArrayOf()
    private var packedLabels: PackedCharArray? = null
    val labelsTemp: MutableList<Char> = arrayListOf()
    var termIds: MutableList<Int> = arrayListOf()
    var termIdsSaved: IntArray = intArrayOf()
    private var packedTermIds: PackedIntArray? = null
    var isLeaf: BitSet = BitSet()
    val isLeafTemp: MutableList<Boolean> = arrayListOf()
    private val typoCandidateCache = ConcurrentHashMap<Char, List<TypoCandidate>>(64)

    init {
        LBSTemp.apply {
            add(true)
            add(false)
        }
        labelsTemp.apply {
            add(0, ' ')
            add(1, ' ')
        }
        isLeafTemp.apply {
            add(0, false)
            add(1, false)
        }
    }

    constructor()

    constructor(
        LBS: BitSet,
        labels: CharArray,
        isLeaf: BitSet,
        termIdsList: IntArray,
    ) {
        this.LBS = LBS
        installLabels(labels)
        this.isLeaf = isLeaf
        installTermIds(termIdsList)
    }

    private val labelCount: Int
        get() = packedLabels?.size ?: labels.size

    private fun labelAt(index: Int): Char = packedLabels?.get(index) ?: labels[index]

    private fun allLabels(): CharArray = packedLabels?.toCharArray() ?: labels

    private fun installLabels(values: CharArray) {
        if (values.size >= PACKED_ARRAY_THRESHOLD) {
            packedLabels = PackedCharArray.from(values)
            labels = charArrayOf()
        } else {
            packedLabels = null
            labels = values
        }
    }

    private fun termIdAt(index: Int): Int = packedTermIds?.get(index) ?: termIdsSaved[index]

    private fun allTermIds(): IntArray = packedTermIds?.toIntArray() ?: termIdsSaved

    fun getAllLabels(): CharArray = allLabels()

    fun getAllTermIds(): IntArray = allTermIds()

    private fun installTermIds(values: IntArray) {
        if (values.size >= PACKED_ARRAY_THRESHOLD) {
            packedTermIds = PackedIntArray.from(values)
            termIdsSaved = intArrayOf()
        } else {
            packedTermIds = null
            termIdsSaved = values
        }
    }

    fun convertListToBitSet() {
        LBS = LBSTemp.toBitSet()
        LBSTemp.clear()
        isLeaf = isLeafTemp.toBitSet()
        isLeafTemp.clear()
        labels = labelsTemp.toCharArray()
        labelsTemp.clear()
    }

    fun getLetter(nodeIndex: Int): String {
        val list = mutableListOf<Char>()
        val firstNodeId = LBS.rank1(nodeIndex)
        val firstChar = labelAt(firstNodeId)
        list.add(firstChar)
        var parentNodeIndex = LBS.select1(LBS.rank0(nodeIndex))
        while (parentNodeIndex != 0) {
            val parentNodeId = LBS.rank1(parentNodeIndex)
            val pair = labelAt(parentNodeId)
            list.add(pair)
            parentNodeIndex = LBS.select1(LBS.rank0(parentNodeIndex))
            if (parentNodeId == 0) return ""
        }
        return list.toList().asReversed().joinToString("")
    }

    fun getLetterByNodeId(nodeId: Int): String {
        val list = mutableListOf<Char>()
        var parentNodeIndex = LBS.select1(nodeId)
        while (parentNodeIndex != 0) {
            val parentNodeId = LBS.rank1(parentNodeIndex)
            val pair = labelAt(parentNodeId)
            list.add(pair)
            parentNodeIndex = LBS.select1(LBS.rank0(parentNodeIndex))
        }
        return list.toList().asReversed().joinToString("")
    }

    fun contains(
        str: String, rank1Array: IntArray, rank0Array: IntArray
    ): Boolean {
        var currentNodeIndex = 0

        for (char in str) {
            currentNodeIndex = traverse(
                currentNodeIndex, char, rank0Array = rank0Array, rank1Array = rank1Array
            )
            if (currentNodeIndex == -1) return false
        }
        return isLeaf[currentNodeIndex]
    }


    fun getNodeIndex(
        s: String, rank1Array: IntArray, LBSInBoolArrayPreprocess: IntArray
    ): Int {
        return search(2, s.toCharArray(), 0, rank1Array, LBSInBoolArrayPreprocess)
    }

    fun getNodeIndex(
        s: String,
        succinctBitVector: SuccinctBitVector,
    ): Int {
        return search(
            2,
            s.toCharArray(),
            0,
            succinctBitVector,
        )
    }

    fun getNodeIndex(
        s: String, rank1Array: ShortArray, LBSInBoolArrayPreprocess: IntArray
    ): Int {
        return searchShortArray(
            2, s.toCharArray(), 0, rank1Array, LBSInBoolArrayPreprocess
        )
    }

    fun getTermId(
        nodeIndex: Int, rank1Array: IntArray
    ): Int {
        val firstNodeId: Int = isLeaf.rank1Common(nodeIndex, rank1Array) - 1
        if (firstNodeId < 0) return -1
        return termIdAt(firstNodeId)
    }

    fun getTermId(
        nodeIndex: Int, succinctBitVector: SuccinctBitVector
    ): Int {
        val firstNodeId: Int = succinctBitVector.rank1(nodeIndex) - 1
        if (firstNodeId < 0) return -1
        return termIdAt(firstNodeId)
    }

    fun getTermIdShortArray(
        nodeIndex: Int, rank1Array: ShortArray
    ): Short {
        val firstNodeId: Int = isLeaf.rank1CommonShort(nodeIndex, rank1Array) - 1
        if (firstNodeId < 0) return -1
        val firstTermId: Int = termIdAt(firstNodeId)
        return firstTermId.toShort()
    }

    fun getTermIdShortArray(
        nodeIndex: Int, succinctBitVector: SuccinctBitVector
    ): Short {
        val firstNodeId: Int = succinctBitVector.rank1(nodeIndex) - 1
        if (firstNodeId < 0) return -1
        val firstTermId: Int = termIdAt(firstNodeId)
        return firstTermId.toShort()
    }


    private fun firstChildShortArray(
        pos: Int, rank0Array: ShortArray, rank1Array: ShortArray
    ): Int {
        val rank1Value = LBS.rank1CommonShort(pos, rank1Array)
        val select0 = LBS.select0CommonShort(rank1Value, rank0Array)
        val y = select0 + 1
        return if (!LBS[y]) -1 else y
    }

    private fun traverseShortArray(
        pos: Int, c: Char, rank0Array: ShortArray, rank1Array: ShortArray
    ): Int {
        var childPos = firstChildShortArray(pos, rank0Array, rank1Array)
        if (childPos < 0) return -1
        while (LBS[childPos]) {
            val labelIndex = LBS.rank1CommonShort(childPos, rank1Array).toInt()
            if (labelIndex !in 0 until labelCount) return -1
            if (c == labelAt(labelIndex)) {
                return childPos
            }
            childPos += 1
        }
        return -1
    }

    private fun firstChild(pos: Int, rank0Array: IntArray, rank1Array: IntArray): Int {
        val y = LBS.select0Common(LBS.rank1Common(pos, rank1Array), rank0Array) + 1
        return if (y < 0 || !LBS[y]) -1 else y
    }

    private fun firstChild(pos: Int, succinctBitVector: SuccinctBitVector): Int {
        val rank1 = succinctBitVector.rank1(pos)
        val select0 = succinctBitVector.select0(rank1) + 1
        return if (select0 < 0 || !LBS[select0]) -1 else select0
    }

    private fun traverse(pos: Int, c: Char, rank0Array: IntArray, rank1Array: IntArray): Int {
        var childPos = firstChild(pos, rank0Array, rank1Array)
        while (childPos >= 0 && LBS[childPos]) {
            val labelIndex = LBS.rank1Common(childPos, rank1Array)
            if (labelIndex !in 0 until labelCount) return -1
            if (c == labelAt(labelIndex)) {
                return childPos
            }
            childPos++
        }
        return -1
    }

    private fun traverse(pos: Int, c: Char, succinctBitVector: SuccinctBitVector): Int {
        var childPos = firstChild(pos, succinctBitVector)
        while (childPos >= 0 && LBS[childPos]) {
            val labelIndex = succinctBitVector.rank1(childPos)
            if (labelIndex !in 0 until labelCount) return -1
            if (c == labelAt(labelIndex)) {
                return childPos
            }
            childPos++
        }
        return -1
    }

    fun commonPrefixSearch(str: String, rank0Array: IntArray, rank1Array: IntArray): List<String> {
        val result = mutableListOf<String>()
        val resultTemp = StringBuilder()
        var n = 0
        for (c in str) {
            n = traverse(n, c, rank0Array, rank1Array)
            if (n < 0) break
            val index = LBS.rank1Common(n, rank1Array)
            if (index >= labelCount) break
            resultTemp.append(labelAt(index))
            if (isLeaf[n]) {
                result.add(resultTemp.toString())
            }
        }
        return result
    }

    fun commonPrefixSearch(str: String, succinctBitVector: SuccinctBitVector): List<String> {
        return commonPrefixSearchWithNodeIndex(str, 0, succinctBitVector).map { it.yomi }
    }

    fun commonPrefixSearchWithNodeIndex(
        str: CharSequence,
        start: Int,
        succinctBitVector: SuccinctBitVector,
    ): List<CommonPrefixSearchResult> = commonPrefixSearchWithProgress(
        str = str,
        start = start,
        succinctBitVector = succinctBitVector,
    ).results

    fun commonPrefixSearchWithProgress(
        str: CharSequence,
        start: Int,
        succinctBitVector: SuccinctBitVector,
    ): CommonPrefixSearchProgress {
        val resultWithNodeIndex = mutableListOf<CommonPrefixSearchResult>()
        val resultTemp = StringBuilder()
        var n = 0
        for (indexInString in start until str.length) {
            val c = str[indexInString]
            n = traverse(n, c, succinctBitVector)
            if (n < 0) break
            val index = succinctBitVector.rank1(n)
            if (index >= labelCount) break
            resultTemp.append(labelAt(index))
            if (isLeaf[n]) {
                val yomi = resultTemp.toString()
                resultWithNodeIndex.add(CommonPrefixSearchResult(yomi, n))
            }
        }
        return CommonPrefixSearchProgress(resultWithNodeIndex, n)
    }

    fun advanceCommonPrefixSearch(
        previousNodeIndex: Int,
        char: Char,
        input: CharSequence,
        start: Int,
        succinctBitVector: SuccinctBitVector,
    ): CommonPrefixSearchProgress {
        if (previousNodeIndex < 0) {
            return CommonPrefixSearchProgress(emptyList(), -1)
        }
        val nextNodeIndex = traverse(previousNodeIndex, char, succinctBitVector)
        if (nextNodeIndex < 0) {
            return CommonPrefixSearchProgress(emptyList(), -1)
        }
        val result = if (isLeaf[nextNodeIndex]) {
            listOf(
                CommonPrefixSearchResult(
                    yomi = input.subSequence(start, input.length).toString(),
                    nodeIndex = nextNodeIndex,
                )
            )
        } else {
            emptyList()
        }
        return CommonPrefixSearchProgress(result, nextNodeIndex)
    }

    private fun collectWords(
        pos: Int,
        prefix: StringBuilder,
        rank0Array: IntArray,
        rank1Array: IntArray,
        result: MutableList<String>
    ) {
        if (isLeaf[pos]) {
            result.add(prefix.toString())
        }
        var childPos = firstChild(pos, rank0Array, rank1Array)
        while (childPos >= 0 && LBS[childPos]) {
            val index = LBS.rank1Common(childPos, rank1Array)
            if (index >= labelCount) break
            prefix.append(labelAt(index))
            collectWords(childPos, prefix, rank0Array, rank1Array, result)
            prefix.deleteCharAt(prefix.length - 1)
            childPos++
        }
    }

    private fun collectWords(
        pos: Int,
        prefix: StringBuilder,
        rank0Array: ShortArray,
        rank1Array: ShortArray,
        result: MutableList<String>
    ) {
        if (isLeaf[pos]) {
            result.add(prefix.toString())
        }
        var childPos = firstChildShortArray(pos, rank0Array, rank1Array)
        while (childPos >= 0 && LBS[childPos]) {
            val index = LBS.rank1CommonShort(childPos, rank1Array)
            if (index >= labelCount) break
            prefix.append(labelAt(index.toInt()))
            collectWords(childPos, prefix, rank0Array, rank1Array, result)
            prefix.deleteCharAt(prefix.length - 1)
            childPos++
        }
    }

    private fun collectWords(
        pos: Int,
        prefix: StringBuilder,
        succinctBitVector: SuccinctBitVector,
        result: MutableList<String>
    ) {
        if (isLeaf[pos]) {
            result.add(prefix.toString())
        }
        var childPos = firstChild(pos, succinctBitVector)
        while (childPos >= 0 && LBS[childPos]) {
            val index = succinctBitVector.rank1(childPos)
            if (index >= labelCount) break
            prefix.append(labelAt(index))
            collectWords(childPos, prefix, succinctBitVector, result)
            prefix.deleteCharAt(prefix.length - 1)
            childPos++
        }
    }

    fun predictiveSearch(prefix: String, rank0Array: IntArray, rank1Array: IntArray): List<String> {
        val result = mutableListOf<String>()
        val resultTemp = StringBuilder()
        var n = 0
        for (c in prefix) {
            n = traverse(n, c, rank0Array, rank1Array)
            if (n < 0) return result // No match found
            val index = LBS.rank1Common(n, rank1Array)
            if (index >= labelCount) return result
            resultTemp.append(labelAt(index))
        }
        // Collect all words starting from the last matched node
        collectWords(n, resultTemp, rank0Array, rank1Array, result)
        return result
    }

    private fun collectWordsWithNodeIndex(
        pos: Int,
        prefix: StringBuilder,
        extraDepth: Int,
        minExtraLength: Int,
        maxExtraLength: Int,
        succinctBitVector: SuccinctBitVector,
        result: MutableList<CommonPrefixSearchResult>,
    ) {
        if (extraDepth >= minExtraLength && isLeaf[pos]) {
            result.add(CommonPrefixSearchResult(prefix.toString(), pos))
        }
        if (extraDepth >= maxExtraLength) return
        var childPos = firstChild(pos, succinctBitVector)
        while (childPos >= 0 && LBS[childPos]) {
            val index = succinctBitVector.rank1(childPos)
            if (index >= labelCount) break
            prefix.append(labelAt(index))
            collectWordsWithNodeIndex(
                pos = childPos,
                prefix = prefix,
                extraDepth = extraDepth + 1,
                minExtraLength = minExtraLength,
                maxExtraLength = maxExtraLength,
                succinctBitVector = succinctBitVector,
                result = result,
            )
            prefix.deleteCharAt(prefix.length - 1)
            childPos++
        }
    }

    fun predictiveSearchWithNodeIndex(
        prefix: String,
        succinctBitVector: SuccinctBitVector,
        minExtraLength: Int = 1,
        maxExtraLength: Int = 3,
    ): List<CommonPrefixSearchResult> {
        if (maxExtraLength < minExtraLength || maxExtraLength < 0) return emptyList()
        val result = mutableListOf<CommonPrefixSearchResult>()
        val resultTemp = StringBuilder(prefix.length + maxExtraLength)
        var n = 0
        for (c in prefix) {
            n = traverse(n, c, succinctBitVector)
            if (n < 0) return result
            val index = succinctBitVector.rank1(n)
            if (index >= labelCount) return result
            resultTemp.append(labelAt(index))
        }
        collectWordsWithNodeIndex(
            pos = n,
            prefix = resultTemp,
            extraDepth = 0,
            minExtraLength = minExtraLength.coerceAtLeast(0),
            maxExtraLength = maxExtraLength,
            succinctBitVector = succinctBitVector,
            result = result,
        )
        return result
    }

    fun predictiveSearch(prefix: String, succinctBitVector: SuccinctBitVector): List<String> {
        val result = mutableListOf<String>()
        val resultTemp = StringBuilder()
        var n = 0
        for (c in prefix) {
            n = traverse(n, c, succinctBitVector)
            if (n < 0) return result // No match found
            val index = succinctBitVector.rank1(n)
            if (index >= labelCount) return result
            resultTemp.append(labelAt(index))
        }
        // Collect all words starting from the last matched node
        collectWords(n, resultTemp, succinctBitVector, result)
        return result
    }

    fun predictiveSearch(
        prefix: String, rank0Array: ShortArray, rank1Array: ShortArray
    ): List<String> {
        val result = mutableListOf<String>()
        val resultTemp = StringBuilder()
        var n = 0
        for (c in prefix) {
            n = traverseShortArray(n, c, rank0Array, rank1Array)
            if (n < 0) return result // No match found
            val index = LBS.rank1CommonShort(n, rank1Array)
            if (index >= labelCount) return result
            resultTemp.append(labelAt(index.toInt()))
        }
        // Collect all words starting from the last matched node
        collectWords(n, resultTemp, rank0Array, rank1Array, result)
        return result
    }

    fun commonPrefixSearchShortArray(
        str: String,
        rank0Array: ShortArray,
        rank1Array: ShortArray,
    ): List<String> {
        val resultTemp = StringBuilder()
        val result: MutableList<String> = mutableListOf()
        var n = 0
        for (c in str) {
            n = traverseShortArray(n, c, rank0Array, rank1Array)
            val index = LBS.rank1CommonShort(n, rank1Array)
            if (n < 0 || index >= labelCount) break

            resultTemp.append(labelAt(index.toInt()))
            if (isLeaf[n]) {
                result.add(resultTemp.toString())
            }
        }
        return result
    }

    private tailrec fun search(
        index: Int,
        chars: CharArray,
        wordOffset: Int,
        rank1Array: IntArray,
        LBSInBoolArrayPreprocess: IntArray
    ): Int {
        var currentIndex = index
        var charIndex = LBS.rank1Common(currentIndex, rank1Array)
        val charCount = chars.size

        while (currentIndex < LBS.size() && LBS[currentIndex]) {
            if (charIndex !in 0 until labelCount) return -1
            val currentChar = chars[wordOffset]
            val currentLabel = labelAt(charIndex)

            if (currentChar == currentLabel) {
                if (wordOffset + 1 == charCount) {
                    return if (isLeaf[currentIndex]) currentIndex else currentIndex
                }
                val nextIndex = indexOfLabel(charIndex, LBSInBoolArrayPreprocess)
                return search(
                    nextIndex, chars, wordOffset + 1, rank1Array, LBSInBoolArrayPreprocess
                )
            }
            currentIndex++
            charIndex++
        }
        return -1
    }

    private tailrec fun search(
        index: Int,
        chars: CharArray,
        wordOffset: Int,
        succinctBitVector: SuccinctBitVector,
    ): Int {
        var currentIndex = index
        var charIndex = succinctBitVector.rank1(currentIndex)
        val charCount = chars.size

        while (currentIndex < LBS.size() && LBS[currentIndex]) {
            if (charIndex !in 0 until labelCount) return -1
            val currentChar = chars[wordOffset]
            val currentLabel = labelAt(charIndex)

            if (currentChar == currentLabel) {
                if (wordOffset + 1 == charCount) {
                    return if (isLeaf[currentIndex]) currentIndex else currentIndex
                }
                val nextIndex = succinctBitVector.select0(charIndex) + 1
                return search(
                    nextIndex,
                    chars,
                    wordOffset + 1,
                    succinctBitVector,
                )
            }
            currentIndex++
            charIndex++
        }
        return -1
    }

    private fun indexOfLabel(label: Int, prefixSum: IntArray): Int {
        var low = 0
        var high = prefixSum.size - 1

        while (low < high) {
            val mid = (low + high) / 2
            if (prefixSum[mid] < label) {
                low = mid + 1
            } else {
                high = mid
            }
        }
        return low
    }

    private tailrec fun searchShortArray(
        index: Int,
        chars: CharArray,
        wordOffset: Int,
        rank1Array: ShortArray,
        LBSInBoolArrayPreprocess: IntArray
    ): Int {
        var currentIndex = index
        var charIndex = LBS.rank1CommonShort(currentIndex, rank1Array)
        val charCount = chars.size

        while (currentIndex < LBS.size() && LBS[currentIndex]) {
            if (charIndex.toInt() !in 0 until labelCount) return -1
            val currentChar = chars[wordOffset]
            val currentLabel = labelAt(charIndex.toInt())

            if (currentChar == currentLabel) {
                if (wordOffset + 1 == charCount) {
                    return if (isLeaf[currentIndex]) currentIndex else currentIndex
                }
                val nextIndex = indexOfLabel(charIndex.toInt(), LBSInBoolArrayPreprocess)
                return searchShortArray(
                    nextIndex, chars, wordOffset + 1, rank1Array, LBSInBoolArrayPreprocess
                )
            }
            currentIndex++
            charIndex++
        }
        return -1
    }

    fun writeExternal(out: ObjectOutput) {
        try {
            out.apply {
                writeInt(allLabels().toList().toByteArrayFromListChar().size)
                writeInt(termIds.toByteArray().size)

                writeObject(LBS)
                writeObject(allLabels().toList().toByteArrayFromListChar().deflate())
                writeObject(isLeaf)
                writeObject(termIds.toByteArray().deflate())
                flush()
                close()
            }
        } catch (e: IOException) {
            println(e.stackTraceToString())
        }
    }

    fun writeExternalNotCompress(out: ObjectOutput) {
        try {
            out.apply {
                writeObject(LBS)
                writeObject(isLeaf)
                writeObject(allLabels())
                writeObject(if (termIds.isNotEmpty()) termIds.toIntArray() else allTermIds())
                flush()
                close()
            }
        } catch (e: IOException) {
            println(e.stackTraceToString())
        }
    }

    fun readExternal(objectInput: ObjectInput): LOUDSWithTermId {
        objectInput.use {
            try {
                val labelsSize = objectInput.readInt()
                val termIdSize = objectInput.readInt()
                LBS = objectInput.readObject() as BitSet
                isLeaf = objectInput.readObject() as BitSet
                labels = (objectInput.readObject() as ByteArray).inflate(labelsSize).toListChar()
                    .toCharArray()
                termIds = (objectInput.readObject() as ByteArray).inflate(termIdSize).toListInt()
                    .toMutableList()
                it.close()
            } catch (e: Exception) {
                println(e.stackTraceToString())
            }
        }
        return LOUDSWithTermId()
    }

    fun readExternalNotCompress(objectInput: ObjectInput): LOUDSWithTermId {
        objectInput.apply {
            try {
                LBS = objectInput.readObject() as BitSet
                isLeaf = objectInput.readObject() as BitSet
                labels = (objectInput.readObject() as CharArray)
                termIdsSaved = (objectInput.readObject() as IntArray)
                close()
            } catch (e: Exception) {
                println(e.stackTraceToString())
            }
        }
        return LOUDSWithTermId(LBS, labels, isLeaf, termIdsSaved)
    }

    fun commonPrefixSearchWithTypoCorrectionPrefix(
        str: String,
        succinctBitVector: SuccinctBitVector,
        maxPenalty: Int = 2,
        maxLen: Int = 12,
        maxResults: Int = 64, // 任意: 暴発防止
    ): List<TypoCorrectionResult> = commonPrefixSearchWithTypoCorrectionProgress(
        str = str,
        startIndex = 0,
        succinctBitVector = succinctBitVector,
        maxPenalty = maxPenalty,
        maxLen = maxLen,
        maxResults = maxResults,
    ).results

    fun commonPrefixSearchWithTypoCorrectionProgress(
        str: CharSequence,
        startIndex: Int,
        succinctBitVector: SuccinctBitVector,
        maxPenalty: Int = 2,
        maxLen: Int = 12,
        maxResults: Int = 64,
    ): TypoSearchProgress {
        if (startIndex !in str.indices) {
            return TypoSearchProgress(emptyList(), emptyList(), emptyMap())
        }

        // Use the exact same character-at-a-time transition as an incremental append. The old
        // cold path used depth-first traversal while append used frontier traversal; once the
        // bounded result set reached maxResults, they retained different typo paths and could
        // produce different first candidates for the same input.
        var progress = TypoSearchProgress(
            results = emptyList(),
            terminalStates = listOf(TypoSearchState(0, 0, 0, "")),
            acceptedPenalties = emptyMap(),
        )
        val acceptedResults = LinkedHashMap<String, Int>()
        val acceptedNodeIndices = HashMap<String, Int>()
        val endExclusive = minOf(str.length, startIndex + maxLen)
        for (index in startIndex until endExclusive) {
            progress = advanceTypoCorrectionSearch(
                previous = progress,
                char = str[index],
                succinctBitVector = succinctBitVector,
                maxPenalty = maxPenalty,
                maxLen = maxLen,
                maxResults = maxResults,
            )
            progress.results.forEach { result ->
                val previousPenalty = acceptedResults[result.yomi]
                if (previousPenalty == null || result.penaltyUsed < previousPenalty) {
                    acceptedResults[result.yomi] = result.penaltyUsed
                    acceptedNodeIndices[result.yomi] = result.nodeIndex
                }
            }
            if (progress.terminalStates.isEmpty()) break
        }

        val results = acceptedResults.entries
            .sortedWith(
                compareBy<Map.Entry<String, Int>> { it.value }
                    .thenByDescending { it.key.length }
                    .thenBy { it.key }
            )
            .map {
                TypoCorrectionResult(
                    yomi = it.key,
                    penaltyUsed = it.value,
                    nodeIndex = checkNotNull(acceptedNodeIndices[it.key]),
                )
            }
        return progress.copy(results = results)
    }

    fun advanceTypoCorrectionSearch(
        previous: TypoSearchProgress,
        char: Char,
        succinctBitVector: SuccinctBitVector,
        maxPenalty: Int = 2,
        maxLen: Int = 12,
        maxResults: Int = 64,
    ): TypoSearchProgress {
        if (previous.acceptedPenalties.size >= maxResults || previous.terminalStates.isEmpty()) {
            return TypoSearchProgress(emptyList(), emptyList(), previous.acceptedPenalties)
        }
        val bestPenaltyByYomi = HashMap(previous.acceptedPenalties)
        val terminalStates = ArrayList<TypoSearchState>()
        val newResults = LinkedHashMap<String, Int>()
        val newResultNodeIndices = HashMap<String, Int>()
        val typoCandidates = getTypoCandidates(char)
        for (state in previous.terminalStates) {
            if (bestPenaltyByYomi.size >= maxResults) break
            if (state.depth >= maxLen) continue
            for (candidate in typoCandidates) {
                val nextPenalty = state.penaltyUsed + candidate.penalty
                if (nextPenalty > maxPenalty) continue
                val child = traverse(state.nodeIndex, candidate.ch, succinctBitVector)
                if (child < 0) continue
                val yomi = state.yomi + candidate.ch
                terminalStates.add(TypoSearchState(child, nextPenalty, state.depth + 1, yomi))
                if (!isLeaf[child]) continue
                val oldPenalty = bestPenaltyByYomi[yomi]
                if (oldPenalty == null || nextPenalty < oldPenalty) {
                    bestPenaltyByYomi[yomi] = nextPenalty
                    newResults[yomi] = nextPenalty
                    newResultNodeIndices[yomi] = child
                }
            }
        }
        val results = newResults.entries
            .sortedWith(
                compareBy<Map.Entry<String, Int>> { it.value }
                    .thenByDescending { it.key.length }
                    .thenBy { it.key }
            )
            .map {
                TypoCorrectionResult(
                    yomi = it.key,
                    penaltyUsed = it.value,
                    nodeIndex = checkNotNull(newResultNodeIndices[it.key]),
                )
            }
        return TypoSearchProgress(results, terminalStates, bestPenaltyByYomi)
    }

    private fun getTypoCandidates(ch: Char): List<TypoCandidate> {
        typoCandidateCache[ch]?.let { return it }
        val key = KanaFlickLayout.keyOf(ch) ?: return listOf(
            TypoCandidate(ch, TypoCategory.Exact)
        ).also { typoCandidateCache[ch] = it }

        val out = ArrayList<TypoCandidate>(16)

        // 1) Exact
        out.add(TypoCandidate(ch, TypoCategory.Exact))

        // 2) TapKeyInFlick: 同じgroup内の別dir
        for (dir in FlickDir.entries) {
            if (dir == key.dir) continue
            val v = KanaFlickLayout.charOf(key.group, dir) ?: continue
            out.add(TypoCandidate(v, TypoCategory.TapKeyInFlick))
        }

        // 3) DistanceNear/Middle/Far: 同dirのまま別groupへ
        for (g in KanaFlickLayout.allGroups()) {
            if (g == key.group) continue
            val v = KanaFlickLayout.charOf(g, key.dir) ?: continue

            val dist = KanaFlickLayout.manhattan(key.group, g)
            val cat = when (dist) {
                1 -> TypoCategory.DistanceNear
                2 -> TypoCategory.DistanceMiddle
                else -> TypoCategory.DistanceFar
            }
            out.add(TypoCandidate(v, cat))
        }

        // 重複排除 + penalty昇順（探索枝刈りに効く）
        return out
            .distinctBy { it.ch to it.category } // 同じ文字が複数カテゴリに入る設計にしたいならここは要調整
            .sortedWith(compareBy<TypoCandidate> { it.penalty }.thenBy { it.ch })
            .also { typoCandidateCache[ch] = it }
    }

    companion object {
        private const val PACKED_ARRAY_THRESHOLD = 500_000

        fun fromPacked(
            LBS: BitSet,
            labels: PackedCharArray,
            isLeaf: BitSet,
            termIds: PackedIntArray,
        ): LOUDSWithTermId = LOUDSWithTermId().apply {
            this.LBS = LBS
            this.labels = charArrayOf()
            this.packedLabels = labels
            this.isLeaf = isLeaf
            this.termIds = arrayListOf()
            this.termIdsSaved = intArrayOf()
            this.packedTermIds = termIds
        }
    }
}
