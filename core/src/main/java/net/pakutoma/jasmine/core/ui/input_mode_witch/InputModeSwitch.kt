package net.pakutoma.jasmine.core.ui.input_mode_witch

import android.content.Context
import android.graphics.Typeface
import android.os.LocaleList
import android.util.AttributeSet
import android.view.Gravity
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatButton
import net.pakutoma.jasmine.core.R
import net.pakutoma.jasmine.core.domain.state.InputMode
import net.pakutoma.jasmine.core.domain.state.TwoStateNumberReturnTarget

class InputModeSwitch(context: Context, attrs: AttributeSet) :
    AppCompatButton(context, attrs) {

    private var currentInputMode: InputMode = InputMode.ModeJapanese
    private var systemTextLabel: String? = null

    init {
        gravity = Gravity.CENTER
        includeFontPadding = false
        isAllCaps = false
    }

    fun useSystemTextLabel(label: String) {
        systemTextLabel = label
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
            textLocales = LocaleList.forLanguageTags("ja-JP")
        }
        text = label
        setCompoundDrawables(null, null, null, null)
    }

    fun setInputMode(inputMode: InputMode) {
        setInputMode(inputMode, useThreeStateKeyboard = true)
    }

    fun setInputMode(
        inputMode: InputMode,
        useThreeStateKeyboard: Boolean,
        twoStateNumberReturnTarget: TwoStateNumberReturnTarget = TwoStateNumberReturnTarget.Japanese
    ) {
        currentInputMode = inputMode
        systemTextLabel?.let {
            text = it
            setCompoundDrawables(null, null, null, null)
            return
        }
        val resId = resolveInputModeSwitchIconResId(
            inputMode = inputMode,
            useThreeStateKeyboard = useThreeStateKeyboard,
            twoStateNumberReturnTarget = twoStateNumberReturnTarget
        )
        val drawable = AppCompatResources.getDrawable(context, resId)
        text = ""
        setCompoundDrawablesWithIntrinsicBounds(null, drawable, null, null)
    }
}

fun resolveInputModeSwitchIconResId(
    inputMode: InputMode,
    useThreeStateKeyboard: Boolean,
    twoStateNumberReturnTarget: TwoStateNumberReturnTarget = TwoStateNumberReturnTarget.Japanese
): Int {
    return if (useThreeStateKeyboard) {
        when (inputMode) {
            InputMode.ModeJapanese -> R.drawable.input_mode_japanese_select
            InputMode.ModeEnglish -> R.drawable.input_mode_english_select
            InputMode.ModeNumber -> R.drawable.input_mode_number_select
        }
    } else {
        when (inputMode) {
            InputMode.ModeJapanese -> R.drawable.language_japanese_kana_left_bold_24px
            InputMode.ModeEnglish -> R.drawable.language_japanese_kana_right_bold_24px
            InputMode.ModeNumber -> when (twoStateNumberReturnTarget) {
                TwoStateNumberReturnTarget.Japanese -> R.drawable.input_mode_japanese_select_custom
                TwoStateNumberReturnTarget.English -> R.drawable.input_mode_english_custom
            }
        }
    }
}
