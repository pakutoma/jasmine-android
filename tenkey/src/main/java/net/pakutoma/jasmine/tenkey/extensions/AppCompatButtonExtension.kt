package net.pakutoma.jasmine.tenkey.extensions

import android.view.Gravity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import net.pakutoma.jasmine.core.domain.extensions.KEY_JAPANESE_SIZE
import net.pakutoma.jasmine.core.domain.extensions.getSpannableStringForKigouButtonEnglish
import net.pakutoma.jasmine.core.domain.extensions.getSpannableStringForKigouButtonJapanese
import net.pakutoma.jasmine.tenkey.R

private fun AppCompatButton.prepareLabelLayout(maxLabelLines: Int) {
    isSingleLine = false
    setHorizontallyScrolling(false)
    maxLines = maxLabelLines
    gravity = Gravity.CENTER
    setLineSpacing(0f, 1f)
}

fun AppCompatButton.setTenKeyTextJapanese(
    keyId: Int,
    delta: Int = 0,
    textColor: Int? = null,
) {
    prepareLabelLayout(if (keyId == R.id.key_12) 3 else 1)
    textSize = KEY_JAPANESE_SIZE + delta
    setTextColor(
        textColor ?: ContextCompat.getColor(
            context,
            net.pakutoma.jasmine.core.R.color.keyboard_icon_color
        )
    )
    text = when (keyId) {
        R.id.key_1 -> context.getString(net.pakutoma.jasmine.core.R.string.string_あ)
        R.id.key_2 -> context.getString(net.pakutoma.jasmine.core.R.string.string_か)
        R.id.key_3 -> context.getString(net.pakutoma.jasmine.core.R.string.string_さ)
        R.id.key_4 -> context.getString(net.pakutoma.jasmine.core.R.string.string_た)
        R.id.key_5 -> context.getString(net.pakutoma.jasmine.core.R.string.string_な)
        R.id.key_6 -> context.getString(net.pakutoma.jasmine.core.R.string.string_は)
        R.id.key_7 -> context.getString(net.pakutoma.jasmine.core.R.string.string_ま)
        R.id.key_8 -> context.getString(net.pakutoma.jasmine.core.R.string.string_や)
        R.id.key_9 -> context.getString(net.pakutoma.jasmine.core.R.string.string_ら)
        R.id.key_11 -> context.getString(net.pakutoma.jasmine.core.R.string.string_わ)
        R.id.key_12 -> getSpannableStringForKigouButtonJapanese()
        else -> ""
    }
}

fun AppCompatButton.setTenKeyTextWhenTapJapanese(
    keyId: Int
) {
    prepareLabelLayout(1)
    when (keyId) {
        R.id.key_1 -> this.text = "あ"
        R.id.key_2 -> this.text = "か"
        R.id.key_3 -> this.text = "さ"
        R.id.key_4 -> this.text = "た"
        R.id.key_5 -> this.text = "な"
        R.id.key_6 -> this.text = "は"
        R.id.key_7 -> this.text = "ま"
        R.id.key_8 -> this.text = "や"
        R.id.key_9 -> this.text = "ら"
        R.id.key_11 -> this.text = "わ"
        R.id.key_12 -> this.text = "、"
    }
}

fun AppCompatButton.setTenKeyTextWhenTapEnglish(
    keyId: Int
) {
    prepareLabelLayout(if (keyId == R.id.key_12) 3 else 1)
    when (keyId) {
        R.id.key_1 -> this.text = "@"
        R.id.key_2 -> this.text = "a"
        R.id.key_3 -> this.text = "d"
        R.id.key_4 -> this.text = "g"
        R.id.key_5 -> this.text = "j"
        R.id.key_6 -> this.text = "m"
        R.id.key_7 -> this.text = "p"
        R.id.key_8 -> this.text = "t"
        R.id.key_9 -> this.text = "w"
        R.id.key_11 -> this.text = "\'"
        R.id.key_12 -> {
            this.text = getSpannableStringForKigouButtonEnglish()
        }
    }
}

fun AppCompatButton.setTenKeyTextWhenTapNumber(
    keyId: Int
) {
    when (keyId) {
        R.id.key_1 -> this.text = "1"
        R.id.key_2 -> this.text = "2"
        R.id.key_3 -> this.text = "3"
        R.id.key_4 -> this.text = "4"
        R.id.key_5 -> this.text = "5"
        R.id.key_6 -> this.text = "6"
        R.id.key_7 -> this.text = "7"
        R.id.key_8 -> this.text = "8"
        R.id.key_9 -> this.text = "9"
        R.id.key_11 -> this.text = "0"
        R.id.key_12 -> this.text = "#"
    }
}
