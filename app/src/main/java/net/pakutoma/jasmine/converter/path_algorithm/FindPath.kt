package net.pakutoma.jasmine.converter.path_algorithm

import net.pakutoma.jasmine.core.domain.extensions.isAllFullWidthNumericSymbol
import net.pakutoma.jasmine.core.domain.extensions.isAllHalfWidthNumericSymbol
import net.pakutoma.jasmine.graph.CandidateSource
import net.pakutoma.jasmine.graph.MozcNodeType
import net.pakutoma.jasmine.graph.Node
import net.pakutoma.jasmine.converter.ConnectionMatrix
import net.pakutoma.jasmine.converter.Other.BOS
import net.pakutoma.jasmine.converter.candidate.BunsetsuCandidateResult
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_LEARNED_DICTIONARY
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_USER_DICTIONARY
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.converter.candidate.CandidateConversionSegment
import net.pakutoma.jasmine.converter.graph.IncrementalGraphMetadata
import net.pakutoma.jasmine.converter.mozc.MozcBoundaryCheckResult
import net.pakutoma.jasmine.converter.mozc.MozcBoundaryChecker
import net.pakutoma.jasmine.converter.mozc.MozcBoundaryMode
import net.pakutoma.jasmine.converter.mozc.MozcSegmenter
import net.pakutoma.jasmine.converter.trace.BoundaryTrace
import net.pakutoma.jasmine.converter.trace.CandidateTrace
import net.pakutoma.jasmine.converter.trace.ForwardDpTrace
import net.pakutoma.jasmine.converter.trace.PenaltyTrace
import timber.log.Timber
import java.util.IdentityHashMap
import java.util.PriorityQueue

class FindPath(
    private var mozcSegmenterProvider: () -> MozcSegmenter? = { null },
    private var mozcBoundaryModeProvider: () -> MozcBoundaryMode = { MozcBoundaryMode.STRICT },
) {

    internal data class ForwardDpCache(
        val inputLength: Int,
        val conversionSignature: Int,
        val connectionMatrixIdentity: Int,
        val beamWidth: Int,
        val nodesBeforePreviousEnd: Map<Int, MutableList<Node>>,
    )

    @Volatile
    private var forwardDpCache: ForwardDpCache? = null

    internal class PathQueueElement {
        lateinit var node: Node
        var priorityCost: Int = 0
        var backwardCost: Int = 0
        var next: PathQueueElement? = null
        var outputPathId: Int = 0
        var sourceMask: Int = 0

        fun set(
            node: Node,
            priorityCost: Int,
            backwardCost: Int,
            next: PathQueueElement?,
            outputPathId: Int,
            sourceMask: Int,
        ): PathQueueElement {
            this.node = node
            this.priorityCost = priorityCost
            this.backwardCost = backwardCost
            this.next = next
            this.outputPathId = outputPathId
            this.sourceMask = sourceMask
            return this
        }
    }

    /** Canonical persistent character paths make equal output text share one integer id. */
    internal class CharPathArena(initialNodeCapacity: Int = 512) {
        private var characters = CharArray(initialNodeCapacity.coerceAtLeast(2))
        private var nextIds = IntArray(characters.size)
        private var lengths = IntArray(characters.size)
        private var containsDigit = BooleanArray(characters.size)
        private var tableIds = IntArray(tableSize(initialNodeCapacity * 2))
        private var nodeCount = 1 // id 0 is the empty path

        fun reset() {
            nodeCount = 1
            tableIds.fill(0)
        }

        fun prepend(segment: String, suffixId: Int): Int {
            var result = suffixId
            for (index in segment.lastIndex downTo 0) {
                result = intern(segment[index], result)
            }
            return result
        }

        fun prependChar(character: Char, suffixId: Int): Int = intern(character, suffixId)

        fun asString(pathId: Int): String = buildString(lengths[pathId]) {
            var current = pathId
            while (current != 0) {
                append(characters[current])
                current = nextIds[current]
            }
        }

        fun asPositions(pathId: Int): List<Int> {
            val result = ArrayList<Int>(lengths[pathId])
            var current = pathId
            while (current != 0) {
                result.add(characters[current].code)
                current = nextIds[current]
            }
            return result
        }

        fun containsDigit(pathId: Int): Boolean = containsDigit[pathId]

        private fun intern(character: Char, nextId: Int): Int {
            if (nodeCount * 10 >= tableIds.size * 6) growTable()
            var slot = hash(character, nextId) and (tableIds.size - 1)
            while (true) {
                val existingId = tableIds[slot]
                if (existingId == 0) break
                if (characters[existingId] == character && nextIds[existingId] == nextId) {
                    return existingId
                }
                slot = (slot + 1) and (tableIds.size - 1)
            }
            if (nodeCount == characters.size) {
                characters = characters.copyOf(characters.size * 2)
                nextIds = nextIds.copyOf(characters.size)
                lengths = lengths.copyOf(characters.size)
                containsDigit = containsDigit.copyOf(characters.size)
            }
            val newId = nodeCount++
            characters[newId] = character
            nextIds[newId] = nextId
            lengths[newId] = lengths[nextId] + 1
            containsDigit[newId] = character.isDigit() || containsDigit[nextId]
            tableIds[slot] = newId
            return newId
        }

        private fun growTable() {
            tableIds = IntArray(tableIds.size * 2)
            for (id in 1 until nodeCount) {
                var slot = hash(characters[id], nextIds[id]) and (tableIds.size - 1)
                while (tableIds[slot] != 0) slot = (slot + 1) and (tableIds.size - 1)
                tableIds[slot] = id
            }
        }

        private companion object {
            fun tableSize(requested: Int): Int {
                var result = 1
                while (result < requested.coerceAtLeast(16)) result = result shl 1
                return result
            }

            fun hash(character: Char, nextId: Int): Int {
                var result = 31 * character.code + nextId
                result = result xor (result ushr 16)
                result *= -2048144789
                return result xor (result ushr 13)
            }
        }
    }

    internal class PathPriorityQueue(initialCapacity: Int = 256) {
        private var elements = arrayOfNulls<PathQueueElement>(initialCapacity.coerceAtLeast(1))
        var size: Int = 0
            private set

        fun isNotEmpty(): Boolean = size != 0

        fun clear() {
            for (index in 0 until size) elements[index] = null
            size = 0
        }

        fun add(element: PathQueueElement) {
            if (size == elements.size) elements = elements.copyOf(elements.size * 2)
            var index = size++
            while (index > 0) {
                val parentIndex = (index - 1) ushr 1
                val parent = checkNotNull(elements[parentIndex])
                if (compare(element, parent) >= 0) break
                elements[index] = parent
                index = parentIndex
            }
            elements[index] = element
        }

        fun poll(): PathQueueElement? {
            if (size == 0) return null
            val result = elements[0]
            val lastIndex = --size
            val last = elements[lastIndex]
            elements[lastIndex] = null
            if (lastIndex != 0) {
                var index = 0
                val half = size ushr 1
                while (index < half) {
                    var childIndex = (index shl 1) + 1
                    var child = checkNotNull(elements[childIndex])
                    val rightIndex = childIndex + 1
                    if (rightIndex < size) {
                        val right = checkNotNull(elements[rightIndex])
                        if (compare(right, child) < 0) {
                            childIndex = rightIndex
                            child = right
                        }
                    }
                    if (compare(checkNotNull(last), child) <= 0) break
                    elements[index] = child
                    index = childIndex
                }
                elements[index] = last
            }
            return result
        }

        private fun compare(first: PathQueueElement, second: PathQueueElement): Int {
            var comparison = first.priorityCost.compareTo(second.priorityCost)
            if (comparison == 0) comparison = first.node.sPos.compareTo(second.node.sPos)
            if (comparison == 0) comparison = first.node.len.compareTo(second.node.len)
            if (comparison == 0) {
                comparison = System.identityHashCode(first.node)
                    .compareTo(System.identityHashCode(second.node))
            }
            return comparison
        }
    }

    /**
     * Reusable working memory for one conversion session's K-best backward search.
     *
     * The old implementation recreated one queue element, output-path object, state-key object,
     * hash-map entry and priority-queue backing array for practically every explored lattice edge
     * on every key press.  None of those objects escape the query.  A Mozc-style session can own
     * this arena and reuse it after the previous query has completed, while the legacy path still
     * gets an isolated one-shot arena.
     */
    internal class BackwardSearchScratch {
        val queue = PathPriorityQueue()
        val nodeIds = IdentityHashMap<Node, Int>()
        val bestBackwardCostByState = StateCostTable()
        val expansionCache = ExpansionCache()
        val charPathArena = CharPathArena()

        private val queueElementPool = ArrayList<PathQueueElement>()
        private var queueElementCount = 0
        var stateRejectionCount: Int = 0
            private set
        var expansionCacheHitCount: Int = 0
        var expansionCacheMissCount: Int = 0

        fun begin(
            graph: MutableMap<Int, MutableList<Node>>,
            preserveNodeIds: Boolean,
            connectionMatrix: ConnectionMatrix.CostTable,
            mozcSegmenter: MozcSegmenter?,
            boundaryMode: MozcBoundaryMode?,
        ) {
            queue.clear()
            bestBackwardCostByState.clear()
            charPathArena.reset()
            queueElementCount = 0
            stateRejectionCount = 0
            expansionCacheHitCount = 0
            expansionCacheMissCount = 0
            if (!preserveNodeIds) {
                nodeIds.clear()
                expansionCache.reset()
                queueElementPool.clear()
            } else {
                // Expansion keys include the predecessor-list identity. A one-character append
                // replaces the restored frontier list, while older pruned lists retain their
                // identity, so only the changed frontier and new suffix miss the cache.
                expansionCache.prepareForIncrementalQuery()
            }
            expansionCache.configure(
                connectionMatrix = connectionMatrix,
                mozcSegmenter = mozcSegmenter,
                boundaryMode = boundaryMode,
            )
            if (!nodeIds.containsKey(BOS)) nodeIds[BOS] = nodeIds.size
            graph.values.forEach { nodes ->
                nodes.forEach { node ->
                    if (!nodeIds.containsKey(node)) nodeIds[node] = nodeIds.size
                }
            }
        }

        /** 制約付き探索の合成 BOS（ピン右文脈持ち）を状態テーブルのキー空間に登録する。 */
        fun registerBosOverride(node: Node) {
            if (!nodeIds.containsKey(node)) nodeIds[node] = nodeIds.size
        }

        fun reset() {
            queue.clear()
            nodeIds.clear()
            bestBackwardCostByState.clear()
            expansionCache.reset()
            queueElementPool.clear()
            charPathArena.reset()
            queueElementCount = 0
            stateRejectionCount = 0
            expansionCacheHitCount = 0
            expansionCacheMissCount = 0
        }

        fun discardInFlightWork() {
            queue.clear()
            bestBackwardCostByState.clear()
            charPathArena.reset()
            queueElementCount = 0
            stateRejectionCount = 0
            expansionCacheHitCount = 0
            expansionCacheMissCount = 0
        }

        fun queueElementCount(): Int = queueElementCount

        fun recordStateRejection() {
            stateRejectionCount++
        }

        fun queueElement(
            node: Node,
            priorityCost: Int,
            backwardCost: Int,
            next: PathQueueElement?,
            outputPathId: Int,
            sourceMask: Int,
        ): PathQueueElement {
            val element = if (queueElementCount < queueElementPool.size) {
                queueElementPool[queueElementCount]
            } else {
                PathQueueElement().also(queueElementPool::add)
            }
            queueElementCount++
            return element.set(node, priorityCost, backwardCost, next, outputPathId, sourceMask)
        }

        fun prependOutput(segment: String, suffixId: Int): Int =
            charPathArena.prepend(segment, suffixId)

        fun outputString(pathId: Int): String = charPathArena.asString(pathId)

        fun outputContainsDigit(pathId: Int): Boolean = charPathArena.containsDigit(pathId)
    }

    internal class ExpansionList(
        val previousNodes: Array<Node?>,
        val localCosts: IntArray,
        val size: Int,
    )

    /**
     * Memoizes the immutable part of a backward expansion.  For an appended input, most lattice
     * nodes and their following 3-node n-gram context are identical to the previous key press.
     * Boundary validation, matrix lookup and n-gram scoring for those states therefore need to be
     * performed only once per session.
     */
    internal class ExpansionCache(initialCapacity: Int = 256) {
        private var currentNode = IntArray(tableSize(initialCapacity))
        private var nextNode1 = IntArray(currentNode.size)
        private var nextNode2 = IntArray(currentNode.size)
        private var nextNode3 = IntArray(currentNode.size)
        private var adjustedScore = IntArray(currentNode.size)
        private var predecessorLists = arrayOfNulls<List<Node>>(currentNode.size)
        private var values = arrayOfNulls<ExpansionList>(currentNode.size)
        private var stamps = IntArray(currentNode.size)
        private var generation = 1
        private var entryCount = 0
        private var configured = false
        private var configuredConnectionMatrix: ConnectionMatrix.CostTable? = null
        private var configuredMozcSegmenter: MozcSegmenter? = null
        private var configuredBoundaryMode: MozcBoundaryMode? = null

        fun configure(
            connectionMatrix: ConnectionMatrix.CostTable,
            mozcSegmenter: MozcSegmenter?,
            boundaryMode: MozcBoundaryMode?,
        ) {
            if (
                !configured ||
                configuredConnectionMatrix !== connectionMatrix ||
                configuredMozcSegmenter !== mozcSegmenter ||
                configuredBoundaryMode != boundaryMode
            ) {
                reset()
                configured = true
                configuredConnectionMatrix = connectionMatrix
                configuredMozcSegmenter = mozcSegmenter
                configuredBoundaryMode = boundaryMode
            }
        }

        fun clear() {
            entryCount = 0
            generation++
            if (generation == 0) {
                stamps.fill(0)
                generation = 1
            }
        }

        fun reset() {
            clear()
            predecessorLists.fill(null)
            values.fill(null)
            configured = false
            configuredConnectionMatrix = null
            configuredMozcSegmenter = null
            configuredBoundaryMode = null
        }

        fun prepareForIncrementalQuery() {
            if (entryCount < MAX_RETAINED_ENTRY_COUNT) return
            clear()
            predecessorLists.fill(null)
            values.fill(null)
        }

        fun get(
            currentNode: Int,
            nextNode1: Int,
            nextNode2: Int,
            nextNode3: Int,
            adjustedScore: Int,
            predecessorList: List<Node>,
        ): ExpansionList? {
            var slot = hash(
                currentNode,
                nextNode1,
                nextNode2,
                nextNode3,
                adjustedScore,
                predecessorList,
            ) and (stamps.size - 1)
            while (stamps[slot] == generation) {
                if (
                    this.currentNode[slot] == currentNode &&
                    this.nextNode1[slot] == nextNode1 &&
                    this.nextNode2[slot] == nextNode2 &&
                    this.nextNode3[slot] == nextNode3 &&
                    this.adjustedScore[slot] == adjustedScore &&
                    this.predecessorLists[slot] === predecessorList
                ) return values[slot]
                slot = (slot + 1) and (stamps.size - 1)
            }
            return null
        }

        fun put(
            currentNode: Int,
            nextNode1: Int,
            nextNode2: Int,
            nextNode3: Int,
            adjustedScore: Int,
            predecessorList: List<Node>,
            value: ExpansionList,
        ) {
            if ((entryCount + 1) * 10 >= stamps.size * 6) grow()
            var slot = hash(
                currentNode,
                nextNode1,
                nextNode2,
                nextNode3,
                adjustedScore,
                predecessorList,
            ) and (stamps.size - 1)
            while (stamps[slot] == generation) {
                if (
                    this.currentNode[slot] == currentNode &&
                    this.nextNode1[slot] == nextNode1 &&
                    this.nextNode2[slot] == nextNode2 &&
                    this.nextNode3[slot] == nextNode3 &&
                    this.adjustedScore[slot] == adjustedScore &&
                    this.predecessorLists[slot] === predecessorList
                ) {
                    values[slot] = value
                    return
                }
                slot = (slot + 1) and (stamps.size - 1)
            }
            stamps[slot] = generation
            this.currentNode[slot] = currentNode
            this.nextNode1[slot] = nextNode1
            this.nextNode2[slot] = nextNode2
            this.nextNode3[slot] = nextNode3
            this.adjustedScore[slot] = adjustedScore
            this.predecessorLists[slot] = predecessorList
            values[slot] = value
            entryCount++
        }

        private fun grow() {
            val oldCurrentNode = currentNode
            val oldNextNode1 = nextNode1
            val oldNextNode2 = nextNode2
            val oldNextNode3 = nextNode3
            val oldAdjustedScore = adjustedScore
            val oldPredecessorLists = predecessorLists
            val oldValues = values
            val oldStamps = stamps
            val oldGeneration = generation

            currentNode = IntArray(oldCurrentNode.size * 2)
            nextNode1 = IntArray(currentNode.size)
            nextNode2 = IntArray(currentNode.size)
            nextNode3 = IntArray(currentNode.size)
            adjustedScore = IntArray(currentNode.size)
            predecessorLists = arrayOfNulls(currentNode.size)
            values = arrayOfNulls(currentNode.size)
            stamps = IntArray(currentNode.size)
            generation = 1
            entryCount = 0
            oldStamps.indices.forEach { slot ->
                if (oldStamps[slot] == oldGeneration) {
                    put(
                        currentNode = oldCurrentNode[slot],
                        nextNode1 = oldNextNode1[slot],
                        nextNode2 = oldNextNode2[slot],
                        nextNode3 = oldNextNode3[slot],
                        adjustedScore = oldAdjustedScore[slot],
                        predecessorList = checkNotNull(oldPredecessorLists[slot]),
                        value = checkNotNull(oldValues[slot]),
                    )
                }
            }
        }

        private companion object {
            fun tableSize(requested: Int): Int {
                var result = 1
                while (result < requested.coerceAtLeast(16)) result = result shl 1
                return result
            }

            fun hash(
                currentNode: Int,
                nextNode1: Int,
                nextNode2: Int,
                nextNode3: Int,
                adjustedScore: Int,
                predecessorList: List<Node>,
            ): Int {
                var result = currentNode
                result = 31 * result + nextNode1
                result = 31 * result + nextNode2
                result = 31 * result + nextNode3
                result = 31 * result + adjustedScore
                result = 31 * result + System.identityHashCode(predecessorList)
                return result xor (result ushr 16)
            }

            const val MAX_RETAINED_ENTRY_COUNT = 32_768
        }
    }

    /** Open-addressed state table; clearing it retains capacity and allocates no entry objects. */
    internal class StateCostTable(initialCapacity: Int = 256) {
        private var nodeIdentity = IntArray(tableSize(initialCapacity))
        private var nextIdentity1 = IntArray(nodeIdentity.size)
        private var nextIdentity2 = IntArray(nodeIdentity.size)
        private var nextIdentity3 = IntArray(nodeIdentity.size)
        private var outputPathId = IntArray(nodeIdentity.size)
        private var sourceMask = IntArray(nodeIdentity.size)
        private var costs = IntArray(nodeIdentity.size)
        private var stamps = IntArray(nodeIdentity.size)
        private var generation = 1
        private var entryCount = 0

        fun clear() {
            entryCount = 0
            generation++
            if (generation == 0) {
                stamps.fill(0)
                generation = 1
            }
        }

        fun putIfLower(
            nodeIdentity: Int,
            nextIdentity1: Int,
            nextIdentity2: Int,
            nextIdentity3: Int,
            outputPathId: Int,
            sourceMask: Int,
            cost: Int,
        ): Boolean {
            if ((entryCount + 1) * 10 >= stamps.size * 6) grow()
            var slot = hash(
                nodeIdentity,
                nextIdentity1,
                nextIdentity2,
                nextIdentity3,
                outputPathId,
                sourceMask,
            ) and (stamps.size - 1)
            while (stamps[slot] == generation) {
                if (
                    this.nodeIdentity[slot] == nodeIdentity &&
                    this.nextIdentity1[slot] == nextIdentity1 &&
                    this.nextIdentity2[slot] == nextIdentity2 &&
                    this.nextIdentity3[slot] == nextIdentity3 &&
                    this.sourceMask[slot] == sourceMask &&
                    this.outputPathId[slot] == outputPathId
                ) {
                    if (cost >= costs[slot]) return false
                    costs[slot] = cost
                    return true
                }
                slot = (slot + 1) and (stamps.size - 1)
            }
            stamps[slot] = generation
            this.nodeIdentity[slot] = nodeIdentity
            this.nextIdentity1[slot] = nextIdentity1
            this.nextIdentity2[slot] = nextIdentity2
            this.nextIdentity3[slot] = nextIdentity3
            this.outputPathId[slot] = outputPathId
            this.sourceMask[slot] = sourceMask
            costs[slot] = cost
            entryCount++
            return true
        }

        fun containsExactCost(
            nodeIdentity: Int,
            nextIdentity1: Int,
            nextIdentity2: Int,
            nextIdentity3: Int,
            outputPathId: Int,
            sourceMask: Int,
            cost: Int,
        ): Boolean {
            var slot = hash(
                nodeIdentity,
                nextIdentity1,
                nextIdentity2,
                nextIdentity3,
                outputPathId,
                sourceMask,
            ) and (stamps.size - 1)
            while (stamps[slot] == generation) {
                if (
                    this.nodeIdentity[slot] == nodeIdentity &&
                    this.nextIdentity1[slot] == nextIdentity1 &&
                    this.nextIdentity2[slot] == nextIdentity2 &&
                    this.nextIdentity3[slot] == nextIdentity3 &&
                    this.sourceMask[slot] == sourceMask &&
                    this.outputPathId[slot] == outputPathId
                ) return costs[slot] == cost
                slot = (slot + 1) and (stamps.size - 1)
            }
            return false
        }

        private fun grow() {
            val oldNodeIdentity = nodeIdentity
            val oldNextIdentity1 = nextIdentity1
            val oldNextIdentity2 = nextIdentity2
            val oldNextIdentity3 = nextIdentity3
            val oldOutputPathId = outputPathId
            val oldSourceMask = sourceMask
            val oldCosts = costs
            val oldStamps = stamps
            val oldGeneration = generation

            nodeIdentity = IntArray(oldNodeIdentity.size * 2)
            nextIdentity1 = IntArray(nodeIdentity.size)
            nextIdentity2 = IntArray(nodeIdentity.size)
            nextIdentity3 = IntArray(nodeIdentity.size)
            outputPathId = IntArray(nodeIdentity.size)
            sourceMask = IntArray(nodeIdentity.size)
            costs = IntArray(nodeIdentity.size)
            stamps = IntArray(nodeIdentity.size)
            generation = 1
            entryCount = 0
            oldStamps.indices.forEach { slot ->
                if (oldStamps[slot] == oldGeneration) {
                    putIfLower(
                        nodeIdentity = oldNodeIdentity[slot],
                        nextIdentity1 = oldNextIdentity1[slot],
                        nextIdentity2 = oldNextIdentity2[slot],
                        nextIdentity3 = oldNextIdentity3[slot],
                        outputPathId = oldOutputPathId[slot],
                        sourceMask = oldSourceMask[slot],
                        cost = oldCosts[slot],
                    )
                }
            }
        }

        private companion object {
            fun tableSize(requested: Int): Int {
                var result = 1
                while (result < requested.coerceAtLeast(16)) result = result shl 1
                return result
            }

            fun hash(
                nodeIdentity: Int,
                nextIdentity1: Int,
                nextIdentity2: Int,
                nextIdentity3: Int,
                outputPathId: Int,
                sourceMask: Int,
            ): Int {
                var result = nodeIdentity
                result = 31 * result + nextIdentity1
                result = 31 * result + nextIdentity2
                result = 31 * result + nextIdentity3
                result = 31 * result + outputPathId
                result = 31 * result + sourceMask
                return result xor (result ushr 16)
            }
        }
    }

    /** Primitive open-addressed table retaining the exact K best suffixes per lattice context. */
    internal class KBestStateCostTable(
        private val k: Int,
        initialCapacity: Int = 256,
    ) {
        private var nodeIdentity = IntArray(tableSize(initialCapacity))
        private var nextIdentity1 = IntArray(nodeIdentity.size)
        private var nextIdentity2 = IntArray(nodeIdentity.size)
        private var nextIdentity3 = IntArray(nodeIdentity.size)
        private var pathIds = IntArray(nodeIdentity.size * k)
        private var costs = IntArray(nodeIdentity.size * k)
        private var counts = ByteArray(nodeIdentity.size)
        private var stamps = IntArray(nodeIdentity.size)
        private var generation = 1
        private var entryCount = 0

        fun clear() {
            entryCount = 0
            generation++
            if (generation == 0) {
                stamps.fill(0)
                generation = 1
            }
        }

        fun putIfAmongLowest(
            nodeIdentity: Int,
            nextIdentity1: Int,
            nextIdentity2: Int,
            nextIdentity3: Int,
            pathId: Int,
            cost: Int,
        ): Boolean {
            if ((entryCount + 1) * 10 >= stamps.size * 6) grow()
            val slot = findSlot(nodeIdentity, nextIdentity1, nextIdentity2, nextIdentity3)
            if (stamps[slot] != generation) {
                stamps[slot] = generation
                this.nodeIdentity[slot] = nodeIdentity
                this.nextIdentity1[slot] = nextIdentity1
                this.nextIdentity2[slot] = nextIdentity2
                this.nextIdentity3[slot] = nextIdentity3
                counts[slot] = 1
                pathIds[slot * k] = pathId
                costs[slot * k] = cost
                entryCount++
                return true
            }

            val base = slot * k
            val count = counts[slot].toInt()
            for (index in 0 until count) {
                if (pathIds[base + index] == pathId) {
                    if (cost >= costs[base + index]) return false
                    costs[base + index] = cost
                    return true
                }
            }
            if (count < k) {
                pathIds[base + count] = pathId
                costs[base + count] = cost
                counts[slot] = (count + 1).toByte()
                return true
            }
            var worstIndex = 0
            for (index in 1 until k) {
                if (costs[base + index] > costs[base + worstIndex]) worstIndex = index
            }
            if (cost >= costs[base + worstIndex]) return false
            pathIds[base + worstIndex] = pathId
            costs[base + worstIndex] = cost
            return true
        }

        fun contains(
            nodeIdentity: Int,
            nextIdentity1: Int,
            nextIdentity2: Int,
            nextIdentity3: Int,
            pathId: Int,
            cost: Int,
        ): Boolean {
            val slot = findSlot(nodeIdentity, nextIdentity1, nextIdentity2, nextIdentity3)
            if (stamps[slot] != generation) return false
            val base = slot * k
            for (index in 0 until counts[slot].toInt()) {
                if (pathIds[base + index] == pathId && costs[base + index] == cost) return true
            }
            return false
        }

        private fun findSlot(
            nodeIdentity: Int,
            nextIdentity1: Int,
            nextIdentity2: Int,
            nextIdentity3: Int,
        ): Int {
            var slot = hash(
                nodeIdentity,
                nextIdentity1,
                nextIdentity2,
                nextIdentity3,
            ) and (stamps.size - 1)
            while (stamps[slot] == generation) {
                if (
                    this.nodeIdentity[slot] == nodeIdentity &&
                    this.nextIdentity1[slot] == nextIdentity1 &&
                    this.nextIdentity2[slot] == nextIdentity2 &&
                    this.nextIdentity3[slot] == nextIdentity3
                ) return slot
                slot = (slot + 1) and (stamps.size - 1)
            }
            return slot
        }

        private fun grow() {
            val oldNodeIdentity = nodeIdentity
            val oldNextIdentity1 = nextIdentity1
            val oldNextIdentity2 = nextIdentity2
            val oldNextIdentity3 = nextIdentity3
            val oldPathIds = pathIds
            val oldCosts = costs
            val oldCounts = counts
            val oldStamps = stamps
            val oldGeneration = generation

            nodeIdentity = IntArray(oldNodeIdentity.size * 2)
            nextIdentity1 = IntArray(nodeIdentity.size)
            nextIdentity2 = IntArray(nodeIdentity.size)
            nextIdentity3 = IntArray(nodeIdentity.size)
            pathIds = IntArray(nodeIdentity.size * k)
            costs = IntArray(nodeIdentity.size * k)
            counts = ByteArray(nodeIdentity.size)
            stamps = IntArray(nodeIdentity.size)
            generation = 1
            entryCount = 0
            oldStamps.indices.forEach { slot ->
                if (oldStamps[slot] == oldGeneration) {
                    val oldBase = slot * k
                    for (index in 0 until oldCounts[slot].toInt()) {
                        putIfAmongLowest(
                            nodeIdentity = oldNodeIdentity[slot],
                            nextIdentity1 = oldNextIdentity1[slot],
                            nextIdentity2 = oldNextIdentity2[slot],
                            nextIdentity3 = oldNextIdentity3[slot],
                            pathId = oldPathIds[oldBase + index],
                            cost = oldCosts[oldBase + index],
                        )
                    }
                }
            }
        }

        private companion object {
            fun tableSize(requested: Int): Int {
                var result = 1
                while (result < requested.coerceAtLeast(16)) result = result shl 1
                return result
            }

            fun hash(
                nodeIdentity: Int,
                nextIdentity1: Int,
                nextIdentity2: Int,
                nextIdentity3: Int,
            ): Int {
                var result = nodeIdentity
                result = 31 * result + nextIdentity1
                result = 31 * result + nextIdentity2
                result = 31 * result + nextIdentity3
                return result xor (result ushr 16)
            }
        }
    }

    companion object {
        private val bosNodes: List<Node> = listOf(BOS)
        private const val MAX_BUNSETSU_SPLIT_PATTERNS = 4
    }

    private var forwardDpTraceSink: MutableList<ForwardDpTrace>? = null

    fun configureMozcParityProviders(
        mozcSegmenterProvider: () -> MozcSegmenter?,
        mozcBoundaryModeProvider: () -> MozcBoundaryMode = { MozcBoundaryMode.STRICT },
    ) {
        this.mozcSegmenterProvider = mozcSegmenterProvider
        this.mozcBoundaryModeProvider = mozcBoundaryModeProvider
    }

    fun backwardAStar(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        connectionIds: ShortArray,
        connectionMatrixSize: Int,
        n: Int,
        beamWidth: Int = 20,
        cancellationCheck: () -> Unit = {},
    ): MutableList<Candidate> = backwardAStar(
        graph = graph,
        length = length,
        connectionMatrix = ConnectionMatrix.fromShortArray(connectionIds, connectionMatrixSize),
        n = n,
        beamWidth = beamWidth,
        cancellationCheck = cancellationCheck,
    )

    fun backwardAStar(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        connectionMatrix: ConnectionMatrix.CostTable,
        n: Int,
        beamWidth: Int = 20,
        cancellationCheck: () -> Unit = {},
        bosOverride: Node? = null,
    ): MutableList<Candidate> {
        cancellationCheck()
        val effectiveBeamWidth = beamWidth.coerceAtLeast(1)
        val incrementalMetadata = graph as? IncrementalGraphMetadata
        val reusableForwardDp = forwardDpCache?.takeIf { cached ->
            incrementalMetadata != null &&
                incrementalMetadata.forwardDpReusableThroughEndIndex == cached.inputLength &&
                incrementalMetadata.conversionSignature == cached.conversionSignature &&
                length == cached.inputLength + 1 &&
                cached.connectionMatrixIdentity == System.identityHashCode(connectionMatrix) &&
                cached.beamWidth == effectiveBeamWidth
        }
        val forwardDpStartPosition = if (reusableForwardDp != null) {
            reusableForwardDp.nodesBeforePreviousEnd.forEach { (position, nodes) ->
                graph[position] = nodes
            }
            reusableForwardDp.inputLength
        } else {
            1
        }
        forwardDp(
            graph = graph,
            length = length,
            connectionMatrix = connectionMatrix,
            beamWidth = effectiveBeamWidth,
            startPosition = forwardDpStartPosition,
            cancellationCheck = cancellationCheck,
            bosOverride = bosOverride,
        )
        forwardDpCache = incrementalMetadata?.let {
            ForwardDpCache(
                inputLength = length,
                conversionSignature = it.conversionSignature,
                connectionMatrixIdentity = System.identityHashCode(connectionMatrix),
                beamWidth = effectiveBeamWidth,
                nodesBeforePreviousEnd = (0 until length).associateWithTo(LinkedHashMap()) { position ->
                    graph[position]?.toMutableList() ?: mutableListOf()
                },
            )
        }

        val resultFinal = mutableListOf<Candidate>()
        val foundStrings = HashSet<String>()

        val searchScratch = BackwardSearchScratch()
        searchScratch.begin(
            graph = graph,
            preserveNodeIds = false,
            connectionMatrix = connectionMatrix,
            mozcSegmenter = null,
            boundaryMode = null,
        )
        bosOverride?.let(searchScratch::registerBosOverride)
        val pQueue = searchScratch.queue

        graph[length + 1]?.get(0)?.let { eos ->
            pQueue.add(
                searchScratch.queueElement(
                    node = eos,
                    priorityCost = 0,
                    backwardCost = 0,
                    next = null,
                    outputPathId = 0,
                    sourceMask = 0,
                )
            )
        } ?: return resultFinal

        var cancellationPollCounter = 0
        while (pQueue.isNotEmpty()) {
            if (cancellationPollCounter++ and 0x3f == 0) cancellationCheck()
            val element = pQueue.poll() ?: break
            val currentNode = element.node
            if (!isCurrentBestBackwardState(element, searchScratch)) continue

            if (currentNode.tango == "BOS") {
                val stringFromNode = searchScratch.outputString(element.outputPathId)
                val yomiUsedFromNode = getYomiUsedFromPath(element)

                if (foundStrings.add(stringFromNode)) {
                    val segments = getConversionSegmentsFromPath(element)
                    val candidate = Candidate(
                        string = stringFromNode,
                        type = resolveCandidateType(
                            string = stringFromNode,
                            sources = candidateSourcesFromMask(element.sourceMask),
                        ),
                        yomi = yomiUsedFromNode,
                        length = length.toUByte(),
                        score = element.priorityCost,
                        leftId = segments.firstOrNull()?.leftId ?: element.next?.node?.l,
                        rightId = segments.lastOrNull()?.rightId ?: element.next?.node?.r,
                        conversionSegments = segments,
                    )
                    resultFinal.add(candidate)
                }

                if (resultFinal.size >= n) {
                    return resultFinal
                }
            } else {
                val prevNodes = getPrevNodes2(
                    graph = graph,
                    node = currentNode,
                    startPosition = currentNode.sPos,
                    bosOverride = bosOverride,
                )
                for (prevNode in prevNodes) {
                    // BOS から到達不能なノード（制約付き探索での間引きの帰結）は
                    // 展開しない。forward f が MAX のままなので優先度が計算できない。
                    if (prevNode.f == Int.MAX_VALUE && prevNode.tango != "BOS") continue
                    val localCost = getEdgeCost(
                        rid = prevNode.r.toInt(),
                        lid = currentNode.l.toInt(),
                        connectionMatrix = connectionMatrix,
                    ) + currentNode.adjustedScore
                    enqueueBackwardExpansion(prevNode, localCost, element, searchScratch)
                }
            }
        }

        return resultFinal
    }

    private fun forwardDp(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        connectionMatrix: ConnectionMatrix.CostTable,
        beamWidth: Int = 20,
        startPosition: Int = 1,
        cancellationCheck: () -> Unit = {},
        bosOverride: Node? = null,
    ) {
        for (i in startPosition..length + 1) {
            cancellationCheck()
            val nodes = graph[i] ?: continue

            for (node in nodes) {
                val nodeScore = node.adjustedScore
                var score = Int.MAX_VALUE
                var bestPrev: Node? = null
                val prevNodes = getPrevNodes(graph, node, i, bosOverride)

                for (prev in prevNodes) {
                    // 制約付き探索でノードを間引いた場合、BOS から到達不能な prev は
                    // f == MAX_VALUE のまま。加算するとオーバーフローして負になり
                    // A* の優先度が壊れるので必ずスキップする。
                    if (prev.f == Int.MAX_VALUE) continue
                    val edgeCost = getEdgeCost(
                        rid = prev.r.toInt(),
                        lid = node.l.toInt(),
                        connectionMatrix = connectionMatrix,
                    )
                    val tempCost = prev.f + nodeScore + edgeCost
                    if (tempCost < score) {
                        score = tempCost
                        bestPrev = prev
                    }
                }

                node.prev = bestPrev
                node.f = score
            }

            val traceSink = forwardDpTraceSink
            val beforePruning = traceSink?.let { nodes.toList() }
            if (i <= length && nodes.size > beamWidth) {
                nodes.sortBy { it.f }
                nodes.subList(beamWidth, nodes.size).clear()
            }
            traceSink?.add(
                ForwardDpTrace(
                    position = i,
                    nodeCountBeforePruning = beforePruning?.size ?: nodes.size,
                    nodeCountAfterPruning = graph[i]?.size ?: nodes.size,
                    keptNodes = (graph[i] ?: nodes).map { it.tango },
                    droppedNodes = if (beforePruning != null && i <= length && beforePruning.size > beamWidth) {
                        beforePruning.sortedBy { it.f }.drop(beamWidth).map { it.tango }
                    } else {
                        emptyList()
                    },
                ),
            )
        }
    }

    private fun forwardDpWithLog(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        connectionMatrix: ConnectionMatrix.CostTable,
        beamWidth: Int = 20,
    ) {
        for (i in 1..length + 1) {
            val nodes = graph[i] ?: continue

            for (node in nodes) {
                val nodeScore = node.adjustedScore
                var score = Int.MAX_VALUE
                var bestPrev: Node? = null
                val prevNodes = getPrevNodes(graph, node, i)

                for (prev in prevNodes) {
                    // 制約付き探索でノードを間引いた場合、BOS から到達不能な prev は
                    // f == MAX_VALUE のまま。加算するとオーバーフローして負になり
                    // A* の優先度が壊れるので必ずスキップする。
                    if (prev.f == Int.MAX_VALUE) continue
                    val edgeCost = getEdgeCost(
                        rid = prev.r.toInt(),
                        lid = node.l.toInt(),
                        connectionMatrix = connectionMatrix,
                    )
                    val tempCost = prev.f + nodeScore + edgeCost
                    if (tempCost < score) {
                        score = tempCost
                        bestPrev = prev
                    }
                }

                node.prev = bestPrev
                node.f = score
            }

            if (i <= length && nodes.size > beamWidth) {
                val originalNodeCount = nodes.size
                nodes.sortBy { it.f }
                val prunedNodes = nodes.take(beamWidth).toMutableList()
                graph[i] = prunedNodes
                Timber.d("    - forwardDp 枝刈り @位置$i: $originalNodeCount -> ${prunedNodes.size} ノード")
            }
        }
    }

    private fun getPrevNodes(
        graph: MutableMap<Int, MutableList<Node>>,
        node: Node,
        startPosition: Int,
        bosOverride: Node? = null,
    ): List<Node> {
        val index =
            if (node.tango == "EOS") {
                startPosition - 1
            } else {
                startPosition - node.len
            }

        if ((startPosition - node.len) == 0) {
            return bosOverride?.let(::listOf) ?: bosNodes
        }
        if (index < 0) return emptyList()
        return graph[index] ?: emptyList()
    }

    private fun getPrevNodes2(
        graph: MutableMap<Int, MutableList<Node>>,
        node: Node,
        startPosition: Int,
        bosOverride: Node? = null,
    ): List<Node> {
        val index =
            if (node.tango == "EOS") {
                startPosition - 1
            } else {
                startPosition
            }

        if (startPosition == 0) {
            return bosOverride?.let(::listOf) ?: bosNodes
        }
        if (index < 0) return emptyList()
        return graph[index] ?: emptyList()
    }

    private fun enqueueBackwardExpansion(
        previousNode: Node,
        localCost: Int,
        element: PathQueueElement,
        scratch: BackwardSearchScratch,
    ) {
        val backwardCost = element.backwardCost + localCost
        val outputPathId = if (previousNode.tango == "BOS") {
            element.outputPathId
        } else {
            scratch.prependOutput(previousNode.tango, element.outputPathId)
        }
        val sourceMask = element.sourceMask or previousNode.candidateSource.toMask()
        val nodeIds = scratch.nodeIds
        if (
            !scratch.bestBackwardCostByState.putIfLower(
                nodeIdentity = nodeIds.getValue(previousNode),
                nextIdentity1 = nodeIds.getValue(element.node),
                nextIdentity2 = element.next?.node?.let(nodeIds::getValue) ?: -1,
                nextIdentity3 = element.next?.next?.node?.let(nodeIds::getValue) ?: -1,
                outputPathId = outputPathId,
                sourceMask = sourceMask,
                cost = backwardCost,
            )
        ) {
            scratch.recordStateRejection()
            return
        }
        scratch.queue.add(
            scratch.queueElement(
                node = previousNode,
                priorityCost = backwardCost + previousNode.f +
                    if (scratch.outputContainsDigit(outputPathId)) 2000 else 0,
                backwardCost = backwardCost,
                next = element,
                outputPathId = outputPathId,
                sourceMask = sourceMask,
            ),
        )
    }

    private fun isCurrentBestBackwardState(
        element: PathQueueElement,
        scratch: BackwardSearchScratch,
    ): Boolean {
        val next = element.next ?: return true // The initial EOS element is not in the state table.
        val nodeIds = scratch.nodeIds
        return scratch.bestBackwardCostByState.containsExactCost(
            nodeIdentity = nodeIds.getValue(element.node),
            nextIdentity1 = nodeIds.getValue(next.node),
            nextIdentity2 = next.next?.node?.let(nodeIds::getValue) ?: -1,
            nextIdentity3 = next.next?.next?.node?.let(nodeIds::getValue) ?: -1,
            outputPathId = element.outputPathId,
            sourceMask = element.sourceMask,
            cost = element.backwardCost,
        )
    }

    private fun getEdgeCost(
        rid: Int,
        lid: Int,
        connectionMatrix: ConnectionMatrix.CostTable,
    ): Int {
        return connectionMatrix.cost(rid, lid)
    }

    private fun getStringFromNode(node: Node): String {
        var tempNode = node
        val result = mutableListOf<String>()

        while (tempNode.tango != "EOS") {
            tempNode.next?.let {
                result.add(it.tango)
                tempNode = it
            }
        }

        return result.dropLast(1).joinToString("")
    }

    private fun candidateSourcesFromNode(node: Node): Sequence<CandidateSource> = sequence {
        var current = node.next
        while (current != null && current.tango != "EOS") {
            yield(current.candidateSource)
            current = current.next
        }
    }

    private fun candidateSourcesFromPath(path: PathQueueElement): Sequence<CandidateSource> =
        generateSequence(path) { it.next }
            .map { it.node }
            .filter { it.tango != "BOS" && it.tango != "EOS" }
            .map { it.candidateSource }

    private fun CandidateSource.toMask(): Int = when (this) {
        CandidateSource.LEARNED_DICTIONARY -> 1
        CandidateSource.USER_DICTIONARY -> 2
        CandidateSource.SYSTEM, CandidateSource.UNKNOWN -> 0
    }

    private fun candidateSourcesFromMask(mask: Int): Sequence<CandidateSource> = sequence {
        if (mask and 1 != 0) yield(CandidateSource.LEARNED_DICTIONARY)
        if (mask and 2 != 0) yield(CandidateSource.USER_DICTIONARY)
    }

    private fun resolveCandidateType(
        string: String,
        sources: Sequence<CandidateSource>,
    ): Byte {
        var containsUserDictionary = false
        for (source in sources) {
            when (source) {
                CandidateSource.LEARNED_DICTIONARY ->
                    return CANDIDATE_TYPE_LEARNED_DICTIONARY

                CandidateSource.USER_DICTIONARY -> containsUserDictionary = true
                CandidateSource.SYSTEM, CandidateSource.UNKNOWN -> Unit
            }
        }
        if (containsUserDictionary) return CANDIDATE_TYPE_USER_DICTIONARY
        return when {
            string.isAllFullWidthNumericSymbol() -> 30.toByte()
            string.isAllHalfWidthNumericSymbol() -> 31.toByte()
            else -> 1.toByte()
        }
    }

    private fun getYomiUsedFromNode(node: Node): String {
        var tempNode = node
        val result = mutableListOf<String>()

        while (tempNode.tango != "EOS") {
            tempNode.next?.let {
                result.add(it.yomiUsed)
                tempNode = it
            }
        }

        return result.dropLast(1).joinToString("")
    }

    fun backwardAStarWithBunsetsu(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        connectionIds: ShortArray,
        connectionMatrixSize: Int,
        n: Int,
        beamWidth: Int = 20,
        penaltyTrace: MutableList<PenaltyTrace>? = null,
        forwardDpTrace: MutableList<ForwardDpTrace>? = null,
        boundaryTrace: MutableList<BoundaryTrace>? = null,
        candidateTrace: MutableList<CandidateTrace>? = null,
        cancellationCheck: () -> Unit = {},
    ): BunsetsuCandidateResult = backwardAStarWithBunsetsu(
        graph = graph,
        length = length,
        connectionMatrix = ConnectionMatrix.fromShortArray(connectionIds, connectionMatrixSize),
        n = n,
        beamWidth = beamWidth,
        penaltyTrace = penaltyTrace,
        forwardDpTrace = forwardDpTrace,
        boundaryTrace = boundaryTrace,
        candidateTrace = candidateTrace,
        cancellationCheck = cancellationCheck,
    )

    fun backwardAStarWithBunsetsu(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        connectionMatrix: ConnectionMatrix.CostTable,
        n: Int,
        beamWidth: Int = 20,
        penaltyTrace: MutableList<PenaltyTrace>? = null,
        forwardDpTrace: MutableList<ForwardDpTrace>? = null,
        boundaryTrace: MutableList<BoundaryTrace>? = null,
        candidateTrace: MutableList<CandidateTrace>? = null,
        cancellationCheck: () -> Unit = {},
    ): BunsetsuCandidateResult {
        cancellationCheck()
        val incrementalMetadata = graph as? IncrementalGraphMetadata
        val mozcSegmenter = mozcSegmenterProvider()
        if (mozcSegmenter != null) {
            applyMozcPrefixSuffixPenalty(
                graph = graph,
                length = length,
                segmenter = mozcSegmenter,
                trace = penaltyTrace,
            )
        }

        val effectiveBeamWidth = beamWidth.coerceAtLeast(1)
        val reusableForwardDp = forwardDpCache?.takeIf { cached ->
            forwardDpTrace == null &&
                incrementalMetadata != null &&
                incrementalMetadata.forwardDpReusableThroughEndIndex == cached.inputLength &&
                incrementalMetadata.conversionSignature == cached.conversionSignature &&
                length == cached.inputLength + 1 &&
                cached.connectionMatrixIdentity == System.identityHashCode(connectionMatrix) &&
                cached.beamWidth == effectiveBeamWidth
        }
        val forwardDpStartPosition = if (reusableForwardDp != null) {
            reusableForwardDp.nodesBeforePreviousEnd.forEach { (position, nodes) ->
                graph[position] = nodes
            }
            reusableForwardDp.inputLength
        } else {
            1
        }

        forwardDpTraceSink = forwardDpTrace
        try {
            forwardDp(
                graph = graph,
                length = length,
                connectionMatrix = connectionMatrix,
                beamWidth = effectiveBeamWidth,
                startPosition = forwardDpStartPosition,
                cancellationCheck = cancellationCheck,
            )
        } finally {
            forwardDpTraceSink = null
        }

        forwardDpCache = if (incrementalMetadata != null) {
            ForwardDpCache(
                inputLength = length,
                conversionSignature = incrementalMetadata.conversionSignature,
                connectionMatrixIdentity = System.identityHashCode(connectionMatrix),
                beamWidth = effectiveBeamWidth,
                nodesBeforePreviousEnd = (0 until length).associateWithTo(LinkedHashMap()) { position ->
                    graph[position]?.toMutableList() ?: mutableListOf()
                },
            )
        } else {
            null
        }
        val boundaryMode = mozcBoundaryModeProvider()
        val boundaryChecker = mozcSegmenter?.let {
            MozcBoundaryChecker(
                segmenter = it,
                mode = boundaryMode,
            )
        }

        val resultFinal = mutableListOf<Candidate>()
        val splitPatterns = mutableListOf<List<Int>>()
        val splitPatternByCandidateString = linkedMapOf<String, List<Int>>()
        val foundStrings = HashSet<String>()

        val searchScratch = BackwardSearchScratch()
        searchScratch.begin(
            graph = graph,
            preserveNodeIds = false,
            connectionMatrix = connectionMatrix,
            mozcSegmenter = mozcSegmenter,
            boundaryMode = boundaryMode,
        )
        val pQueue = searchScratch.queue

        graph[length + 1]?.get(0)?.let {
            pQueue.add(
                searchScratch.queueElement(
                    node = it,
                    priorityCost = 0,
                    backwardCost = 0,
                    next = null,
                    outputPathId = 0,
                    sourceMask = 0,
                ),
            )
        }
            ?: return BunsetsuCandidateResult(emptyList(), emptyList()).also {
            }

        var cancellationPollCounter = 0
        while (pQueue.isNotEmpty()) {
            if (cancellationPollCounter++ and 0x3f == 0) cancellationCheck()
            val element = pQueue.poll() ?: break
            val currentNode = element.node
            if (!isCurrentBestBackwardState(element, searchScratch)) continue

            if (currentNode.tango == "BOS") {
                val stringFromNode = searchScratch.outputString(element.outputPathId)
                val yomiUsedFromNode = getYomiUsedFromPath(element)
                val totalCost = element.priorityCost
                candidateTrace?.add(
                    CandidateTrace(
                        candidate = stringFromNode,
                        yomi = yomiUsedFromNode,
                        totalCost = totalCost,
                        path = getPathStringsFromPath(element),
                    ),
                )

                if (foundStrings.add(stringFromNode)) {
                    val bunsetsuPositions = getBunsetsuPositionsFromPath(element)
                    if (
                        splitPatterns.none { it == bunsetsuPositions } &&
                        splitPatterns.size < MAX_BUNSETSU_SPLIT_PATTERNS
                    ) {
                        splitPatterns.add(bunsetsuPositions)
                    }
                    splitPatternByCandidateString[stringFromNode] = bunsetsuPositions

                    val segments = getConversionSegmentsFromPath(element)
                    val candidate = Candidate(
                        string = stringFromNode,
                        type = resolveCandidateType(
                            string = stringFromNode,
                            sources = candidateSourcesFromMask(element.sourceMask),
                        ),
                        length = length.toUByte(),
                        yomi = yomiUsedFromNode,
                        score = totalCost,
                        leftId = segments.firstOrNull()?.leftId ?: element.next?.node?.l,
                        rightId = segments.lastOrNull()?.rightId ?: element.next?.node?.r,
                        conversionSegments = segments,
                    )
                    resultFinal.add(candidate)
                }

                if (resultFinal.size >= n) {
                    return BunsetsuCandidateResult(
                        candidates = resultFinal.sortedBy { it.score }.take(n),
                        splitPatterns = splitPatterns,
                        splitPatternByCandidateString = splitPatternByCandidateString,
                    )
                }
            } else {
                val prevNodes = getPrevNodes2(
                    graph = graph,
                    node = currentNode,
                    startPosition = currentNode.sPos,
                )
                for (prevNode in prevNodes) {
                    if (boundaryChecker != null) {
                        val isEdge = prevNode.mozcNodeType == MozcNodeType.BOS ||
                            currentNode.mozcNodeType == MozcNodeType.EOS
                        val result = boundaryChecker.check(prevNode, currentNode, isEdge)
                        boundaryTrace?.add(
                            BoundaryTrace(
                                leftTango = prevNode.tango,
                                rightTango = currentNode.tango,
                                leftRid = prevNode.r.toInt(),
                                rightLid = currentNode.l.toInt(),
                                isEdge = isEdge,
                                isSingleSegment = boundaryMode == MozcBoundaryMode.ONLY_EDGE,
                                result = result.name,
                            ),
                        )
                        if (result == MozcBoundaryCheckResult.INVALID) continue
                    }
                    val localCost = getEdgeCost(
                        rid = prevNode.r.toInt(),
                        lid = currentNode.l.toInt(),
                        connectionMatrix = connectionMatrix,
                    ) + currentNode.adjustedScore
                    enqueueBackwardExpansion(prevNode, localCost, element, searchScratch)
                }
            }
        }

        return BunsetsuCandidateResult(
            candidates = resultFinal.sortedBy { it.score }.take(n),
            splitPatterns = splitPatterns,
            splitPatternByCandidateString = splitPatternByCandidateString,
        )
    }

    fun backwardAStarWithBunsetsuWithLog(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        connectionIds: ShortArray,
        connectionMatrixSize: Int,
        n: Int,
        beamWidth: Int = 20,
    ): Pair<List<Candidate>, List<Int>> = backwardAStarWithBunsetsuWithLog(
        graph = graph,
        length = length,
        connectionMatrix = ConnectionMatrix.fromShortArray(connectionIds, connectionMatrixSize),
        n = n,
        beamWidth = beamWidth,
    )

    fun backwardAStarWithBunsetsuWithLog(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        connectionMatrix: ConnectionMatrix.CostTable,
        n: Int,
        beamWidth: Int = 20,
    ): Pair<List<Candidate>, List<Int>> {
        val totalStartTime = System.currentTimeMillis()
        Timber.d("▼ backwardAStarWithBunsetsu 開始 (入力長: $length)")

        val forwardDpStartTime = System.currentTimeMillis()

        forwardDpWithLog(
            graph = graph,
            length = length,
            connectionMatrix = connectionMatrix,
            beamWidth = beamWidth.coerceAtLeast(1),
        )

        val forwardDpTime = System.currentTimeMillis() - forwardDpStartTime
        Timber.d("  ├─ forwardDp 処理時間: ${forwardDpTime}ms")

        val backwardAStarStartTime = System.currentTimeMillis()

        val resultFinal = mutableListOf<Candidate>()
        var bestBunsetsuPositions: List<Int> = emptyList()
        val foundStrings = HashSet<String>()

        val pQueue: PriorityQueue<Pair<Node, Int>> =
            PriorityQueue(
                compareBy<Pair<Node, Int>> { it.second }
                    .thenBy { it.first.sPos }
                    .thenBy { it.first.len }
                    .thenBy { System.identityHashCode(it.first) },
            )

        graph[length + 1]?.get(0)?.let { pQueue.add(Pair(it, 0)) }
            ?: return Pair(emptyList(), emptyList())

        var loopCount = 0
        var maxQueueSize = 0

        while (pQueue.isNotEmpty()) {
            loopCount++
            maxQueueSize = maxOf(maxQueueSize, pQueue.size)

            val node = pQueue.poll() ?: break

            if (node.first.tango == "BOS") {
                val stringFromNode = getStringFromNode(node.first)
                val yomiUsedFromNode = getYomiUsedFromNode(node.first)
                val bunsetsuPositions = getBunsetsuPositions(node.first)

                if (foundStrings.add(stringFromNode)) {
                    if (resultFinal.isEmpty()) {
                        bestBunsetsuPositions = bunsetsuPositions
                    }

                    val candidate = Candidate(
                        string = stringFromNode,
                        type = resolveCandidateType(
                            string = stringFromNode,
                            sources = candidateSourcesFromNode(node.first),
                        ),
                        yomi = yomiUsedFromNode,
                        length = length.toUByte(),
                        score = if (stringFromNode.any { it.isDigit() }) {
                            node.second + 2000
                        } else {
                            node.second
                        },
                        leftId = node.first.next?.l,
                        rightId = node.first.next?.r,
                    )
                    resultFinal.add(candidate)
                }

                if (resultFinal.size >= n) {
                    val backwardAStarTime = System.currentTimeMillis() - backwardAStarStartTime
                    val totalTime = System.currentTimeMillis() - totalStartTime
                    Timber.d("  ├─ 後方A*探索 処理時間: ${backwardAStarTime}ms (早期リターン)")
                    Timber.d("  │  ├─ ループ回数: $loopCount 回")
                    Timber.d("  │  └─ pQueue最大サイズ: $maxQueueSize")
                    Timber.d("▼ backwardAStarWithBunsetsu 完了 (全体: ${totalTime}ms)")
                    return Pair(resultFinal, bestBunsetsuPositions)
                }
            } else {
                val prevNodes = getPrevNodes2(
                    graph = graph,
                    node = node.first,
                    startPosition = node.first.sPos,
                )

                for (prevNode in prevNodes) {
                    val edgeScore = getEdgeCost(
                        rid = prevNode.r.toInt(),
                        lid = node.first.l.toInt(),
                        connectionMatrix = connectionMatrix,
                    )

                    prevNode.g = node.first.g + edgeScore + node.first.adjustedScore
                    prevNode.next = node.first

                    val result2 = Pair(prevNode, prevNode.g + prevNode.f)
                    pQueue.add(result2)
                }
            }
        }

        val backwardAStarTime = System.currentTimeMillis() - backwardAStarStartTime
        val totalTime = System.currentTimeMillis() - totalStartTime
        Timber.d("  ├─ 後方A*探索 処理時間: ${backwardAStarTime}ms")
        Timber.d("  │  ├─ ループ回数: $loopCount 回")
        Timber.d("  │  └─ pQueue最大サイズ: $maxQueueSize")
        Timber.d("▼ backwardAStarWithBunsetsu 完了 (全体: ${totalTime}ms)")

        return Pair(resultFinal.sortedBy { it.score }, bestBunsetsuPositions)
    }

    private fun applyMozcPrefixSuffixPenalty(
        graph: MutableMap<Int, MutableList<Node>>,
        length: Int,
        segmenter: MozcSegmenter,
        trace: MutableList<PenaltyTrace>?,
    ) {
        graph.values.forEach { nodes ->
            applyMozcPrefixSuffixPenaltyToNodes(nodes, length, segmenter, trace)
        }
    }

    private fun applyMozcPrefixSuffixPenaltyToNodes(
        nodes: List<Node>,
        length: Int,
        segmenter: MozcSegmenter,
        trace: MutableList<PenaltyTrace>?,
    ) {
        nodes.forEach nodeLoop@{ node ->
            if (node.mozcNodeType != MozcNodeType.NOR) {
                node.adjustedScore = node.score
                return@nodeLoop
            }

            val prefixPenalty = when {
                node.sPos != 0 -> 0
                ExactInputPenaltyPolicy.shouldZeroPrefixPenalty(node, length) -> 0
                else -> segmenter.getPrefixPenalty(node.l.toInt())
            }
            val suffixPenalty = if (node.sPos + node.len.toInt() == length) {
                segmenter.getSuffixPenalty(node.r.toInt())
            } else {
                0
            }

            node.adjustedScore = node.score + prefixPenalty + suffixPenalty
            if (prefixPenalty != 0 || suffixPenalty != 0) {
                trace?.add(
                    PenaltyTrace(
                        tango = node.tango,
                        yomiUsed = node.yomiUsed,
                        startPos = node.sPos,
                        endPos = node.sPos + node.len.toInt(),
                        leftId = node.l.toInt(),
                        rightId = node.r.toInt(),
                        baseCost = node.score,
                        prefixPenalty = prefixPenalty,
                        suffixPenalty = suffixPenalty,
                        adjustedCost = node.adjustedScore,
                    ),
                )
            }
        }
    }

    private fun getPathFromNode(node: Node): List<String> {
        var tempNode = node
        val result = mutableListOf<String>()

        while (tempNode.tango != "EOS") {
            tempNode.next?.let {
                if (it.tango != "EOS") {
                    result.add(it.tango)
                }
                tempNode = it
            } ?: break
        }

        return result
    }

    private fun getStringFromPath(path: PathQueueElement): String {
        val result = StringBuilder()
        var current: PathQueueElement? = path
        while (current != null) {
            val node = current.node
            if (node.tango != "BOS" && node.tango != "EOS") {
                result.append(node.tango)
            }
            current = current.next
        }
        return result.toString()
    }

    private fun getYomiUsedFromPath(path: PathQueueElement): String {
        val result = StringBuilder()
        var current: PathQueueElement? = path
        while (current != null) {
            val node = current.node
            if (node.tango != "BOS" && node.tango != "EOS") {
                result.append(node.yomiUsed)
            }
            current = current.next
        }
        return result.toString()
    }

    private fun getPathStringsFromPath(path: PathQueueElement): List<String> {
        val result = mutableListOf<String>()
        var current: PathQueueElement? = path
        while (current != null) {
            val node = current.node
            if (node.tango != "BOS" && node.tango != "EOS") {
                result.add(node.tango)
            }
            current = current.next
        }
        return result
    }

    private fun getConversionSegmentsFromPath(path: PathQueueElement): List<CandidateConversionSegment> {
        val result = mutableListOf<CandidateConversionSegment>()
        var current: PathQueueElement? = path
        while (current != null) {
            val node = current.node
            if (node.tango != "BOS" && node.tango != "EOS") {
                result.add(
                    CandidateConversionSegment(
                        reading = node.yomiUsed,
                        surface = node.tango,
                        start = node.sPos,
                        length = node.len.toInt(),
                        leftId = node.l,
                        rightId = node.r,
                        wordCost = node.score,
                    )
                )
            }
            current = current.next
        }
        return result
    }

    private fun getBunsetsuPositionsFromPath(
        path: PathQueueElement,
    ): List<Int> {
        val positions = mutableListOf<Int>()
        var currentPosition = 0

        var current: PathQueueElement? = path
        while (current != null) {
            val node = current.node
            if (node.tango != "BOS" && node.tango != "EOS") {
                if (currentPosition > 0) {
                    // Mozc's boundary table constrains conversion paths; it does not represent
                    // the split points used by the IME's sequential bunsetsu conversion UI.
                    // Keep display splitting on the original POS-based rule.
                    val isBoundary = isIndependentWord(node.l)
                    if (isBoundary) {
                        positions.add(currentPosition)
                    }
                }
                currentPosition += node.len.toInt()
            }
            current = current.next
        }

        return positions
    }

    private fun getBunsetsuPositions(
        bosNode: Node,
    ): List<Int> {
        val positions = mutableListOf<Int>()
        var currentPosition = 0
        var tempNode = bosNode.next

        while (tempNode != null && tempNode.tango != "EOS") {
            if (currentPosition > 0) {
                val isBoundary = isIndependentWord(tempNode.l)
                if (isBoundary) {
                    positions.add(currentPosition)
                }
            }
            currentPosition += tempNode.len.toInt()
            tempNode = tempNode.next
        }

        return positions
    }

    private fun isIndependentWord(id: Short): Boolean {
        return when (val idInt = id.toInt()) {
            in 12..28, in 2590..2670 -> true
            in 577..856 -> true
            in 2390..2471 -> true
            in 1842..2195 -> idInt !in 1937..2040
            else -> false
        }
    }
}
