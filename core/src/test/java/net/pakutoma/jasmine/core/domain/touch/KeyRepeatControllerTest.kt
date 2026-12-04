package net.pakutoma.jasmine.core.domain.touch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRepeatControllerTest {

    private class FakeRepeatScheduler : RepeatScheduler {
        private data class Entry(val runAtMs: Long, val action: Runnable)

        private val queue = mutableListOf<Entry>()
        var nowMs: Long = 0L
            private set

        override fun postDelayed(delayMs: Long, action: Runnable) {
            queue += Entry(nowMs + delayMs, action)
        }

        override fun removeCallbacks(action: Runnable) {
            queue.removeAll { it.action === action }
        }

        fun advanceBy(deltaMs: Long) {
            val targetMs = nowMs + deltaMs
            while (true) {
                val next = queue.filter { it.runAtMs <= targetMs }.minByOrNull { it.runAtMs } ?: break
                queue.remove(next)
                nowMs = next.runAtMs
                next.action.run()
            }
            nowMs = targetMs
        }
    }

    @Test
    fun shortPressCancelDoesNotInvokeOnRepeatEnd() {
        val scheduler = FakeRepeatScheduler()
        val controller = KeyRepeatController(scheduler = scheduler)
        var firstCount = 0
        var repeatCount = 0
        var endCount = 0

        controller.start(
            initialDelayMs = 400L,
            repeatIntervalMs = 50L,
            onFirstLongPress = { firstCount += 1 },
            onRepeat = { repeatCount += 1 },
            onRepeatEnd = { endCount += 1 },
        )

        scheduler.advanceBy(200L)
        assertFalse(controller.cancel())
        assertEquals(0, firstCount)
        assertEquals(0, repeatCount)
        assertEquals(0, endCount)
    }

    @Test
    fun longPressCancelInvokesOnRepeatEndExactlyOnce() {
        val scheduler = FakeRepeatScheduler()
        val controller = KeyRepeatController(scheduler = scheduler)
        var firstCount = 0
        var repeatCount = 0
        var endCount = 0

        controller.start(
            initialDelayMs = 400L,
            repeatIntervalMs = 50L,
            onFirstLongPress = { firstCount += 1 },
            onRepeat = { repeatCount += 1 },
            onRepeatEnd = { endCount += 1 },
        )

        scheduler.advanceBy(520L)
        assertEquals(1, firstCount)
        assertEquals(2, repeatCount)
        assertEquals(0, endCount)

        assertTrue(controller.cancel())
        assertEquals(1, endCount)

        // 二重キャンセルでは再発火しない
        assertFalse(controller.cancel())
        assertEquals(1, endCount)

        // 停止後は時間が進んでも発火しない
        scheduler.advanceBy(300L)
        assertEquals(1, firstCount)
        assertEquals(2, repeatCount)
        assertEquals(1, endCount)
    }
}
