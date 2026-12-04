package net.pakutoma.jasmine.learning

/**
 * HashMap + Fenwick Tree (Binary Indexed Tree) による O(log M) の LRU 順位インデックス。
 *
 * 各キーに単調増加する 1-based スロット番号を割り当て、アクティブなスロットに `1` を立てる。
 * - `rankOf(key)` = `activeCount - bit.sum(pos)` (`0` = 最も最近使われたエントリ): `O(log M)`
 * - `touch(key)` = 旧スロット `-1`、新スロット `+1`、`posByKey[key] = newPos`: 償却 `O(log M)`（通常アロケーションゼロ）
 * スロット上限に到達した場合のみアクティブ要素を `1..activeCount` へコンパクションする。
 */
internal class LruRankIndex private constructor(
    initialCapacity: Int,
) {
    private val posByKey = HashMap<Pair<String, String>, Int>()
    private var bit = IntArray(initialCapacity + 1)
    private var nextPos = 1
    private var activeCount = 0

    val size: Int
        get() = activeCount

    fun rankOf(key: Pair<String, String>): Int? {
        val pos = posByKey[key] ?: return null
        return activeCount - prefixSum(pos)
    }

    fun touch(key: Pair<String, String>): Boolean {
        var oldPos = posByKey[key] ?: return false
        if (oldPos == nextPos - 1) return true
        if (nextPos >= bit.size) {
            compact()
            oldPos = posByKey[key] ?: return false
        }
        add(oldPos, -1)
        val newPos = nextPos++
        add(newPos, 1)
        posByKey[key] = newPos
        return true
    }

    /**
     * 先頭要素が最も新しく（rank 0 に近く）なるように複数キーをまとめて最新位置へ繰り上げる。
     */
    fun touchAll(newestFirstKeys: List<Pair<String, String>>): Boolean {
        var changed = false
        for (i in newestFirstKeys.lastIndex downTo 0) {
            if (touch(newestFirstKeys[i])) {
                changed = true
            }
        }
        return changed
    }

    private fun add(index: Int, delta: Int) {
        var i = index
        val limit = bit.size
        while (i < limit) {
            bit[i] += delta
            i += i and -i
        }
    }

    private fun prefixSum(index: Int): Int {
        var sum = 0
        var i = index
        while (i > 0) {
            sum += bit[i]
            i -= i and -i
        }
        return sum
    }

    private fun compact() {
        val orderedOldestFirst = posByKey.entries
            .sortedBy { it.value }
            .map { it.key }
        val requiredCapacity = maxOf(bit.size - 1, orderedOldestFirst.size * 2, 1)
        if (bit.size != requiredCapacity + 1) {
            bit = IntArray(requiredCapacity + 1)
        } else {
            bit.fill(0)
        }
        posByKey.clear()
        rebuildFromOldestFirst(orderedOldestFirst)
    }

    private fun rebuildFromOldestFirst(oldestFirstKeys: List<Pair<String, String>>) {
        activeCount = oldestFirstKeys.size
        nextPos = activeCount + 1
        for (i in oldestFirstKeys.indices) {
            val pos = i + 1
            posByKey[oldestFirstKeys[i]] = pos
            bit[pos] = 1
        }
        for (pos in 1 until bit.size) {
            val parent = pos + (pos and -pos)
            if (parent < bit.size) {
                bit[parent] += bit[pos]
            }
        }
    }

    companion object {
        private const val MIN_CAPACITY = 16_384

        fun fromNewestFirst(
            newestFirstKeys: List<Pair<String, String>>,
            initialCapacity: Int = maxOf(MIN_CAPACITY, newestFirstKeys.size * 2),
        ): LruRankIndex {
            val uniqueNewestFirst = newestFirstKeys.distinct()
            val capacity = maxOf(initialCapacity, uniqueNewestFirst.size * 2, 1)
            val index = LruRankIndex(capacity)
            if (uniqueNewestFirst.isNotEmpty()) {
                index.rebuildFromOldestFirst(uniqueNewestFirst.asReversed())
            }
            return index
        }
    }
}
