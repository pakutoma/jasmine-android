package net.pakutoma.jasmine.tenkey.view

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatImageButton
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.setPadding
import androidx.core.widget.ImageViewCompat
import net.pakutoma.jasmine.core.domain.extensions.setBorder
import net.pakutoma.jasmine.core.domain.extensions.setDrawableSolidColor
import net.pakutoma.jasmine.core.domain.key.Key
import java.util.Locale

class SideKeySymbolModeContainerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    private val numberButton = createButton("number_mode")
    private val jasmineNumberLabel = createNumberLabel()
    private val symbolButton = createButton("symbol")
    private var useThreeStateKeyboard: Boolean = true
    private var jasmineNumberModeOnly: Boolean = false
    private var iconPadding: Int = 0

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        background = null
        isClickable = false
        isFocusable = false
        isPressed = false
        setDuplicateParentStateEnabled(false)
        setAddStatesFromChildren(false)
        clipToPadding = false
        clipChildren = false

        numberButton.setImageDrawable(
            AppCompatResources.getDrawable(
                context,
                net.pakutoma.jasmine.core.R.drawable.input_mode_number_select_custom
            )
        )
        symbolButton.setImageDrawable(
            AppCompatResources.getDrawable(context, net.pakutoma.jasmine.core.R.drawable.symbol)
        )

        addView(numberButton)
        addView(jasmineNumberLabel)
        addView(symbolButton)
        setUseThreeStateKeyboard(true)
    }

    private fun createNumberLabel(): AppCompatTextView {
        return AppCompatTextView(context).apply {
            id = View.generateViewId()
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 0f)
            background = AppCompatResources
                .getDrawable(context, net.pakutoma.jasmine.core.R.drawable.ten_keys_side_bg)
                .newIndependentDrawable()
            text = "123"
            gravity = Gravity.CENTER
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textLocale = Locale.JAPAN
            contentDescription = "number_mode"
            isClickable = false
            isFocusable = false
            isPressed = false
            setDuplicateParentStateEnabled(false)
            setTextColor(
                AppCompatResources.getColorStateList(
                    context,
                    net.pakutoma.jasmine.core.R.color.keyboard_icon_color
                )
            )
        }
    }

    private fun createButton(description: String): AppCompatImageButton {
        return AppCompatImageButton(context).apply {
            id = View.generateViewId()
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            background = AppCompatResources
                .getDrawable(context, net.pakutoma.jasmine.core.R.drawable.ten_keys_side_bg)
                .newIndependentDrawable()
            contentDescription = description
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            isClickable = false
            isFocusable = false
            isPressed = false
            setDuplicateParentStateEnabled(false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusable = View.NOT_FOCUSABLE
            }
            ImageViewCompat.setImageTintList(
                this,
                AppCompatResources.getColorStateList(
                    context,
                    net.pakutoma.jasmine.core.R.color.keyboard_icon_color
                )
            )
        }
    }

    private fun Drawable?.newIndependentDrawable(): Drawable? {
        val source = this ?: return null
        return source.constantState?.newDrawable()?.mutate() ?: source.mutate()
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(false)
    }

    override fun dispatchSetPressed(pressed: Boolean) {
        // Pressed state is controlled only by setPressedKey().
    }

    fun setUseThreeStateKeyboard(enabled: Boolean) {
        useThreeStateKeyboard = enabled
        numberButton.visibility = if (!jasmineNumberModeOnly && !enabled) VISIBLE else GONE
        jasmineNumberLabel.visibility = if (jasmineNumberModeOnly) VISIBLE else GONE
        symbolButton.visibility = if (jasmineNumberModeOnly) GONE else VISIBLE
        (numberButton.layoutParams as LayoutParams).apply {
            width = 0
            weight = if (!jasmineNumberModeOnly && !enabled) 1f else 0f
            numberButton.layoutParams = this
        }
        (jasmineNumberLabel.layoutParams as LayoutParams).apply {
            width = 0
            weight = if (jasmineNumberModeOnly) 1f else 0f
            jasmineNumberLabel.layoutParams = this
        }
        (symbolButton.layoutParams as LayoutParams).apply {
            width = 0
            weight = if (jasmineNumberModeOnly) 0f else 1f
            symbolButton.layoutParams = this
        }
        clearPressedKey()
        requestLayout()
        invalidate()
    }

    fun setJasmineNumberModeOnly(enabled: Boolean) {
        jasmineNumberModeOnly = enabled
        setUseThreeStateKeyboard(useThreeStateKeyboard)
    }

    fun setImages(numberDrawable: Drawable?, symbolDrawable: Drawable?) {
        numberButton.setImageDrawable(numberDrawable)
        symbolButton.setImageDrawable(symbolDrawable)
    }

    fun setSymbolImageDrawable(drawable: Drawable?) {
        symbolButton.setImageDrawable(drawable)
    }

    fun setNumberImageDrawable(drawable: Drawable?) {
        numberButton.setImageDrawable(drawable)
    }

    fun setKeyBackground(drawable: Drawable?) {
        numberButton.background = drawable.newIndependentDrawable()
        jasmineNumberLabel.background = drawable.newIndependentDrawable()
        symbolButton.background = drawable.newIndependentDrawable()
        clearPressedKey()
    }

    fun setKeyTint(tint: ColorStateList?) {
        ImageViewCompat.setImageTintList(numberButton, tint)
        ImageViewCompat.setImageTintList(symbolButton, tint)
        jasmineNumberLabel.setTextColor(tint)
    }

    fun setKeySolidColor(color: Int) {
        numberButton.setDrawableSolidColor(color)
        jasmineNumberLabel.setDrawableSolidColor(color)
        symbolButton.setDrawableSolidColor(color)
        clearPressedKey()
    }

    fun setKeyBorder(color: Int, width: Int) {
        numberButton.setBorder(color, width)
        jasmineNumberLabel.setBorder(color, width)
        symbolButton.setBorder(color, width)
        clearPressedKey()
    }

    fun setIconPadding(paddingSize: Int) {
        iconPadding = paddingSize
        numberButton.setPadding(iconPadding)
        symbolButton.setPadding(iconPadding)
    }

    fun setPressedKey(key: Key?) {
        isPressed = false
        numberButton.isPressed = (jasmineNumberModeOnly || !useThreeStateKeyboard) && key == Key.SideKeyNumberMode
        jasmineNumberLabel.isPressed = jasmineNumberModeOnly && key == Key.SideKeyNumberMode
        symbolButton.isPressed = key == Key.SideKeySymbol
    }

    fun clearPressedKey() {
        isPressed = false
        numberButton.isPressed = false
        jasmineNumberLabel.isPressed = false
        symbolButton.isPressed = false
    }
}
