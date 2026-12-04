package net.pakutoma.jasmine.learning.database

/**
 * 1 つの `(input, out)` 学習エントリに紐づく複数の品詞 ID ペア `(leftId, rightId)` を
 * シリアライズ文字列 (`"l1:r1,l2:r2"`) として管理するヘルパー。
 *
 * 同一表記（ひらがな→ひらがな）の語では、同じ表記に複数品詞（例: 「良い」の形容詞語幹 `い` と
 * 「居る」の一段動詞語幹 `い`、補助動詞 `みる` と本動詞 `みる`）が同居するため、
 * 学習済みの品詞ペアを重複なく蓄積して対象品詞のノードだけをブーストする。
 */
object LearnedPosPairs {
    fun encodePair(leftId: Short, rightId: Short): String = "$leftId:$rightId"

    fun parse(
        posPairs: String?,
        fallbackLeftId: Short? = null,
        fallbackRightId: Short? = null,
    ): Set<Pair<Short, Short>> {
        val result = LinkedHashSet<Pair<Short, Short>>()
        appendParsed(posPairs, result)
        if (fallbackLeftId != null && fallbackRightId != null) {
            result.add(fallbackLeftId to fallbackRightId)
        }
        return result
    }

    fun merge(
        existingPosPairs: String?,
        existingLeftId: Short?,
        existingRightId: Short?,
        incomingPosPairs: String?,
        incomingLeftId: Short?,
        incomingRightId: Short?,
    ): String? {
        val merged = LinkedHashSet<Pair<Short, Short>>()
        appendParsed(existingPosPairs, merged)
        if (existingLeftId != null && existingRightId != null) {
            merged.add(existingLeftId to existingRightId)
        }
        appendParsed(incomingPosPairs, merged)
        if (incomingLeftId != null && incomingRightId != null) {
            merged.add(incomingLeftId to incomingRightId)
        }
        if (merged.isEmpty()) return null
        return merged.joinToString(separator = ",") { (l, r) -> "$l:$r" }
    }

    fun normalizeForInsert(
        posPairs: String?,
        leftId: Short?,
        rightId: Short?,
    ): String? = merge(
        existingPosPairs = null,
        existingLeftId = null,
        existingRightId = null,
        incomingPosPairs = posPairs,
        incomingLeftId = leftId,
        incomingRightId = rightId,
    )

    fun hasAny(
        posPairs: String?,
        fallbackLeftId: Short?,
        fallbackRightId: Short?,
    ): Boolean {
        if (fallbackLeftId != null && fallbackRightId != null) return true
        if (posPairs.isNullOrEmpty()) return false
        var start = 0
        val len = posPairs.length
        while (start < len) {
            val comma = posPairs.indexOf(',', start).let { if (it < 0) len else it }
            val colon = posPairs.indexOf(':', start)
            if (colon in (start + 1) until comma) {
                val l = parseShortSlice(posPairs, start, colon)
                val r = parseShortSlice(posPairs, colon + 1, comma)
                if (l != null && r != null) return true
            }
            start = comma + 1
        }
        return false
    }

    fun matches(
        posPairs: String?,
        fallbackLeftId: Short?,
        fallbackRightId: Short?,
        nodeLeftId: Short,
        nodeRightId: Short,
    ): Boolean {
        if (
            fallbackLeftId != null &&
            fallbackRightId != null &&
            fallbackLeftId == nodeLeftId &&
            fallbackRightId == nodeRightId
        ) {
            return true
        }
        if (posPairs.isNullOrEmpty()) return false
        var start = 0
        val len = posPairs.length
        while (start < len) {
            val comma = posPairs.indexOf(',', start).let { if (it < 0) len else it }
            val colon = posPairs.indexOf(':', start)
            if (colon in (start + 1) until comma) {
                val l = parseShortSlice(posPairs, start, colon)
                val r = parseShortSlice(posPairs, colon + 1, comma)
                if (l != null && r != null && l == nodeLeftId && r == nodeRightId) {
                    return true
                }
            }
            start = comma + 1
        }
        return false
    }

    private fun appendParsed(
        posPairs: String?,
        out: MutableSet<Pair<Short, Short>>,
    ) {
        if (posPairs.isNullOrEmpty()) return
        var start = 0
        val len = posPairs.length
        while (start < len) {
            val comma = posPairs.indexOf(',', start).let { if (it < 0) len else it }
            val colon = posPairs.indexOf(':', start)
            if (colon in (start + 1) until comma) {
                val l = parseShortSlice(posPairs, start, colon)
                val r = parseShortSlice(posPairs, colon + 1, comma)
                if (l != null && r != null) {
                    out.add(l to r)
                }
            }
            start = comma + 1
        }
    }

    private fun parseShortSlice(text: String, start: Int, end: Int): Short? {
        if (start >= end) return null
        var idx = start
        var negative = false
        if (text[idx] == '-') {
            negative = true
            idx++
            if (idx >= end) return null
        }
        var value = 0
        while (idx < end) {
            val ch = text[idx]
            if (ch !in '0'..'9') return null
            value = value * 10 + (ch - '0')
            if (value > Short.MAX_VALUE.toInt() + 1) return null
            idx++
        }
        val signed = if (negative) -value else value
        if (signed < Short.MIN_VALUE || signed > Short.MAX_VALUE) return null
        return signed.toShort()
    }
}
