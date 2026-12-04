package net.pakutoma.jasmine.tenkey.touch

import net.pakutoma.jasmine.core.domain.flick.FlickThresholdShape
import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.listener.KeyTouchCancelReason
import net.pakutoma.jasmine.core.domain.state.GestureType
import net.pakutoma.jasmine.core.domain.touch.KeyRepeatController
import net.pakutoma.jasmine.core.domain.touch.RepeatScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TenKeyTouchEngineTest {

    private class FakeRepeatScheduler : RepeatScheduler {
        private data class ScheduledTask(val runAtMs: Long, val action: Runnable)
        private val tasks = mutableListOf<ScheduledTask>()
        var nowMs: Long = 0L
            private set

        override fun postDelayed(delayMs: Long, action: Runnable) {
            tasks.add(ScheduledTask(nowMs + delayMs, action))
        }

        override fun removeCallbacks(action: Runnable) {
            tasks.removeAll { it.action === action }
        }

        fun advanceBy(deltaMs: Long) {
            val target = nowMs + deltaMs
            while (true) {
                val next = tasks.filter { it.runAtMs <= target }.minByOrNull { it.runAtMs } ?: break
                tasks.remove(next)
                nowMs = next.runAtMs
                next.action.run()
            }
            nowMs = target
        }

        fun pendingCount(): Int = tasks.size
    }

    @Test
    fun nonZeroPointerIdTracksDownMoveAndUpWithoutDroppingGesture() {
        val engine = TenKeyTouchEngine()
        val downEffects = engine.onDown(pointerId = 5, x = 100f, y = 100f, key = Key.KeyA)
        assertTrue(downEffects.contains(TenKeyTouchEngine.Effect.NotifyDown(Key.KeyA)))
        assertEquals(5, engine.activeTouch?.pointerId)

        val moveEffects = engine.onMove(
            pointerId = 5,
            x = 100f,
            y = 40f,
            thresholdPx = 30f,
            thresholdShape = FlickThresholdShape.Radial,
        )
        assertTrue(
            moveEffects.contains(TenKeyTouchEngine.Effect.UpdatePreview(Key.KeyA, GestureType.FlickTop))
        )

        val upEffects = engine.onUp(
            pointerId = 5,
            x = 100f,
            y = 35f,
            thresholdPx = 30f,
            thresholdShape = FlickThresholdShape.Radial,
        )
        assertTrue(
            upEffects.contains(TenKeyTouchEngine.Effect.DispatchGesture(Key.KeyA, GestureType.FlickTop))
        )
        assertNull(engine.activeTouch)
    }

    @Test
    fun multiTouchRolloverCommitsPreviousPointerAndTracksNewPointerId() {
        val engine = TenKeyTouchEngine()
        engine.onDown(pointerId = 2, x = 50f, y = 50f, key = Key.KeyA)

        val rolloverEffects = engine.onPointerDown(
            newPointerId = 7,
            newX = 200f,
            newY = 50f,
            newKey = Key.KeyKA,
            activePointerCurrentX = 10f,
            activePointerCurrentY = 50f,
            thresholdPx = 30f,
            thresholdShape = FlickThresholdShape.Radial,
        )
        assertTrue(
            rolloverEffects.contains(TenKeyTouchEngine.Effect.DispatchGesture(Key.KeyA, GestureType.FlickLeft))
        )
        assertEquals(7, engine.activeTouch?.pointerId)
        assertEquals(Key.KeyKA, engine.activeTouch?.key)

        // Lifting the already-committed first finger must be ignored
        val oldPointerUpEffects = engine.onPointerUp(
            pointerId = 2,
            x = 10f,
            y = 50f,
            thresholdPx = 30f,
            thresholdShape = FlickThresholdShape.Radial,
        )
        assertTrue(oldPointerUpEffects.isEmpty())
        assertEquals(7, engine.activeTouch?.pointerId)

        // Lifting the active second finger dispatches its gesture
        val activeUpEffects = engine.onUp(
            pointerId = 7,
            x = 200f,
            y = 50f,
            thresholdPx = 30f,
            thresholdShape = FlickThresholdShape.Radial,
        )
        assertTrue(
            activeUpEffects.contains(TenKeyTouchEngine.Effect.DispatchGesture(Key.KeyKA, GestureType.Tap))
        )
        assertNull(engine.activeTouch)
    }

    @Test
    fun deleteAndCursorKeysStartLongPressAndSuppressTapOnUpAfterTrigger() {
        listOf(Key.SideKeyDelete, Key.SideKeyCursorLeft, Key.SideKeyCursorRight).forEach { key ->
            val engine = TenKeyTouchEngine()
            val downEffects = engine.onDown(pointerId = 0, x = 10f, y = 10f, key = key)
            assertTrue("Expected StartLongPress for $key", downEffects.contains(TenKeyTouchEngine.Effect.StartLongPress(key)))

            assertEquals(key, engine.markLongPressTriggered())

            val upEffects = engine.onUp(
                pointerId = 0,
                x = 10f,
                y = 10f,
                thresholdPx = 30f,
                thresholdShape = FlickThresholdShape.Radial,
            )
            assertTrue(upEffects.contains(TenKeyTouchEngine.Effect.CancelLongPress))
            assertFalse(
                "Tap must not fire after long-press already triggered for $key",
                upEffects.any { it is TenKeyTouchEngine.Effect.DispatchGesture }
            )
        }
    }

    @Test
    fun flickingRepeatableKeyCancelsLongPressAndDispatchesFlick() {
        val engine = TenKeyTouchEngine()
        engine.onDown(pointerId = 1, x = 100f, y = 100f, key = Key.SideKeyCursorLeft)

        val moveEffects = engine.onMove(
            pointerId = 1,
            x = 100f,
            y = 40f,
            thresholdPx = 30f,
            thresholdShape = FlickThresholdShape.Radial,
        )
        assertTrue(moveEffects.contains(TenKeyTouchEngine.Effect.CancelLongPress))

        val upEffects = engine.onUp(
            pointerId = 1,
            x = 100f,
            y = 40f,
            thresholdPx = 30f,
            thresholdShape = FlickThresholdShape.Radial,
        )
        assertTrue(
            upEffects.contains(
                TenKeyTouchEngine.Effect.DispatchGesture(Key.SideKeyCursorLeft, GestureType.FlickTop)
            )
        )
    }

    @Test
    fun actionCancelCancelsLongPressAndNotifiesCancellation() {
        val engine = TenKeyTouchEngine()
        engine.onDown(pointerId = 3, x = 50f, y = 50f, key = Key.SideKeyDelete)

        val cancelEffects = engine.cancel(KeyTouchCancelReason.ActionCancel)
        assertTrue(cancelEffects.contains(TenKeyTouchEngine.Effect.CancelLongPress))
        assertTrue(
            cancelEffects.contains(
                TenKeyTouchEngine.Effect.CancelTouch(Key.SideKeyDelete, KeyTouchCancelReason.ActionCancel)
            )
        )
        assertNull(engine.activeTouch)
    }

    @Test
    fun keyRepeatControllerFiresFirstTriggerThenRepeatsAndStopsOnCancel() {
        val scheduler = FakeRepeatScheduler()
        val controller = KeyRepeatController(
            scheduler = scheduler,
            defaultInitialDelayMs = 400L,
            defaultRepeatIntervalMs = 50L,
        )
        var firstCount = 0
        var repeatCount = 0

        controller.start(
            onFirstLongPress = { firstCount += 1 },
            onRepeat = { repeatCount += 1 },
        )

        scheduler.advanceBy(399L)
        assertEquals(0, firstCount)
        assertEquals(0, repeatCount)
        assertFalse(controller.hasTriggeredLongPress)

        scheduler.advanceBy(1L)
        assertEquals(1, firstCount)
        assertEquals(0, repeatCount)
        assertTrue(controller.hasTriggeredLongPress)

        scheduler.advanceBy(150L)
        assertEquals(1, firstCount)
        assertEquals(3, repeatCount)

        val triggered = controller.cancel()
        assertTrue(triggered)
        assertFalse(controller.isRunning)
        assertEquals(0, scheduler.pendingCount())

        scheduler.advanceBy(500L)
        assertEquals(1, firstCount)
        assertEquals(3, repeatCount)
    }
}
