package net.pakutoma.jasmine.ime_service

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

/**
 * IME 再レイアウト中に MotionEvent のローカル座標世代がずれた場合でも、
 * 画面座標ベースでキーボード View へタッチをフォールバック配送するルートレイアウト。
 */
class KeyboardTouchFallbackFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private var fallbackTouchTarget: View? = null
    private val rootLocationOnScreen = IntArray(2)
    private val targetLocationOnScreen = IntArray(2)
    private var fallbackTargetScreenX = 0
    private var fallbackTargetScreenY = 0
    private var lastStableTarget: View? = null
    private var lastStableTargetScreenX = 0
    private var lastStableTargetScreenY = 0
    private var lastStableTargetWidth = 0
    private var lastStableTargetHeight = 0

    var fallbackTouchTargetProvider: (() -> View?)? = null

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        fallbackTouchTarget?.let { target ->
            return dispatchToFallbackTarget(target, ev)
        }

        val target = fallbackTouchTargetProvider?.invoke()
            ?.takeIf { it.isAttachedToWindow && it.isShown && it.width > 0 && it.height > 0 }
        target?.getLocationOnScreen(targetLocationOnScreen)
        val currentTargetScreenX = targetLocationOnScreen[0]
        val currentTargetScreenY = targetLocationOnScreen[1]
        val screenX = ev.rawX
        val screenY = ev.rawY
        getLocationOnScreen(rootLocationOnScreen)
        val eventRootScreenX = ev.rawX - ev.x
        val eventRootScreenY = ev.rawY - ev.y
        val isRootCoordinateGenerationStale =
            kotlin.math.abs(eventRootScreenX - rootLocationOnScreen[0]) > 0.5f ||
                kotlin.math.abs(eventRootScreenY - rootLocationOnScreen[1]) > 0.5f
        val isInsideCurrentTarget = target != null &&
            isInside(
                x = screenX,
                y = screenY,
                left = currentTargetScreenX,
                top = currentTargetScreenY,
                width = target.width,
                height = target.height
            )
        val isInsideStableTarget = target != null &&
            lastStableTarget === target &&
            isInside(
                x = screenX,
                y = screenY,
                left = lastStableTargetScreenX,
                top = lastStableTargetScreenY,
                width = lastStableTargetWidth,
                height = lastStableTargetHeight
            )

        if (ev.actionMasked == MotionEvent.ACTION_DOWN &&
            target != null &&
            isRootCoordinateGenerationStale &&
            (isInsideCurrentTarget || isInsideStableTarget)
        ) {
            fallbackTouchTarget = target
            fallbackTargetScreenX =
                if (isInsideCurrentTarget) currentTargetScreenX else lastStableTargetScreenX
            fallbackTargetScreenY =
                if (isInsideCurrentTarget) currentTargetScreenY else lastStableTargetScreenY
            return dispatchToFallbackTarget(target, ev)
        }

        val handledNormally = super.dispatchTouchEvent(ev)
        if (handledNormally) {
            if (target != null && isInsideCurrentTarget) {
                rememberStableTarget(
                    target = target,
                    screenX = currentTargetScreenX,
                    screenY = currentTargetScreenY
                )
            }
            return true
        }
        if (ev.actionMasked != MotionEvent.ACTION_DOWN || target == null) {
            return false
        }

        if (!isInsideStableTarget && !isInsideCurrentTarget) {
            return false
        }

        fallbackTouchTarget = target
        fallbackTargetScreenX =
            if (isInsideStableTarget) lastStableTargetScreenX else currentTargetScreenX
        fallbackTargetScreenY =
            if (isInsideStableTarget) lastStableTargetScreenY else currentTargetScreenY
        return dispatchToFallbackTarget(target, ev)
    }

    private fun dispatchToFallbackTarget(target: View, source: MotionEvent): Boolean {
        if (!target.isAttachedToWindow) {
            clearFallbackTarget()
            return true
        }

        val transformed = MotionEvent.obtain(source)
        transformed.offsetLocation(
            source.rawX - source.x - fallbackTargetScreenX,
            source.rawY - source.y - fallbackTargetScreenY
        )
        val handled = try {
            target.dispatchTouchEvent(transformed)
        } finally {
            transformed.recycle()
        }

        if ((!handled && source.actionMasked == MotionEvent.ACTION_DOWN) ||
            source.actionMasked == MotionEvent.ACTION_UP ||
            source.actionMasked == MotionEvent.ACTION_CANCEL
        ) {
            clearFallbackTarget()
        }
        return handled
    }

    private fun rememberStableTarget(target: View, screenX: Int, screenY: Int) {
        lastStableTarget = target
        lastStableTargetScreenX = screenX
        lastStableTargetScreenY = screenY
        lastStableTargetWidth = target.width
        lastStableTargetHeight = target.height
    }

    private fun isInside(
        x: Float,
        y: Float,
        left: Int,
        top: Int,
        width: Int,
        height: Int
    ): Boolean =
        x >= left &&
            x < left + width &&
            y >= top &&
            y < top + height

    private fun clearFallbackTarget() {
        fallbackTouchTarget = null
        fallbackTargetScreenX = 0
        fallbackTargetScreenY = 0
    }
}
