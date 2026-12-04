package net.pakutoma.jasmine.ime_service

import net.pakutoma.jasmine.ime_service.flick_preview.ComposingTextArbiter
import org.junit.Assert.assertEquals
import org.junit.Test

class JasmineLeftContextCacheTest {

    @Test
    fun cachesLeftContextWithinSameComposingSession() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val connection = Any()
        var fetchCount = 0
        val requestedLengths = mutableListOf<Int>()

        val first = cache.getOrFetch(connection, composingLength = 1) { length ->
            fetchCount += 1
            requestedLengths += length
            "前の行\n今日のと"
        }
        val second = cache.getOrFetch(connection, composingLength = 2) { length ->
            fetchCount += 1
            requestedLengths += length
            "別の文字列"
        }
        val third = cache.getOrFetch(connection, composingLength = 4) { length ->
            fetchCount += 1
            requestedLengths += length
            "さらに別"
        }

        assertEquals("今日の", first)
        assertEquals("今日の", second)
        assertEquals("今日の", third)
        assertEquals(1, fetchCount)
        assertEquals(listOf(101), requestedLengths)
    }

    @Test
    fun cachesEmptyLeftContextWithoutRefetching() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val connection = Any()
        var fetchCount = 0

        val first = cache.getOrFetch(connection, composingLength = 1) {
            fetchCount += 1
            "と"
        }
        val second = cache.getOrFetch(connection, composingLength = 2) {
            fetchCount += 1
            "とり"
        }

        assertEquals("", first)
        assertEquals("", second)
        assertEquals(1, fetchCount)
    }

    @Test
    fun cachesEmptyLeftContextWhenReaderReturnsNullUntilSessionEnds() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val connection = Any()
        var fetchCount = 0

        val first = cache.getOrFetch(connection, composingLength = 1) {
            fetchCount += 1
            null
        }
        val second = cache.getOrFetch(connection, composingLength = 2) {
            fetchCount += 1
            "確定済みとり"
        }

        assertEquals("", first)
        assertEquals("", second)
        assertEquals(1, fetchCount)

        // セッション終了後は再取得できる
        cache.onSelectionUpdated(candidatesStart = -1, candidatesEnd = -1)
        val nextSession = cache.getOrFetch(connection, composingLength = 1) {
            fetchCount += 1
            "確定済みと"
        }

        assertEquals("確定済み", nextSession)
        assertEquals(2, fetchCount)
    }

    @Test
    fun invalidatesAndRefetchesWhenConnectionChangesOrBecomesNull() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val firstConnection = Any()
        val secondConnection = Any()
        var fetchCount = 0

        val first = cache.getOrFetch(firstConnection, composingLength = 1) {
            fetchCount += 1
            "最初と"
        }
        val second = cache.getOrFetch(secondConnection, composingLength = 1) {
            fetchCount += 1
            "次と"
        }
        val nullResult = cache.getOrFetch(null, composingLength = 1) {
            fetchCount += 1
            "呼ばれない"
        }
        val refetchedAfterNull = cache.getOrFetch(secondConnection, composingLength = 1) {
            fetchCount += 1
            "再取得と"
        }

        assertEquals("最初", first)
        assertEquals("次", second)
        assertEquals("", nullResult)
        assertEquals("再取得", refetchedAfterNull)
        assertEquals(3, fetchCount)
    }

    @Test
    fun keepsCacheAcrossComposingGrowthAtSameCandidatesStart() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val connection = Any()
        var fetchCount = 0

        val first = cache.getOrFetch(connection, composingLength = 1) {
            fetchCount += 1
            "今日のと"
        }
        cache.onSelectionUpdated(candidatesStart = 3, candidatesEnd = 4)
        cache.onSelectionUpdated(candidatesStart = 3, candidatesEnd = 5)
        cache.onSelectionUpdated(candidatesStart = 3, candidatesEnd = 7)

        val second = cache.getOrFetch(connection, composingLength = 4) {
            fetchCount += 1
            "再取得されてはいけない"
        }

        assertEquals("今日の", first)
        assertEquals("今日の", second)
        assertEquals(1, fetchCount)
    }

    @Test
    fun invalidatesWhenSelectionHasNoComposingRegionOrCandidatesStartShifts() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val connection = Any()
        var fetchCount = 0

        assertEquals(
            "最初の",
            cache.getOrFetch(connection, composingLength = 1) {
                fetchCount += 1
                "最初のと"
            },
        )
        cache.onSelectionUpdated(candidatesStart = 3, candidatesEnd = 4)

        // 未確定開始位置がずれた場合は無効化
        cache.onSelectionUpdated(candidatesStart = 5, candidatesEnd = 6)
        assertEquals(
            "書き換わり",
            cache.getOrFetch(connection, composingLength = 1) {
                fetchCount += 1
                "書き換わりと"
            },
        )

        // 未確定なし通知で無効化
        cache.onSelectionUpdated(candidatesStart = -1, candidatesEnd = -1)
        assertEquals(
            "確定後",
            cache.getOrFetch(connection, composingLength = 1) {
                fetchCount += 1
                "確定後と"
            },
        )

        assertEquals(3, fetchCount)
    }

    @Test
    fun invalidateClearsCachedValue() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val connection = Any()
        var fetchCount = 0

        assertEquals(
            "前",
            cache.getOrFetch(connection, composingLength = 1) {
                fetchCount += 1
                "前と"
            },
        )
        cache.invalidate()
        assertEquals(
            "後",
            cache.getOrFetch(connection, composingLength = 1) {
                fetchCount += 1
                "後と"
            },
        )
        assertEquals(2, fetchCount)
    }

    @Test
    fun usesDisplayedComposingLengthAcrossLiveConversionFirstAndSecondKeystrokes() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val arbiter = ComposingTextArbiter(
            writeComposingText = { _, _ -> true },
            finishComposingText = { true },
        )
        val connection = Any()
        var fetchCount = 0

        // ライブ変換有効・フリックのみ無効の1打鍵目: 生の読み「と」を先に表示してから候補要求する
        arbiter.setCanonical("と", 1)
        val first = cache.getOrFetch(
            connectionKey = connection,
            composingLength = arbiter.displayedComposingLengthBeforeCursor(),
        ) {
            fetchCount += 1
            "今日のと"
        }

        // 2打鍵目で読みが伸びても同じ未確定開始位置ならキャッシュから「今日の」が返る
        cache.onSelectionUpdated(candidatesStart = 3, candidatesEnd = 4)
        arbiter.setCanonical("とき", 1)
        cache.onSelectionUpdated(candidatesStart = 3, candidatesEnd = 5)
        val second = cache.getOrFetch(
            connectionKey = connection,
            composingLength = arbiter.displayedComposingLengthBeforeCursor(),
        ) {
            fetchCount += 1
            "再取得されてはいけない"
        }

        assertEquals("今日の", first)
        assertEquals("今日の", second)
        assertEquals(1, fetchCount)
    }

    @Test
    fun usesDisplayedComposingLengthWhenComposingIncludesTailText() {
        val cache = JasmineLeftContextCache(maxLeftContextChars = 100)
        val arbiter = ComposingTextArbiter(
            writeComposingText = { _, _ -> true },
            finishComposingText = { true },
        )
        val connection = Any()

        // input="き" + stringInTail="ょうの" がエディタに未確定表示されている状態
        arbiter.setCanonical("きょうの", 1)
        val leftContext = cache.getOrFetch(
            connectionKey = connection,
            composingLength = arbiter.displayedComposingLengthBeforeCursor(),
        ) {
            "今日のきょうの"
        }

        assertEquals("今日の", leftContext)
    }
}
