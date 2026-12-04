package net.pakutoma.jasmine.core.domain.flick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RuntimeGestureSettingsTest {

    @Test
    fun updatePublishesOneNormalizedAtomicSnapshotAndRevision() {
        val source = MutableRuntimeGestureSettingsSource()
        val initial = source.snapshot()

        assertSame(initial, source.update())

        val updated = source.update(
            flickSensitivity = -20
        )

        assertEquals(1, updated.flickSensitivity)
        assertEquals(initial.revision + 1L, updated.revision)
        assertSame(updated, source.snapshot())
    }

    @Test
    fun delegatingSourceSwitchesWithoutChangingConsumerReference() {
        val fallback = MutableRuntimeGestureSettingsSource()
        val shared = MutableRuntimeGestureSettingsSource(
            RuntimeGestureSettings(flickSensitivity = 25)
        )
        val source = DelegatingRuntimeGestureSettingsSource(fallback)

        source.bind(shared)
        assertEquals(25, source.snapshot().flickSensitivity)

        shared.update(flickSensitivity = 175)
        assertEquals(175, source.snapshot().flickSensitivity)

        source.bind(null)
        assertEquals(20, source.snapshot().flickSensitivity)
    }

    @Test
    fun thresholdShapeUpdatesAtomicallyAndAdvancesRevision() {
        val source = MutableRuntimeGestureSettingsSource()

        val updated = source.update(
            flickThresholdShape = FlickThresholdShape.Rectangular
        )

        assertEquals(FlickThresholdShape.Rectangular, updated.flickThresholdShape)
        assertEquals(1L, updated.revision)
        assertEquals(FlickThresholdShape.Rectangular, source.snapshot().flickThresholdShape)
    }
}
