package net.pakutoma.jasmine.ime_service

import net.pakutoma.jasmine.ime_service.models.CandidateShowFlag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeleteLongPressConversionGateTest {

    @Test
    fun beginFinishAndRefreshStartCoordinateSuspensionWindow() {
        val gate = DeleteLongPressConversionGate()

        assertTrue(gate.mayApplyCandidateResult())
        assertFalse(gate.shouldRenderRawComposing("あいう"))
        assertNull(gate.finishRepeat("あいう"))

        assertTrue(gate.beginRepeat())
        assertFalse(gate.beginRepeat())
        assertTrue(gate.shouldRenderRawComposing("あいう"))
        assertFalse(gate.shouldRenderRawComposing(""))
        assertFalse(gate.mayApplyCandidateResult())

        // リピート中に届いた refresh 収集ではゲートを開かない
        gate.onCandidateRefreshStarted()
        assertFalse(gate.mayApplyCandidateResult())

        // 指を離しても最終 refresh が収集開始されるまで結果適用は抑止されたまま
        assertEquals(CandidateShowFlag.Updating, gate.finishRepeat("あい"))
        assertFalse(gate.shouldRenderRawComposing("あい"))
        assertFalse(gate.mayApplyCandidateResult())
        assertNull(gate.finishRepeat("あい"))

        // 最終 refresh 収集開始でゲート再開放
        gate.onCandidateRefreshStarted()
        assertTrue(gate.mayApplyCandidateResult())
    }

    @Test
    fun finishRepeatReturnsIdleWhenInputBecomesEmpty() {
        val gate = DeleteLongPressConversionGate()
        assertTrue(gate.beginRepeat())
        assertEquals(CandidateShowFlag.Idle, gate.finishRepeat(""))
        assertFalse(gate.mayApplyCandidateResult())

        gate.onCandidateRefreshStarted()
        assertTrue(gate.mayApplyCandidateResult())
    }

    @Test
    fun forceResetImmediatelyReleasesSuspensionAndRepeatState() {
        val gate = DeleteLongPressConversionGate()
        assertTrue(gate.beginRepeat())
        assertFalse(gate.mayApplyCandidateResult())

        gate.forceReset()
        assertTrue(gate.mayApplyCandidateResult())
        assertFalse(gate.shouldRenderRawComposing("あ"))
        assertNull(gate.finishRepeat("あ"))
    }
}
