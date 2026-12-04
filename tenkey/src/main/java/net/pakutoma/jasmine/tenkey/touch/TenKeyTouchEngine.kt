package net.pakutoma.jasmine.tenkey.touch

import net.pakutoma.jasmine.core.domain.flick.FlickDirection as CoreFlickDirection
import net.pakutoma.jasmine.core.domain.flick.FlickGestureMath
import net.pakutoma.jasmine.core.domain.flick.FlickThresholdShape
import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.listener.KeyTouchCancelReason
import net.pakutoma.jasmine.core.domain.state.GestureType

/**
 * 12 キー（`:tenkey`）のタッチ・マルチタッチポインタ ID・フリック判定・長押し状態遷移を
 * Android View から分離した純粋状態機械。
 *
 * - 追跡対象は常に `pointerId` で識別し、`pointerIndex` との混同や `pointer = 0` 固定を排除する。
 * - 2 本目以降の指が押下された場合は、アクティブポインタをその時点の座標で確定（ロールオーバー）し、
 *   新しいポインタへ追跡を切り替える。
 * - 長押し対象キー（削除・左右カーソル）は押下時にタイマー開始を指示し、フリック方向へ移動した瞬間
 *   または離上・キャンセル・ロールオーバー時に確実に停止を指示する。
 */
class TenKeyTouchEngine(
    private val longPressRepeatableKeys: Set<Key> = DEFAULT_LONG_PRESS_KEYS,
) {
    data class ActiveTouch(
        val key: Key,
        val pointerId: Int,
        val initialX: Float,
        val initialY: Float,
        val lastGesture: GestureType = GestureType.Tap,
        val longPressTriggered: Boolean = false,
    )

    sealed class Effect {
        data class NotifyDown(val key: Key) : Effect()
        data class BeginPreview(val key: Key) : Effect()
        data class UpdatePreview(val key: Key, val gestureType: GestureType) : Effect()
        data class UpdateKeyVisual(val key: Key, val gestureType: GestureType) : Effect()
        data class StartLongPress(val key: Key) : Effect()
        data object CancelLongPress : Effect()
        data class DispatchGesture(val key: Key, val gestureType: GestureType) : Effect()
        data class RestoreKeyLabel(val key: Key) : Effect()
        data class SetPressedKey(val key: Key) : Effect()
        data object ResetAllKeys : Effect()
        data class CancelTouch(val key: Key, val reason: KeyTouchCancelReason) : Effect()
    }

    var activeTouch: ActiveTouch? = null
        private set

    fun onDown(
        pointerId: Int,
        x: Float,
        y: Float,
        key: Key,
    ): List<Effect> {
        val effects = mutableListOf<Effect>()
        if (activeTouch != null) {
            effects += cancel(KeyTouchCancelReason.PointerInterrupted)
        }
        if (key == Key.NotSelected) {
            return effects
        }
        activeTouch = ActiveTouch(
            key = key,
            pointerId = pointerId,
            initialX = x,
            initialY = y,
        )
        effects += Effect.NotifyDown(key)
        effects += Effect.BeginPreview(key)
        effects += Effect.SetPressedKey(key)
        if (key in longPressRepeatableKeys) {
            effects += Effect.StartLongPress(key)
        }
        return effects
    }

    fun onMove(
        pointerId: Int,
        x: Float,
        y: Float,
        thresholdPx: Float,
        thresholdShape: FlickThresholdShape,
    ): List<Effect> {
        val current = activeTouch ?: return emptyList()
        if (current.pointerId != pointerId) return emptyList()

        val gesture = classifyGesture(
            initialX = current.initialX,
            initialY = current.initialY,
            currentX = x,
            currentY = y,
            thresholdPx = thresholdPx,
            thresholdShape = thresholdShape,
        )
        val effects = mutableListOf<Effect>()
        if (gesture != GestureType.Tap && current.key in longPressRepeatableKeys && !current.longPressTriggered) {
            effects += Effect.CancelLongPress
        }
        activeTouch = current.copy(lastGesture = gesture)
        effects += Effect.UpdatePreview(current.key, gesture)
        effects += Effect.UpdateKeyVisual(current.key, gesture)
        return effects
    }

    fun onPointerDown(
        newPointerId: Int,
        newX: Float,
        newY: Float,
        newKey: Key,
        activePointerCurrentX: Float?,
        activePointerCurrentY: Float?,
        thresholdPx: Float,
        thresholdShape: FlickThresholdShape,
    ): List<Effect> {
        val current = activeTouch
        if (current == null) {
            return onDown(newPointerId, newX, newY, newKey)
        }
        // モード切替・記号キー押下中の 2 本目タッチは無視（既存仕様維持）
        if (
            current.key == Key.SideKeySymbol ||
            current.key == Key.SideKeyNumberMode ||
            current.key == Key.SideKeyInputMode
        ) {
            return emptyList()
        }

        val effects = mutableListOf<Effect>()
        effects += Effect.CancelLongPress

        if (!current.longPressTriggered) {
            val resolvedGesture = if (activePointerCurrentX != null && activePointerCurrentY != null) {
                classifyGesture(
                    initialX = current.initialX,
                    initialY = current.initialY,
                    currentX = activePointerCurrentX,
                    currentY = activePointerCurrentY,
                    thresholdPx = thresholdPx,
                    thresholdShape = thresholdShape,
                )
            } else {
                current.lastGesture
            }
            effects += Effect.DispatchGesture(current.key, resolvedGesture)
        }
        effects += Effect.RestoreKeyLabel(current.key)

        if (newKey == Key.NotSelected) {
            activeTouch = null
            effects += Effect.ResetAllKeys
            return effects
        }

        activeTouch = ActiveTouch(
            key = newKey,
            pointerId = newPointerId,
            initialX = newX,
            initialY = newY,
        )
        effects += Effect.NotifyDown(newKey)
        effects += Effect.SetPressedKey(newKey)
        effects += Effect.BeginPreview(newKey)
        if (newKey in longPressRepeatableKeys) {
            effects += Effect.StartLongPress(newKey)
        }
        return effects
    }

    fun onPointerUp(
        pointerId: Int,
        x: Float,
        y: Float,
        thresholdPx: Float,
        thresholdShape: FlickThresholdShape,
    ): List<Effect> {
        val current = activeTouch ?: return emptyList()
        if (current.pointerId != pointerId) {
            return emptyList()
        }
        return finishActiveTouch(current, x, y, thresholdPx, thresholdShape, resetAllKeys = false)
    }

    fun onUp(
        pointerId: Int,
        x: Float,
        y: Float,
        thresholdPx: Float,
        thresholdShape: FlickThresholdShape,
    ): List<Effect> {
        val current = activeTouch
        if (current == null) {
            return listOf(Effect.CancelLongPress, Effect.ResetAllKeys)
        }
        if (current.pointerId != pointerId) {
            // 最後の指が離れたのに別の pointerId だった場合も安全にクリーンアップする
            activeTouch = null
            return listOf(Effect.CancelLongPress, Effect.ResetAllKeys, Effect.RestoreKeyLabel(current.key))
        }
        return finishActiveTouch(current, x, y, thresholdPx, thresholdShape, resetAllKeys = true)
    }

    fun markLongPressTriggered(): Key? {
        val current = activeTouch ?: return null
        if (current.key !in longPressRepeatableKeys) return null
        activeTouch = current.copy(longPressTriggered = true)
        return current.key
    }

    fun cancel(reason: KeyTouchCancelReason): List<Effect> {
        val previous = activeTouch
        activeTouch = null
        val effects = mutableListOf<Effect>(
            Effect.CancelLongPress,
            Effect.ResetAllKeys,
        )
        if (previous != null && previous.key != Key.NotSelected) {
            effects += Effect.RestoreKeyLabel(previous.key)
            effects += Effect.CancelTouch(previous.key, reason)
        }
        return effects
    }

    private fun finishActiveTouch(
        current: ActiveTouch,
        x: Float,
        y: Float,
        thresholdPx: Float,
        thresholdShape: FlickThresholdShape,
        resetAllKeys: Boolean,
    ): List<Effect> {
        activeTouch = null
        val effects = mutableListOf<Effect>(Effect.CancelLongPress)
        if (!current.longPressTriggered) {
            val gesture = classifyGesture(
                initialX = current.initialX,
                initialY = current.initialY,
                currentX = x,
                currentY = y,
                thresholdPx = thresholdPx,
                thresholdShape = thresholdShape,
            )
            effects += Effect.DispatchGesture(current.key, gesture)
        } else {
            effects += Effect.CancelTouch(current.key, KeyTouchCancelReason.ActionCancel)
        }
        if (resetAllKeys) {
            effects += Effect.ResetAllKeys
        }
        effects += Effect.RestoreKeyLabel(current.key)
        return effects
    }

    companion object {
        val DEFAULT_LONG_PRESS_KEYS: Set<Key> = setOf(
            Key.SideKeyDelete,
            Key.SideKeyCursorLeft,
            Key.SideKeyCursorRight,
        )

        fun classifyGesture(
            initialX: Float,
            initialY: Float,
            currentX: Float,
            currentY: Float,
            thresholdPx: Float,
            thresholdShape: FlickThresholdShape,
        ): GestureType {
            return when (
                FlickGestureMath.cardinalDirection(
                    deltaX = currentX - initialX,
                    deltaY = currentY - initialY,
                    thresholdPx = thresholdPx,
                    thresholdShape = thresholdShape,
                )
            ) {
                CoreFlickDirection.Tap -> GestureType.Tap
                CoreFlickDirection.Left -> GestureType.FlickLeft
                CoreFlickDirection.Top -> GestureType.FlickTop
                CoreFlickDirection.Right -> GestureType.FlickRight
                CoreFlickDirection.Bottom -> GestureType.FlickBottom
            }
        }
    }
}
