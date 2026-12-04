package net.pakutoma.jasmine.tenkey.number_panel

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalette
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.core.domain.touch.KeyRepeatController
import java.util.Locale

/**
 * Jasmine 専用の 123 数字・記号パネル View（2 ページ × 4 段）。
 *
 * - [JasmineThemePalette] による統一テーマに対応。
 * - 削除キーは共通 [KeyRepeatController] による長押し連続削除に対応。
 * - 各キー単位で独立したマルチタッチ・指外れキャンセルを備え、縦横比に自動追従する。
 */
@SuppressLint("ClickableViewAccessibility")
class NumberSymbolPanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onKeyDownFeedback() {}
        fun onCharacterInput(char: Char)
        fun onDelete()
        fun onDeleteRepeat(isFirstTrigger: Boolean) {
            onDelete()
        }
        fun onDeleteRepeatEnd() {}
        fun onSpace()
        fun onEnter()
        fun onReturnToTenKey()
    }

    private data class BoundKeyView(
        val spec: NumberSymbolPanelSpec.KeySpec,
        val view: View,
    )

    private val deleteKeyRepeatController = KeyRepeatController(
        defaultInitialDelayMs = ViewConfiguration.getLongPressTimeout().toLong(),
    )

    private var currentPage: NumberSymbolPanelSpec.Page = NumberSymbolPanelSpec.Page.Number
    private var currentPalette: JasmineThemePalette = JasmineThemePalettePolicy.DARK
    private var listener: Listener? = null
    private var customEnterDrawable: Drawable? = null

    private val boundKeys = mutableListOf<BoundKeyView>()
    private var enterImageView: AppCompatImageView? = null
    private var deleteKeyView: View? = null

    private val spaceDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(context, net.pakutoma.jasmine.core.R.drawable.baseline_space_bar_24)
    }
    private val deleteDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(context, net.pakutoma.jasmine.core.R.drawable.baseline_backspace_24)
    }
    private val defaultEnterDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(context, net.pakutoma.jasmine.core.R.drawable.baseline_keyboard_return_24)
    }

    val page: NumberSymbolPanelSpec.Page
        get() = currentPage

    init {
        orientation = VERTICAL
        isMotionEventSplittingEnabled = true
        rebuildRows()
        applyPalette(currentPalette)
    }

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun setEnterDrawable(drawable: Drawable?) {
        customEnterDrawable = drawable
        enterImageView?.setImageDrawable(drawable ?: defaultEnterDrawable)
    }

    fun resetToFirstPage() {
        if (currentPage != NumberSymbolPanelSpec.Page.Number) {
            currentPage = NumberSymbolPanelSpec.Page.Number
            rebuildRows()
            applyPalette(currentPalette)
        }
    }

    fun togglePage() {
        cancelDeleteRepeat()
        currentPage = when (currentPage) {
            NumberSymbolPanelSpec.Page.Number -> NumberSymbolPanelSpec.Page.Symbol
            NumberSymbolPanelSpec.Page.Symbol -> NumberSymbolPanelSpec.Page.Number
        }
        rebuildRows()
        applyPalette(currentPalette)
    }

    fun applyPalette(palette: JasmineThemePalette) {
        currentPalette = palette

        setBackgroundColor(palette.keyboardBackgroundColor)

        val normalTint = ColorStateList.valueOf(palette.normalKeyTextColor)
        val specialTint = ColorStateList.valueOf(palette.specialKeyTextColor)

        boundKeys.forEach { (spec, view) ->
            val isNormal = spec is NumberSymbolPanelSpec.KeySpec.CharKey ||
                spec is NumberSymbolPanelSpec.KeySpec.SpaceKey
            val normalBg = if (isNormal) palette.normalKeyColor else palette.specialKeyColor
            val pressedBg = if (isNormal) palette.normalKeyPressedColor else palette.specialKeyPressedColor
            val tint = if (isNormal) normalTint else specialTint

            view.background = createFlatKeyDrawable(
                normalColor = normalBg,
                pressedColor = pressedBg,
                borderColor = palette.borderColor,
            )
            when (view) {
                is AppCompatTextView -> view.setTextColor(tint)
                is AppCompatImageView -> ImageViewCompat.setImageTintList(view, tint)
            }
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView == this && visibility != View.VISIBLE) {
            cancelAllTransientState()
        }
    }

    override fun onDetachedFromWindow() {
        cancelAllTransientState()
        super.onDetachedFromWindow()
    }

    fun cancelAllTransientState() {
        cancelDeleteRepeat()
        boundKeys.forEach { it.view.isPressed = false }
    }

    private fun cancelDeleteRepeat(): Boolean {
        deleteKeyView?.isPressed = false
        return deleteKeyRepeatController.cancel()
    }

    private fun rebuildRows() {
        cancelDeleteRepeat()
        removeAllViews()
        boundKeys.clear()
        enterImageView = null
        deleteKeyView = null

        val rows = NumberSymbolPanelSpec.rowsFor(currentPage)
        rows.forEach { rowSpecs ->
            val rowLayout = LinearLayout(context).apply {
                orientation = HORIZONTAL
                weightSum = NumberSymbolPanelSpec.ROW_WEIGHT_SUM
                isMotionEventSplittingEnabled = true
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            }
            rowSpecs.forEach { spec ->
                val keyView = createKeyView(spec)
                val params = LayoutParams(0, LayoutParams.MATCH_PARENT, spec.weight)
                rowLayout.addView(keyView, params)
                boundKeys += BoundKeyView(spec, keyView)
            }
            addView(rowLayout)
        }
    }

    private fun createKeyView(spec: NumberSymbolPanelSpec.KeySpec): View {
        return when (spec) {
            is NumberSymbolPanelSpec.KeySpec.CharKey -> {
                createTextKeyView(
                    label = spec.char.toString(),
                    textSizeSp = 18f,
                    isMedium = false,
                ).also { view ->
                    view.contentDescription = spec.char.toString()
                    bindSimpleKeyTouch(view) { listener?.onCharacterInput(spec.char) }
                }
            }

            is NumberSymbolPanelSpec.KeySpec.PageToggleKey -> {
                createTextKeyView(
                    label = spec.label,
                    textSizeSp = 14f,
                    isMedium = true,
                ).also { view ->
                    view.contentDescription = spec.label
                    bindSimpleKeyTouch(view) { togglePage() }
                }
            }

            is NumberSymbolPanelSpec.KeySpec.ReturnToTenKey -> {
                createTextKeyView(
                    label = spec.label,
                    textSizeSp = 16f,
                    isMedium = true,
                ).also { view ->
                    view.contentDescription = spec.label
                    bindSimpleKeyTouch(view) { listener?.onReturnToTenKey() }
                }
            }

            is NumberSymbolPanelSpec.KeySpec.SpaceKey -> {
                createIconKeyView(spaceDrawable, "space").also { view ->
                    bindSimpleKeyTouch(view) { listener?.onSpace() }
                }
            }

            is NumberSymbolPanelSpec.KeySpec.EnterKey -> {
                createIconKeyView(customEnterDrawable ?: defaultEnterDrawable, "enter").also { view ->
                    enterImageView = view
                    bindSimpleKeyTouch(view) { listener?.onEnter() }
                }
            }

            is NumberSymbolPanelSpec.KeySpec.DeleteKey -> {
                createIconKeyView(deleteDrawable, "delete").also { view ->
                    deleteKeyView = view
                    bindRepeatableDeleteTouch(view)
                }
            }
        }
    }

    private fun createTextKeyView(
        label: String,
        textSizeSp: Float,
        isMedium: Boolean,
    ): AppCompatTextView {
        return AppCompatTextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            includeFontPadding = false
            isAllCaps = false
            isFocusable = false
            isClickable = true
            textLocale = Locale.JAPAN
            setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
            typeface = if (isMedium) {
                Typeface.create("sans-serif-medium", Typeface.NORMAL)
            } else {
                Typeface.DEFAULT
            }
        }
    }

    private fun createIconKeyView(
        drawable: Drawable?,
        description: String,
    ): AppCompatImageView {
        return AppCompatImageView(context).apply {
            setImageDrawable(drawable)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = description
            isFocusable = false
            isClickable = true
            val padPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                12f,
                resources.displayMetrics,
            ).toInt()
            setPadding(padPx, padPx, padPx, padPx)
        }
    }

    private fun bindSimpleKeyTouch(view: View, onTrigger: () -> Unit) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    listener?.onKeyDownFeedback()
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (isOutsideBounds(v, event.x, event.y, touchSlop)) {
                        v.isPressed = false
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val shouldFire = v.isPressed && !isOutsideBounds(v, event.x, event.y, touchSlop)
                    v.isPressed = false
                    if (shouldFire) {
                        onTrigger()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    true
                }

                else -> false
            }
        }
    }

    private fun bindRepeatableDeleteTouch(view: View) {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    listener?.onKeyDownFeedback()
                    deleteKeyRepeatController.start(
                        onFirstLongPress = { listener?.onDeleteRepeat(true) },
                        onRepeat = { listener?.onDeleteRepeat(false) },
                        onRepeatEnd = { listener?.onDeleteRepeatEnd() },
                    )
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (isOutsideBounds(v, event.x, event.y, touchSlop)) {
                        deleteKeyRepeatController.cancel()
                        v.isPressed = false
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    val wasPressed = v.isPressed
                    val triggeredLongPress = deleteKeyRepeatController.cancel()
                    v.isPressed = false
                    if (wasPressed && !triggeredLongPress) {
                        listener?.onDelete()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    deleteKeyRepeatController.cancel()
                    v.isPressed = false
                    true
                }

                else -> false
            }
        }
    }

    private fun isOutsideBounds(view: View, x: Float, y: Float, slop: Float): Boolean {
        return x < -slop || x > view.width + slop || y < -slop || y > view.height + slop
    }

    private fun createFlatKeyDrawable(
        normalColor: Int,
        pressedColor: Int,
        borderColor: Int,
    ): Drawable {
        fun shape(color: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(color)
            setStroke(1, borderColor)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(pressedColor))
            addState(intArrayOf(), shape(normalColor))
        }
    }
}
