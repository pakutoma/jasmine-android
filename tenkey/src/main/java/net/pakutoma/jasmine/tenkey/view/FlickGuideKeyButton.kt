package net.pakutoma.jasmine.tenkey.view

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import androidx.appcompat.widget.AppCompatButton
import androidx.core.graphics.ColorUtils
import net.pakutoma.jasmine.core.domain.extensions.KEY_JAPANESE_SIZE
import net.pakutoma.jasmine.core.domain.key.KeyInfo
import java.util.Locale

/**
 * 12 キー 1 セル分のフリックガイド表示モデル。
 */
data class FlickGuideModel(
    val center: String,
    val left: String? = null,
    val top: String? = null,
    val right: String? = null,
    val bottom: String? = null,
) {
    fun uppercased(): FlickGuideModel = copy(
        center = center.uppercase(Locale.ROOT),
        left = left?.uppercase(Locale.ROOT),
        top = top?.uppercase(Locale.ROOT),
        right = right?.uppercase(Locale.ROOT),
        bottom = bottom?.uppercase(Locale.ROOT),
    )
}

fun KeyInfo.KeyTapFlickInfo.toFlickGuideModel(): FlickGuideModel = FlickGuideModel(
    center = tap?.toString().orEmpty(),
    left = flickLeft?.toString(),
    top = flickTop?.toString(),
    right = flickRight?.toString(),
    bottom = flickBottom?.toString(),
)

/**
 * 中央メイン文字サイズを縮小せず、上下左右の 4 方向ガイドを周囲へ独立配置するための
 * 純粋幾何計算ロジック（ホスト単体テスト対象）。
 */
object FlickGuideLayout {

    data class Point(val x: Float, val y: Float)

    data class Spec(
        val mainTextSizePx: Float,
        val guideTextSizePx: Float,
        val center: Point,
        val top: Point,
        val bottom: Point,
        val left: Point,
        val right: Point,
    )

    const val DEFAULT_GUIDE_TEXT_SIZE_SP: Float = 9f
    const val MAX_GUIDE_HEIGHT_RATIO: Float = 0.22f
    const val MIN_GUIDE_TEXT_SIZE_PX: Float = 6f
    const val GUIDE_ALPHA: Int = 0xA6

    fun compute(
        widthPx: Float,
        heightPx: Float,
        mainTextSizePx: Float,
        desiredGuideTextSizePx: Float,
        edgePaddingPx: Float,
    ): Spec {
        val safeWidth = widthPx.coerceAtLeast(1f)
        val safeHeight = heightPx.coerceAtLeast(1f)
        val maxGuideByHeight = (safeHeight * MAX_GUIDE_HEIGHT_RATIO).coerceAtLeast(MIN_GUIDE_TEXT_SIZE_PX)
        var guideSizePx = desiredGuideTextSizePx
            .coerceAtMost(maxGuideByHeight)
            .coerceAtLeast(MIN_GUIDE_TEXT_SIZE_PX)
        var effectiveMainSizePx = mainTextSizePx.coerceAtLeast(1f)

        // 大きい fontScale 等で主ラベルとガイドが重なる場合のみ、
        // まずガイドを縮小し、それでも収まらない極端な場合のみ主ラベルを縮小して重なりを防ぐ。
        val minBound = minOf(safeWidth, safeHeight)
        val availableSideForGuide = (minBound - effectiveMainSizePx) * 0.5f - edgePaddingPx
        if (availableSideForGuide < guideSizePx) {
            guideSizePx = availableSideForGuide.coerceAtLeast(MIN_GUIDE_TEXT_SIZE_PX)
            val maxMainWithoutOverlap = (minBound - 2f * (edgePaddingPx + guideSizePx))
                .coerceAtLeast(guideSizePx)
            if (effectiveMainSizePx > maxMainWithoutOverlap) {
                effectiveMainSizePx = maxMainWithoutOverlap
            }
        }

        val centerX = safeWidth * 0.5f
        val centerY = safeHeight * 0.5f

        // 上下左右ガイドはいずれもセル端〜ガイドとガイド〜中央文字の余白が均等になる位置へ配置する
        val minVerticalInset = (edgePaddingPx + guideSizePx * 0.5f)
            .coerceAtMost(safeHeight * 0.25f)
        val maxVerticalInset = (centerY - effectiveMainSizePx * 0.5f - guideSizePx * 0.5f)
            .coerceAtLeast(minVerticalInset)
        val verticalInset = ((safeHeight - effectiveMainSizePx) * 0.25f)
            .coerceIn(minVerticalInset, maxVerticalInset)

        val minHorizontalInset = (edgePaddingPx + guideSizePx * 0.5f)
            .coerceAtMost(safeWidth * 0.25f)
        val maxHorizontalInset = (centerX - effectiveMainSizePx * 0.5f - guideSizePx * 0.5f)
            .coerceAtLeast(minHorizontalInset)
        val horizontalInset = ((safeWidth - effectiveMainSizePx) * 0.25f)
            .coerceIn(minHorizontalInset, maxHorizontalInset)

        return Spec(
            mainTextSizePx = effectiveMainSizePx,
            guideTextSizePx = guideSizePx,
            center = Point(centerX, centerY),
            top = Point(centerX, verticalInset),
            bottom = Point(centerX, safeHeight - verticalInset),
            left = Point(horizontalInset, centerY),
            right = Point(safeWidth - horizontalInset, centerY),
        )
    }
}

/**
 * フリックガイド ON 時も中央のメイン文字サイズを OFF 時と同等に維持し、
 * 上下左右の 4 方向ガイド文字を独立描画する 12 キー専用ボタン。
 */
class FlickGuideKeyButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = androidx.appcompat.R.attr.buttonStyle,
) : AppCompatButton(context, attrs, defStyleAttr) {

    var flickGuideModel: FlickGuideModel? = null
        private set

    var isFlickGuideActive: Boolean = false
        private set

    var mainTextSizeSp: Float = KEY_JAPANESE_SIZE
        private set

    private val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    fun setFlickGuide(
        model: FlickGuideModel,
        mainTextSizeSp: Float = KEY_JAPANESE_SIZE,
    ) {
        this.flickGuideModel = model
        this.isFlickGuideActive = true
        this.mainTextSizeSp = mainTextSizeSp
        setTextSize(TypedValue.COMPLEX_UNIT_SP, mainTextSizeSp)
        if (text.toString() != model.center) {
            text = model.center
        }
        invalidate()
    }

    fun clearFlickGuide() {
        val wasActive = isFlickGuideActive
        flickGuideModel = null
        isFlickGuideActive = false
        if (wasActive) {
            invalidate()
        }
    }

    override fun setTextColor(color: Int) {
        super.setTextColor(color)
        if (isFlickGuideActive) {
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val model = flickGuideModel
        if (!isFlickGuideActive || model == null) {
            super.onDraw(canvas)
            return
        }

        val metrics = resources.displayMetrics
        val mainTextSizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            mainTextSizeSp,
            metrics,
        )
        val desiredGuideTextSizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            FlickGuideLayout.DEFAULT_GUIDE_TEXT_SIZE_SP,
            metrics,
        )
        val edgePaddingPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            2.5f,
            metrics,
        )

        val spec = FlickGuideLayout.compute(
            widthPx = width.toFloat(),
            heightPx = height.toFloat(),
            mainTextSizePx = mainTextSizePx,
            desiredGuideTextSizePx = desiredGuideTextSizePx,
            edgePaddingPx = edgePaddingPx,
        )

        val baseColor = currentTextColor
        mainPaint.typeface = typeface
        mainPaint.color = baseColor
        mainPaint.textSize = spec.mainTextSizePx

        guidePaint.typeface = typeface
        guidePaint.color = ColorUtils.setAlphaComponent(baseColor, FlickGuideLayout.GUIDE_ALPHA)
        guidePaint.textSize = spec.guideTextSizePx

        if (model.center.isNotEmpty()) {
            drawCenteredText(canvas, model.center, spec.center.x, spec.center.y, mainPaint)
        }
        model.top?.takeIf { it.isNotEmpty() }?.let {
            drawCenteredText(canvas, it, spec.top.x, spec.top.y, guidePaint)
        }
        model.bottom?.takeIf { it.isNotEmpty() }?.let {
            drawCenteredText(canvas, it, spec.bottom.x, spec.bottom.y, guidePaint)
        }
        model.left?.takeIf { it.isNotEmpty() }?.let {
            drawCenteredText(canvas, it, spec.left.x, spec.left.y, guidePaint)
        }
        model.right?.takeIf { it.isNotEmpty() }?.let {
            drawCenteredText(canvas, it, spec.right.x, spec.right.y, guidePaint)
        }
    }

    private fun drawCenteredText(
        canvas: Canvas,
        label: String,
        cx: Float,
        cy: Float,
        paint: Paint,
    ) {
        val fm = paint.fontMetrics
        val baselineY = cy - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(label, cx, baselineY, paint)
    }
}
