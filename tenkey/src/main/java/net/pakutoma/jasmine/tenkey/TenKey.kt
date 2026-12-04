package net.pakutoma.jasmine.tenkey

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import timber.log.Timber
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatImageButton
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.view.setPadding
import androidx.core.widget.ImageViewCompat
import com.google.android.material.textview.MaterialTextView
import net.pakutoma.jasmine.core.domain.extensions.layoutXPosition
import net.pakutoma.jasmine.core.domain.extensions.layoutYPosition
import net.pakutoma.jasmine.core.domain.extensions.setBorder
import net.pakutoma.jasmine.core.domain.extensions.setDrawableSolidColor
import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.key.KeyInfo
import net.pakutoma.jasmine.core.domain.key.KeyMap
import net.pakutoma.jasmine.core.domain.key.KeyRect
import net.pakutoma.jasmine.core.domain.listener.FlickListener
import net.pakutoma.jasmine.core.domain.listener.KeyTouchCancelListener
import net.pakutoma.jasmine.core.domain.listener.KeyTouchCancelReason
import net.pakutoma.jasmine.core.domain.state.GestureType
import net.pakutoma.jasmine.core.domain.state.InputMode
import net.pakutoma.jasmine.core.domain.state.InputMode.ModeEnglish.next
import net.pakutoma.jasmine.core.domain.state.PressedKey
import net.pakutoma.jasmine.core.domain.state.TwoStateNumberReturnTarget
import net.pakutoma.jasmine.core.domain.state.toInputMode
import net.pakutoma.jasmine.core.domain.state.toTwoStateNumberReturnTargetOrNull
import net.pakutoma.jasmine.core.data.qwerty.CapsLockState
import net.pakutoma.jasmine.core.domain.flick.FlickDirection as CoreFlickDirection
import net.pakutoma.jasmine.core.domain.flick.FlickGestureMath
import net.pakutoma.jasmine.core.domain.flick.FlickTextPreviewEmitter
import net.pakutoma.jasmine.core.domain.flick.FlickTextPreviewListener
import net.pakutoma.jasmine.core.domain.flick.FlickTextSelection
import net.pakutoma.jasmine.core.domain.flick.FlickThresholdShape
import net.pakutoma.jasmine.core.ui.input_mode_witch.InputModeSwitch
import net.pakutoma.jasmine.tenkey.databinding.KeyboardLayoutBinding
import net.pakutoma.jasmine.tenkey.extensions.setTenKeyTextJapanese
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalette
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.core.domain.touch.KeyRepeatController
import net.pakutoma.jasmine.tenkey.extensions.setTenKeyTextWhenTapEnglish
import net.pakutoma.jasmine.tenkey.extensions.setTenKeyTextWhenTapJapanese
import net.pakutoma.jasmine.tenkey.extensions.setTenKeyTextWhenTapNumber
import net.pakutoma.jasmine.tenkey.touch.TenKeyTouchEngine
import net.pakutoma.jasmine.tenkey.view.FlickGuideKeyButton
import net.pakutoma.jasmine.tenkey.view.toFlickGuideModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@SuppressLint("ClickableViewAccessibility")
class TenKey(context: Context, attributeSet: AttributeSet) :
    ConstraintLayout(context, attributeSet), View.OnTouchListener {

    // ViewBinding for the main keyboard layout
    private val binding: KeyboardLayoutBinding

    // KeyMap to decide which character to send on tap/flick
    private var keyMap: KeyMap

    // Pure touch state machine & long-press repeat timer
    private val touchEngine = TenKeyTouchEngine()
    private val keyRepeatController = KeyRepeatController(
        defaultInitialDelayMs = ViewConfiguration.getLongPressTimeout().toLong(),
    )

    // External listeners
    private var flickListener: FlickListener? = null
    private var longPressRepeatListener: ((Key, Boolean) -> Unit)? = null
    private var longPressRepeatEndListener: ((Key) -> Unit)? = null
    private var keyTouchCancelListener: KeyTouchCancelListener? = null
    private var inputModeChangedListener: ((InputMode) -> Unit)? = null
    private var qwertyNumberModeRequestedListener: (() -> Unit)? = null
    private var attachedToWindowListener: (() -> Unit)? = null
    private val flickTextPreviewEmitter = FlickTextPreviewEmitter()

    private var flickSensitivity: Int = 100
    private var flickThresholdPx: Float = resolveFlickThresholdPx(flickSensitivity)
    private var flickThresholdShape: FlickThresholdShape = FlickThresholdShape.Radial

    private var useThreeStateKeyboard = true
    private var useQwertyNumberWhenThreeStateOff = false
    private var isNumberOnlyLocked = false
    private var twoStateNumberReturnTarget: TwoStateNumberReturnTarget =
        TwoStateNumberReturnTarget.Japanese

    /** ← REPLACED AtomicReference with StateFlow **/
    private val _currentInputMode = MutableStateFlow<InputMode>(InputMode.ModeJapanese)
    val currentInputMode: StateFlow<InputMode> = _currentInputMode

    private var isJapaneseFlickGuideEnabled: Boolean = false
    private var isEnglishFlickGuideEnabled: Boolean = false
    private var isNumberFlickGuideEnabled: Boolean = false
    private var englishCapsLockState = CapsLockState()
    private var lastEnglishShiftTapTime = 0L

    private val cachedShiftDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(context, net.pakutoma.jasmine.core.R.drawable.shift_24px)
    }

    private val cachedShiftFillDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(context, net.pakutoma.jasmine.core.R.drawable.shift_fill_24px)
    }

    private val cachedCapsLockDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(context, net.pakutoma.jasmine.core.R.drawable.caps_lock)
    }

    private val cachedArrowRightDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.baseline_arrow_right_24
        )
    }

    private val cachedArrowLeftDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.baseline_arrow_left_24
        )
    }

    private val cachedSymbolDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.symbol
        )
    }

    private val cachedUndoDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.undo_24px
        )
    }

    private val cachedBackSpaceDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.baseline_backspace_24
        )
    }

    private val cachedSpaceDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.baseline_space_bar_24
        )
    }

    private val cachedNumberSmallDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.number_small
        )
    }

    private val cachedNumberSmallFlickGuideDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.number_small_flick_guide
        )
    }

    private val cachedKanaDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(context, net.pakutoma.jasmine.core.R.drawable.kana_small)
    }

    private val cachedOpenBracketDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context,
            net.pakutoma.jasmine.core.R.drawable.open_bracket
        )
    }

    private val cachedEnglishDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            context, net.pakutoma.jasmine.core.R.drawable.english_small
        )
    }


    // Map each Key enum to its corresponding View (Button/ImageButton/Switch)
    private var listKeys: Map<Key, Any>

    private var currentPalette: JasmineThemePalette? = null

    /** ← NEW: scope tied to this view; cancel it on detach **/
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    init {
        // Inflate the keyboard layout with ViewBinding (root is <merge>, so attachToParent = true)
        val inflater = LayoutInflater.from(context)
        binding = KeyboardLayoutBinding.inflate(inflater, this)
        // Initialize keyMap
        keyMap = KeyMap()

        // Build the map from Key enum to actual View references
        listKeys = mapOf(
            Key.KeyA to binding.key1,
            Key.KeyKA to binding.key2,
            Key.KeySA to binding.key3,
            Key.KeyTA to binding.key4,
            Key.KeyNA to binding.key5,
            Key.KeyHA to binding.key6,
            Key.KeyMA to binding.key7,
            Key.KeyYA to binding.key8,
            Key.KeyRA to binding.key9,
            Key.KeyWA to binding.key11,
            Key.KeyKutouten to binding.key12,
            Key.KeyDakutenSmall to binding.keySmallLetter,
            Key.SideKeySymbol to binding.keyReturn,
            Key.SideKeyCursorLeft to binding.keySoftLeft,
            Key.SideKeyCursorRight to binding.keyMoveCursorRight,
            Key.SideKeyInputMode to binding.keySwitchKeyMode,
            Key.SideKeyDelete to binding.keyDelete,
            Key.SideKeySpace to binding.keySpace,
            Key.SideKeyEnter to binding.keyEnter
        )
        binding.keySwitchKeyMode.useSystemTextLabel("あA")
        binding.sideKeySymbolModeContainer.setJasmineNumberModeOnly(true)
        setSideKeySpaceDrawable(null)
        setJasmineDakutenPresentation()

        // Make all key views non-focusable so touches go directly to onTouch
        setViewsNotFocusable()

        // Initially display Japanese text on main keys
        setJapaneseTextFor(binding.key12)

        // Set default drawable for small/dakuten key
        setJasmineDakutenPresentation()

        // Attach this view as its own touch listener
        this.setOnTouchListener(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            this.focusable = View.NOT_FOCUSABLE
        } else {
            this.isFocusable = false
        }

        scope.launch {
            currentInputMode.collect { inputMode ->
                Timber.tag("TenKey").d("currentInputMode: %s", inputMode)
                // Whenever inputMode changes, update all keys and switch UI
                handleCurrentInputModeSwitch(inputMode)
                binding.keySwitchKeyMode.setInputMode(
                    inputMode = inputMode,
                    useThreeStateKeyboard = useThreeStateKeyboard,
                    twoStateNumberReturnTarget = twoStateNumberReturnTarget
                )
            }
        }
    }

    /**
     * Sets the text size for the main keys (key1 to key12).
     * @param size The new text size in sp.
     */
    fun setKeyLetterSize(size: Float) {
        binding.apply {
            val keyButtons = listOf(
                key1, key2, key3, key4, key5, key6,
                key7, key8, key9, key11, key12
            )
            keyButtons.forEach { button ->
                button.textSize = size
            }
        }
    }

    /**
     * 統一テーマパレットを適用する。
     */
    fun applyPalette(palette: JasmineThemePalette) {
        currentPalette = palette

        setBackgroundColor(palette.keyboardBackgroundColor)

        binding.apply {
            val normalKeys = listOf(
                key1, key2, key3, key4, key5, key6,
                key7, key8, key9, key11, key12, keySmallLetter
            )
            val specialKeys = listOf(
                keyReturn, keySoftLeft,
                keyDelete, keyMoveCursorRight, keySpace, keyEnter,
                keySwitchKeyMode
            )

            val normalColorStateList = ColorStateList.valueOf(palette.normalKeyTextColor)
            normalKeys.forEach { view ->
                view.background = createJasmineFlatKeyDrawable(
                    normalColor = palette.normalKeyColor,
                    pressedColor = palette.normalKeyPressedColor,
                    borderColor = palette.borderColor,
                )
                if (view is MaterialTextView) view.setTextColor(normalColorStateList)
                if (view is AppCompatButton) view.setTextColor(normalColorStateList)
                if (view is AppCompatImageButton) {
                    ImageViewCompat.setImageTintList(view, normalColorStateList)
                }
            }
            keySmallLetterSystemLabel.setTextColor(normalColorStateList)

            val specialColorStateList = ColorStateList.valueOf(palette.specialKeyTextColor)
            specialKeys.forEach { view ->
                view.background = createJasmineFlatKeyDrawable(
                    normalColor = palette.specialKeyColor,
                    pressedColor = palette.specialKeyPressedColor,
                    borderColor = palette.borderColor,
                )
                when (view) {
                    is AppCompatImageButton -> ImageViewCompat.setImageTintList(view, specialColorStateList)
                    is AppCompatButton -> view.setTextColor(specialColorStateList)
                }
            }
            sideKeySymbolModeContainer.apply {
                setKeyBackground(
                    createJasmineFlatKeyDrawable(
                        normalColor = palette.specialKeyColor,
                        pressedColor = palette.specialKeyPressedColor,
                        borderColor = palette.borderColor,
                    )
                )
                setKeyTint(specialColorStateList)
            }
            keySpaceLabel.setTextColor(palette.specialKeyTextColor)
        }
    }

    private fun createJasmineFlatKeyDrawable(
        normalColor: Int,
        pressedColor: Int,
        borderColor: Int,
        borderWidth: Int = 1,
    ): Drawable {
        fun shape(color: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(color)
            setStroke(borderWidth.coerceAtLeast(1), borderColor)
        }
        return android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(pressedColor))
            addState(intArrayOf(), shape(normalColor))
        }
    }

    fun setCurrentMode(inputMode: InputMode) {
        Timber.tag("setCurrentMode").d("%s", inputMode)
        _currentInputMode.update { inputMode }
    }

    /** Allow setting an external FlickListener **/
    fun setOnFlickListener(flickListener: FlickListener) {
        this.flickListener = flickListener
    }

    fun setOnFlickTextPreviewListener(listener: FlickTextPreviewListener?) {
        flickTextPreviewEmitter.listener = listener
    }

    fun setOnKeyTouchCancelListener(listener: KeyTouchCancelListener?) {
        keyTouchCancelListener = listener
    }

    fun setOnInputModeChangedListener(listener: (InputMode) -> Unit) {
        this.inputModeChangedListener = listener
    }

    fun setOnQwertyNumberModeRequestedListener(listener: (() -> Unit)?) {
        qwertyNumberModeRequestedListener = listener
    }

    fun setOnAttachedToWindowListener(listener: (() -> Unit)?) {
        attachedToWindowListener = listener
    }

    fun setOnLongPressRepeatListener(listener: ((key: Key, isFirstTrigger: Boolean) -> Unit)?) {
        longPressRepeatListener = listener
    }

    fun setOnLongPressRepeatEndListener(listener: ((key: Key) -> Unit)?) {
        longPressRepeatEndListener = listener
    }

    /** Padding setters for side keys (symbol, cursors, delete, enter, previous char) **/
    fun setPaddingToSideKeySymbol(paddingSize: Int) {
        binding.sideKeySymbolModeContainer.setIconPadding(paddingSize)
    }

    fun setUseThreeStateKeyboard(enabled: Boolean) {
        useThreeStateKeyboard = enabled
        binding.sideKeySymbolModeContainer.setUseThreeStateKeyboard(enabled)
        binding.keySwitchKeyMode.setInputMode(
            inputMode = currentInputMode.value,
            useThreeStateKeyboard = enabled,
            twoStateNumberReturnTarget = twoStateNumberReturnTarget
        )
        requestLayout()
    }

    fun setUseQwertyNumberWhenThreeStateOff(enabled: Boolean) {
        useQwertyNumberWhenThreeStateOff = enabled
    }

    /**
     * 数字専用入力欄（OTP・暗証番号・数値・電話など）のロック状態を設定する。
     * ロック中は 5 列 × 4 段のサイズと比率を維持したままパネル切替・絵文字キーを塞ぎ、
     * タップ入力のみを受け付ける。
     */
    fun setNumberOnlyLocked(locked: Boolean) {
        if (isNumberOnlyLocked == locked) return
        isNumberOnlyLocked = locked
        handleCurrentInputModeSwitch(currentInputMode.value)
    }

    fun isNumberOnlyLocked(): Boolean = isNumberOnlyLocked

    /** Clean up references when view is detached **/
    private fun release() {
        cancelActiveTouch(KeyTouchCancelReason.DetachedFromWindow)
        flickTextPreviewEmitter.cancel()
        flickTextPreviewEmitter.listener = null
        // The IME service reuses this view across input-view detach/attach cycles, including
        // rotation. Keep service-owned listeners until the service replaces the view; only
        // transient touch state is cancelled here.
    }

    fun cancelTenKeyScope() {
        scope.coroutineContext.cancelChildren()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        release()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachedToWindowListener?.invoke()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView == this && visibility != View.VISIBLE) {
            cancelActiveTouch(KeyTouchCancelReason.ViewHidden)
        }
    }

    /** Intercept all touch events so we can handle them manually in onTouch **/
    override fun onInterceptTouchEvent(event: MotionEvent?): Boolean {
        return true
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(view: View?, event: MotionEvent?): Boolean {
        if (view == null || event == null) return false
        if (view.visibility != View.VISIBLE) {
            return false
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                val (x, y) = getEventCoordinates(event, pointerIndex)
                val key = pressedKeyByCoordinates(x, y)
                applyTouchEffects(touchEngine.onDown(pointerId, x, y, key))
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                val active = touchEngine.activeTouch ?: return false
                val pointerIndex = event.findPointerIndex(active.pointerId)
                if (pointerIndex < 0) {
                    return false
                }
                val (x, y) = getEventCoordinates(event, pointerIndex)
                applyTouchEffects(
                    touchEngine.onMove(
                        pointerId = active.pointerId,
                        x = x,
                        y = y,
                        thresholdPx = flickThresholdPx,
                        thresholdShape = flickThresholdShape,
                    )
                )
                return false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                val newPointerIndex = event.actionIndex
                val newPointerId = event.getPointerId(newPointerIndex)
                val (newX, newY) = getEventCoordinates(event, newPointerIndex)
                val newKey = pressedKeyByCoordinates(newX, newY)

                val currentActive = touchEngine.activeTouch
                val activeIndex = currentActive?.let { event.findPointerIndex(it.pointerId) } ?: -1
                val activeCoords = if (activeIndex >= 0) getEventCoordinates(event, activeIndex) else null

                applyTouchEffects(
                    touchEngine.onPointerDown(
                        newPointerId = newPointerId,
                        newX = newX,
                        newY = newY,
                        newKey = newKey,
                        activePointerCurrentX = activeCoords?.first,
                        activePointerCurrentY = activeCoords?.second,
                        thresholdPx = flickThresholdPx,
                        thresholdShape = flickThresholdShape,
                    )
                )
                return false
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                val (x, y) = getEventCoordinates(event, pointerIndex)
                applyTouchEffects(
                    touchEngine.onPointerUp(
                        pointerId = pointerId,
                        x = x,
                        y = y,
                        thresholdPx = flickThresholdPx,
                        thresholdShape = flickThresholdShape,
                    )
                )
                return false
            }

            MotionEvent.ACTION_UP -> {
                val pointerIndex = event.actionIndex
                val pointerId = event.getPointerId(pointerIndex)
                val (x, y) = getEventCoordinates(event, pointerIndex)
                applyTouchEffects(
                    touchEngine.onUp(
                        pointerId = pointerId,
                        x = x,
                        y = y,
                        thresholdPx = flickThresholdPx,
                        thresholdShape = flickThresholdShape,
                    )
                )
                return false
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelActiveTouch(KeyTouchCancelReason.ActionCancel)
                return true
            }

            else -> return false
        }
    }

    private fun applyTouchEffects(effects: List<TenKeyTouchEngine.Effect>) {
        effects.forEach { effect ->
            when (effect) {
                is TenKeyTouchEngine.Effect.NotifyDown -> {
                    flickListener?.onFlick(GestureType.Down, effect.key, null)
                }

                is TenKeyTouchEngine.Effect.BeginPreview -> {
                    flickTextPreviewEmitter.begin(
                        resolveTextSelection(effect.key, GestureType.Tap)
                    )
                }

                is TenKeyTouchEngine.Effect.UpdatePreview -> {
                    flickTextPreviewEmitter.update(
                        resolveTextSelection(effect.key, effect.gestureType)
                    )
                }

                is TenKeyTouchEngine.Effect.UpdateKeyVisual -> {
                    when (effect.gestureType) {
                        GestureType.Tap -> setTapInActionMove(effect.key)
                        GestureType.FlickLeft,
                        GestureType.FlickTop,
                        GestureType.FlickRight,
                        GestureType.FlickBottom -> setFlickInActionMove(effect.key)
                        GestureType.Null,
                        GestureType.Down -> Unit
                    }
                }

                is TenKeyTouchEngine.Effect.StartLongPress -> {
                    startLongPressRepeat(effect.key)
                }

                TenKeyTouchEngine.Effect.CancelLongPress -> {
                    keyRepeatController.cancel()
                }

                is TenKeyTouchEngine.Effect.DispatchGesture -> {
                    dispatchResolvedGesture(effect.key, effect.gestureType)
                }

                is TenKeyTouchEngine.Effect.RestoreKeyLabel -> {
                    restoreKeyLabelAfterTouch(effect.key)
                }

                is TenKeyTouchEngine.Effect.SetPressedKey -> {
                    setKeyPressed(effect.key)
                }

                TenKeyTouchEngine.Effect.ResetAllKeys -> {
                    resetAllKeys()
                }

                is TenKeyTouchEngine.Effect.CancelTouch -> {
                    flickTextPreviewEmitter.cancel()
                    keyTouchCancelListener?.onKeyTouchCanceled(effect.key, effect.reason)
                }
            }
        }
    }

    private fun startLongPressRepeat(key: Key) {
        keyRepeatController.start(
            initialDelayMs = ViewConfiguration.getLongPressTimeout().toLong(),
            repeatIntervalMs = KeyRepeatController.DEFAULT_REPEAT_INTERVAL_MS,
            onFirstLongPress = {
                val triggeredKey = touchEngine.markLongPressTriggered() ?: return@start
                flickTextPreviewEmitter.cancel()
                longPressRepeatListener?.invoke(triggeredKey, true)
            },
            onRepeat = {
                if (touchEngine.activeTouch?.key != key) {
                    keyRepeatController.cancel()
                    return@start
                }
                longPressRepeatListener?.invoke(key, false)
            },
            onRepeatEnd = {
                longPressRepeatEndListener?.invoke(key)
            },
        )
    }

    private fun restoreKeyLabelAfterTouch(key: Key) {
        val button = getButtonFromKey(key) ?: return
        if (button is AppCompatButton) {
            button.isPressed = false
            setTextForMode(button, currentInputMode.value)
        }
        if (button is AppCompatImageButton && currentInputMode.value == InputMode.ModeNumber && button == binding.keySmallLetter) {
            setNumberSmallKeyPresentation()
        }
    }

    private fun cancelActiveTouch(reason: KeyTouchCancelReason) {
        keyRepeatController.cancel()
        flickTextPreviewEmitter.cancel()
        applyTouchEffects(touchEngine.cancel(reason))
    }

    /** Handle orientation changes by re‐applying text on all keys **/
    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        newConfig?.apply {
            if (orientation == Configuration.ORIENTATION_PORTRAIT || orientation == Configuration.ORIENTATION_LANDSCAPE) {
                setTextToAllButtons()
            }
        }
    }

    fun setFlickSensitivityValue(sensitivity: Int) {
        flickSensitivity = sensitivity.coerceIn(1, 200)
        flickThresholdPx = resolveFlickThresholdPx(flickSensitivity)
    }

    fun setFlickThresholdShape(shape: FlickThresholdShape) {
        flickThresholdShape = shape
    }

    private fun setTextToAllButtons() {
        characterButtons().forEach { setTextForMode(it, currentInputMode.value) }
    }

    /** Determine which Key enum corresponds to the touch coordinates **/
    private fun pressedKeyByCoordinates(x: Float, y: Float): Key {

        val keyRects = listOf(
            KeyRect(
                Key.SideKeySymbol,
                binding.keyReturn.layoutXPosition(),
                binding.keyReturn.layoutYPosition(),
                binding.keyReturn.layoutXPosition() + binding.keyReturn.width,
                binding.keyReturn.layoutYPosition() + binding.keyReturn.height
            ), KeyRect(
                Key.KeyA,
                binding.key1.layoutXPosition(),
                binding.key1.layoutYPosition(),
                binding.key1.layoutXPosition() + binding.key1.width,
                binding.key1.layoutYPosition() + binding.key1.height
            ), KeyRect(
                Key.KeyKA,
                binding.key2.layoutXPosition(),
                binding.key2.layoutYPosition(),
                binding.key2.layoutXPosition() + binding.key2.width,
                binding.key2.layoutYPosition() + binding.key2.height
            ), KeyRect(
                Key.KeySA,
                binding.key3.layoutXPosition(),
                binding.key3.layoutYPosition(),
                binding.key3.layoutXPosition() + binding.key3.width,
                binding.key3.layoutYPosition() + binding.key3.height
            ), KeyRect(
                Key.SideKeyDelete,
                binding.keyDelete.layoutXPosition(),
                binding.keyDelete.layoutYPosition(),
                binding.keyDelete.layoutXPosition() + binding.keyDelete.width,
                binding.keyDelete.layoutYPosition() + binding.keyDelete.height
            ), KeyRect(
                Key.SideKeyCursorLeft,
                binding.keySoftLeft.layoutXPosition(),
                binding.keySoftLeft.layoutYPosition(),
                binding.keySoftLeft.layoutXPosition() + binding.keySoftLeft.width,
                binding.keySoftLeft.layoutYPosition() + binding.keySoftLeft.height
            ), KeyRect(
                Key.KeyTA,
                binding.key4.layoutXPosition(),
                binding.key4.layoutYPosition(),
                binding.key4.layoutXPosition() + binding.key4.width,
                binding.key4.layoutYPosition() + binding.key4.height
            ), KeyRect(
                Key.KeyNA,
                binding.key5.layoutXPosition(),
                binding.key5.layoutYPosition(),
                binding.key5.layoutXPosition() + binding.key5.width,
                binding.key5.layoutYPosition() + binding.key5.height
            ), KeyRect(
                Key.KeyHA,
                binding.key6.layoutXPosition(),
                binding.key6.layoutYPosition(),
                binding.key6.layoutXPosition() + binding.key6.width,
                binding.key6.layoutYPosition() + binding.key6.height
            ), KeyRect(
                Key.SideKeyCursorRight,
                binding.keyMoveCursorRight.layoutXPosition(),
                binding.keyMoveCursorRight.layoutYPosition(),
                binding.keyMoveCursorRight.layoutXPosition() + binding.keyMoveCursorRight.width,
                binding.keyMoveCursorRight.layoutYPosition() + binding.keyMoveCursorRight.height
            ), KeyRect(
                Key.KeyMA,
                binding.key7.layoutXPosition(),
                binding.key7.layoutYPosition(),
                binding.key7.layoutXPosition() + binding.key7.width,
                binding.key7.layoutYPosition() + binding.key7.height
            ), KeyRect(
                Key.KeyYA,
                binding.key8.layoutXPosition(),
                binding.key8.layoutYPosition(),
                binding.key8.layoutXPosition() + binding.key8.width,
                binding.key8.layoutYPosition() + binding.key8.height
            ), KeyRect(
                Key.KeyRA,
                binding.key9.layoutXPosition(),
                binding.key9.layoutYPosition(),
                binding.key9.layoutXPosition() + binding.key9.width,
                binding.key9.layoutYPosition() + binding.key9.height
            ), KeyRect(
                Key.SideKeySpace,
                binding.keySpace.layoutXPosition(),
                binding.keySpace.layoutYPosition(),
                binding.keySpace.layoutXPosition() + binding.keySpace.width,
                binding.keySpace.layoutYPosition() + binding.keySpace.height
            ), KeyRect(
                Key.SideKeyInputMode,
                binding.keySwitchKeyMode.layoutXPosition(),
                binding.keySwitchKeyMode.layoutYPosition(),
                binding.keySwitchKeyMode.layoutXPosition() + binding.keySwitchKeyMode.width,
                binding.keySwitchKeyMode.layoutYPosition() + binding.keySwitchKeyMode.height
            ), KeyRect(
                Key.KeyDakutenSmall,
                binding.keySmallLetter.layoutXPosition(),
                binding.keySmallLetter.layoutYPosition(),
                binding.keySmallLetter.layoutXPosition() + binding.keySmallLetter.width,
                binding.keySmallLetter.layoutYPosition() + binding.keySmallLetter.height
            ), KeyRect(
                Key.KeyWA,
                binding.key11.layoutXPosition(),
                binding.key11.layoutYPosition(),
                binding.key11.layoutXPosition() + binding.key11.width,
                binding.key11.layoutYPosition() + binding.key11.height
            ), KeyRect(
                Key.KeyKutouten,
                binding.key12.layoutXPosition(),
                binding.key12.layoutYPosition(),
                binding.key12.layoutXPosition() + binding.key12.width,
                binding.key12.layoutYPosition() + binding.key12.height
            ), KeyRect(
                Key.SideKeyEnter,
                binding.keyEnter.layoutXPosition(),
                binding.keyEnter.layoutYPosition(),
                binding.keyEnter.layoutXPosition() + binding.keyEnter.width,
                binding.keyEnter.layoutYPosition() + binding.keyEnter.height
            )
        ) + sideKeySymbolModeKeyRects()

        // If the touch falls inside any key's rectangle, return that enum
        keyRects.forEach { rect ->
            if (x >= rect.left && x <= rect.right && y >= rect.top && y <= rect.bottom) {
                return if (
                    NumberOnlyModePolicy.isSpecialKeyBlocked(
                        key = rect.key,
                        inputMode = currentInputMode.value,
                        isNumberOnlyLocked = isNumberOnlyLocked,
                    )
                ) {
                    Key.NotSelected
                } else {
                    rect.key
                }
            }
        }

        // Otherwise return the nearest key by Euclidean distance
        val nearest = keyRects.minByOrNull { rect ->
            val centerX = (rect.left + rect.right) / 2
            val centerY = (rect.top + rect.bottom) / 2
            val dx = x - centerX
            val dy = y - centerY
            dx * dx + dy * dy
        }
        val resolvedKey = nearest?.key ?: Key.NotSelected
        return if (
            NumberOnlyModePolicy.isSpecialKeyBlocked(
                key = resolvedKey,
                inputMode = currentInputMode.value,
                isNumberOnlyLocked = isNumberOnlyLocked,
            )
        ) {
            Key.NotSelected
        } else {
            resolvedKey
        }
    }

    private fun sideKeySymbolModeKeyRects(): List<KeyRect> {
        val container = binding.sideKeySymbolModeContainer
        val left = container.layoutXPosition()
        val top = container.layoutYPosition()
        val right = left + container.width
        val bottom = top + container.height
        return listOf(KeyRect(Key.SideKeyNumberMode, left, top, right, bottom))
    }

    /**
     * フリックガイド表示のオン/オフを切り替える
     */
    fun setFlickGuideEnabled(enabled: Boolean) {
        setFlickGuideEnabled(
            japaneseEnabled = enabled,
            englishEnabled = false,
            numberEnabled = false
        )
    }

    fun setFlickGuideEnabled(
        japaneseEnabled: Boolean,
        englishEnabled: Boolean,
        numberEnabled: Boolean
    ) {
        isJapaneseFlickGuideEnabled = japaneseEnabled
        isEnglishFlickGuideEnabled = englishEnabled
        isNumberFlickGuideEnabled = numberEnabled
        // 現在のモードに合わせてキー表示を再描画
        handleCurrentInputModeSwitch(currentInputMode.value)
    }

    private fun currentNormalKeyTextColor(): Int =
        currentPalette?.normalKeyTextColor
            ?: ContextCompat.getColor(
                context,
                net.pakutoma.jasmine.core.R.color.keyboard_icon_color
            )

    private fun setJapaneseTextFor(button: AppCompatButton) {
        val textColor = currentNormalKeyTextColor()
        val keyInfo = keyForCharacterButton(button)
            ?.let { keyMap.getKeyInfoJapanese(it) as? KeyInfo.KeyTapFlickInfo }
        if (isJapaneseFlickGuideEnabled && button is FlickGuideKeyButton && keyInfo != null) {
            button.setTextColor(textColor)
            button.setFlickGuide(
                model = keyInfo.toFlickGuideModel(),
                mainTextSizeSp = net.pakutoma.jasmine.core.domain.extensions.KEY_JAPANESE_SIZE,
            )
        } else {
            (button as? FlickGuideKeyButton)?.clearFlickGuide()
            button.setTenKeyTextJapanese(
                button.id,
                delta = 0,
                textColor = textColor,
            )
        }
    }

    private fun setEnglishTextFor(button: AppCompatButton) {
        val textColor = currentNormalKeyTextColor()
        val upper = englishCapsLockState.shiftOn || englishCapsLockState.capsLockOn
        val keyInfo = keyForCharacterButton(button)
            ?.let { keyMap.getKeyInfoEnglish(it) as? KeyInfo.KeyTapFlickInfo }
        if (isEnglishFlickGuideEnabled && button is FlickGuideKeyButton && keyInfo != null) {
            val guideModel = keyInfo.toFlickGuideModel().let { model ->
                if (upper) model.uppercased() else model
            }
            button.setTextColor(textColor)
            button.setFlickGuide(
                model = guideModel,
                mainTextSizeSp = net.pakutoma.jasmine.core.domain.extensions.KEY_JAPANESE_SIZE,
            )
        } else {
            (button as? FlickGuideKeyButton)?.clearFlickGuide()
            button.setTenKeyTextWhenTapEnglish(button.id)
            button.textSize = net.pakutoma.jasmine.core.domain.extensions.KEY_JAPANESE_SIZE
            if (upper) {
                val uppercased = button.text.toString().uppercase(java.util.Locale.ROOT)
                if (uppercased != button.text.toString()) {
                    button.text = uppercased
                }
            }
            button.setTextColor(textColor)
        }
    }

    private fun setNumberTextFor(button: AppCompatButton) {
        val textColor = currentNormalKeyTextColor()
        (button as? FlickGuideKeyButton)?.clearFlickGuide()
        button.setTenKeyTextWhenTapNumber(button.id)
        button.textSize = net.pakutoma.jasmine.core.domain.extensions.KEY_JAPANESE_SIZE
        button.setTextColor(textColor)
    }

    private fun setTextForMode(button: AppCompatButton, inputMode: InputMode) {
        when (inputMode) {
            InputMode.ModeJapanese -> setJapaneseTextFor(button)
            InputMode.ModeEnglish -> setEnglishTextFor(button)
            InputMode.ModeNumber -> setNumberTextFor(button)
        }
    }

    /**
     * 数字モードの括弧キーを、現在のガイド設定に合わせた既定表示へ戻す。
     *
     * IME 側で候補表示などを更新した後も、旧アイコンを直接設定せずこのメソッドを使う。
     */
    fun setNumberSmallKeyPresentation() {
        setNumberPageTogglePresentation()
    }

    private fun setJasmineDakutenPresentation() {
        binding.keySmallLetter.setImageDrawable(null)
        binding.keySmallLetterSystemLabel.text =
            context.getString(net.pakutoma.jasmine.core.R.string.string_small)
        binding.keySmallLetterSystemLabel.textSize = 12f
        binding.keySmallLetterSystemLabel.visibility = View.VISIBLE
    }

    private fun setEnglishShiftKeyPresentation() {
        binding.keySmallLetterSystemLabel.visibility = View.GONE
        val drawable = when {
            englishCapsLockState.capsLockOn -> cachedCapsLockDrawable
            englishCapsLockState.shiftOn -> cachedShiftFillDrawable
            else -> cachedShiftDrawable
        }
        binding.keySmallLetter.setImageDrawable(drawable)
    }

    private fun setNumberPageTogglePresentation() {
        binding.keySmallLetter.setImageDrawable(null)
        binding.keySmallLetterSystemLabel.text = "*"
        binding.keySmallLetterSystemLabel.textSize = 18f
        binding.keySmallLetterSystemLabel.visibility = View.VISIBLE
    }

    private fun keyForCharacterButton(button: AppCompatButton): Key? {
        return when (button.id) {
            R.id.key_1 -> Key.KeyA
            R.id.key_2 -> Key.KeyKA
            R.id.key_3 -> Key.KeySA
            R.id.key_4 -> Key.KeyTA
            R.id.key_5 -> Key.KeyNA
            R.id.key_6 -> Key.KeyHA
            R.id.key_7 -> Key.KeyMA
            R.id.key_8 -> Key.KeyYA
            R.id.key_9 -> Key.KeyRA
            R.id.key_11 -> Key.KeyWA
            R.id.key_12 -> Key.KeyKutouten
            else -> null
        }
    }

    private fun characterButtons(): List<AppCompatButton> {
        return binding.run {
            listOf(key1, key2, key3, key4, key5, key6, key7, key8, key9, key11, key12)
        }
    }

    /** Get absolute screen coordinates for the given pointerIndex **/
    private fun getEventCoordinates(event: MotionEvent, pointerIndex: Int): Pair<Float, Float> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            event.getRawX(pointerIndex) to event.getRawY(pointerIndex)
        } else {
            val location = IntArray(2)
            this.getLocationOnScreen(location)
            (event.getX(pointerIndex) + location[0]) to (event.getY(pointerIndex) + location[1])
        }
    }

    private fun resolveTextSelection(
        key: Key,
        gestureType: GestureType,
    ): FlickTextSelection {
        val keyInfo = currentInputMode.value.next(
            keyMap = keyMap,
            key = key
        )
        return resolveTextSelection(keyInfo, gestureType, key)
    }

    private fun resolveTextSelection(
        keyInfo: KeyInfo,
        gestureType: GestureType,
        key: Key = Key.NotSelected,
    ): FlickTextSelection {
        val character = when {
            else -> (keyInfo as? KeyInfo.KeyTapFlickInfo)?.let { info ->
                when (gestureType) {
                    GestureType.Tap -> info.tap
                    GestureType.FlickLeft -> info.flickLeft
                    GestureType.FlickTop -> info.flickTop
                    GestureType.FlickRight -> info.flickRight
                    GestureType.FlickBottom -> info.flickBottom
                    GestureType.Null,
                    GestureType.Down -> null
                }
            }
        }?.let { raw ->
            if (
                currentInputMode.value == InputMode.ModeEnglish &&
                raw.isLetter() &&
                (englishCapsLockState.shiftOn || englishCapsLockState.capsLockOn)
            ) {
                raw.uppercaseChar()
            } else {
                raw
            }
        }
        return FlickTextSelection(
            text = character?.toString(),
            isFlick = gestureType != GestureType.Tap
        )
    }

    private fun dispatchResolvedGesture(key: Key, gestureType: GestureType) {
        if (
            !NumberOnlyModePolicy.isGestureAllowed(
                key = key,
                gestureType = gestureType,
                inputMode = currentInputMode.value,
                isNumberOnlyLocked = isNumberOnlyLocked,
            )
        ) {
            flickTextPreviewEmitter.cancel()
            return
        }
        if (
            key == Key.KeyDakutenSmall &&
            currentInputMode.value == InputMode.ModeEnglish &&
            gestureType == GestureType.Tap
        ) {
            flickTextPreviewEmitter.cancel()
            toggleEnglishShift()
            flickListener?.onFlick(gestureType = gestureType, key = key, char = null)
            return
        }
        if (
            key == Key.SideKeySymbol &&
            currentInputMode.value == InputMode.ModeNumber &&
            gestureType == GestureType.Tap
        ) {
            flickTextPreviewEmitter.cancel()
            // 数字モードの左上キーは前の入力モードへ戻る
            exitNumberMode()
            return
        }

        val keyInfo = currentInputMode.value.next(
            keyMap = keyMap,
            key = key
        )
        val selection = resolveTextSelection(keyInfo, gestureType, key)
        flickTextPreviewEmitter.commit(selection) {
            when {
                key == Key.SideKeyInputMode -> {
                    flickListener?.onFlick(
                        gestureType = gestureType,
                        key = key,
                        char = null
                    )
                    handleClickInputModeSwitch()
                }

                key == Key.SideKeyNumberMode -> {
                    flickListener?.onFlick(
                        gestureType = gestureType,
                        key = key,
                        char = null
                    )
                    switchToNumberMode()
                }

                keyInfo is KeyInfo.KeyTapFlickInfo -> {
                    if (gestureType != GestureType.Null && gestureType != GestureType.Down) {
                        val charToSend = selection.text?.firstOrNull()
                        flickListener?.onFlick(
                            gestureType = gestureType,
                            key = key,
                            char = charToSend
                        )
                        if (
                            currentInputMode.value == InputMode.ModeEnglish &&
                            charToSend != null &&
                            charToSend.isLetter()
                        ) {
                            consumeEnglishShiftAfterLetter()
                        }
                    }
                }

                else -> {
                    flickListener?.onFlick(
                        gestureType = gestureType,
                        key = key,
                        char = null
                    )
                }
            }
        }
    }

    private fun resolveFlickThresholdPx(sensitivity: Int): Float {
        return FlickGestureMath.thresholdPxForSensitivity(
            sensitivity = sensitivity,
            scaledTouchSlopPx = ViewConfiguration.get(context).scaledTouchSlop,
            sensitiveMultiplier = 1.5f,
            normalMultiplier = 3.5f,
            stableMultiplier = 4.25f
        )
    }

    /** Visually indicate which key is pressed **/
    private fun setKeyPressed(pressedKeyEnum: Key) {
        binding.sideKeySymbolModeContainer.setPressedKey(pressedKeyEnum)
        listKeys.forEach { (keyEnum, viewObj) ->
            when (viewObj) {
                is InputModeSwitch -> viewObj.isPressed = (keyEnum == pressedKeyEnum)
                is AppCompatButton -> viewObj.isPressed = (keyEnum == pressedKeyEnum)
                is AppCompatImageButton -> viewObj.isPressed = (keyEnum == pressedKeyEnum)
            }
        }
    }

    /** Un–highlight all keys **/
    private fun resetAllKeys() {
        binding.sideKeySymbolModeContainer.clearPressedKey()
        listKeys.values.forEach { viewObj ->
            when (viewObj) {
                is InputModeSwitch -> viewObj.isPressed = false
                is AppCompatButton -> viewObj.isPressed = false
                is AppCompatImageButton -> viewObj.isPressed = false
            }
        }
    }

    /** Return the underlying view object (Button/ImageButton/Switch) for a given Key **/
    private fun getButtonFromKey(key: Key): Any? {
        return listKeys[key]
    }

    /** Called during a “tap” gesture in an ongoing move event **/
    private fun setTapInActionMove(key: Key) {
        val button = getButtonFromKey(key)
        button?.let {
            if (it is AppCompatButton) {
                it.isPressed = true
                if (it is FlickGuideKeyButton && it.isFlickGuideActive) {
                    return
                }
                when (currentInputMode.value) {
                    InputMode.ModeJapanese -> it.setTenKeyTextWhenTapJapanese(it.id)
                    InputMode.ModeEnglish -> it.setTenKeyTextWhenTapEnglish(it.id)
                    InputMode.ModeNumber -> it.setTenKeyTextWhenTapNumber(it.id)
                }
            }
            if (it is AppCompatImageButton && currentInputMode.value == InputMode.ModeNumber && it == binding.keySmallLetter) {
                it.isPressed = true
            }
        }
    }

    /** Called during a “flick” gesture in an ongoing move event **/
    private fun setFlickInActionMove(key: Key) {
        val flickAllowed = NumberOnlyModePolicy.isGestureAllowed(
            key = key,
            gestureType = GestureType.FlickLeft,
            inputMode = currentInputMode.value,
            isNumberOnlyLocked = isNumberOnlyLocked,
        )
        when (val button = getButtonFromKey(key)) {
            is AppCompatButton -> button.isPressed = flickAllowed
            is AppCompatImageButton -> button.isPressed = flickAllowed
        }
    }

    /** Set default drawable for the small/dakuten key **/
    fun setBackgroundSmallLetterKey() {
        when (currentInputMode.value) {
            InputMode.ModeJapanese -> setJasmineDakutenPresentation()
            InputMode.ModeEnglish -> setEnglishShiftKeyPresentation()
            InputMode.ModeNumber -> setNumberPageTogglePresentation()
        }
    }

    /** Set custom drawable on the Enter key **/
    fun setSideKeyEnterDrawable(drawable: Drawable?) {
        binding.keyEnter.setImageDrawable(drawable)
    }

    /** Retrieve current Enter key drawable **/
    fun getCurrentEnterKeyDrawable(): Drawable? {
        return binding.keyEnter.drawable
    }

    /** Set custom drawable on the Space key **/
    fun setSideKeySpaceDrawable(drawable: Drawable?) {
        binding.keySpaceLabel.visibility = View.GONE
        binding.keySpace.setImageDrawable(drawable ?: cachedSpaceDrawable)
    }

    /** Enable/disable the “previous character” key **/
    fun setSideKeyPreviousState(state: Boolean) {
        // Jasmine uses this cell for the symbol keyboard, so composing state
        // must not disable it as the upstream "previous character" key did.
        binding.keyReturn.isEnabled = !NumberOnlyModePolicy.isSpecialKeyBlocked(
            key = Key.SideKeySymbol,
            inputMode = currentInputMode.value,
            isNumberOnlyLocked = isNumberOnlyLocked,
        )
    }

    /** Enable/disable the “previous character” key **/
    fun setSideKeyPreviousDrawable(drawable: Drawable?) {
        binding.keyReturn.setImageDrawable(cachedSymbolDrawable)
    }

    /** Cycle through input modes when the switch key is clicked **/
    private fun handleClickInputModeSwitch() {
        if (
            NumberOnlyModePolicy.isSpecialKeyBlocked(
                key = Key.SideKeyInputMode,
                inputMode = currentInputMode.value,
                isNumberOnlyLocked = isNumberOnlyLocked,
            )
        ) {
            return
        }
        // ← READ from StateFlow.value:
        val newInputMode = if (useThreeStateKeyboard) {
            when (currentInputMode.value) {
                InputMode.ModeJapanese -> InputMode.ModeEnglish
                InputMode.ModeEnglish -> InputMode.ModeNumber
                InputMode.ModeNumber -> InputMode.ModeJapanese
            }
        } else {
            when (currentInputMode.value) {
                InputMode.ModeJapanese -> InputMode.ModeEnglish
                InputMode.ModeEnglish -> InputMode.ModeJapanese
                InputMode.ModeNumber -> twoStateNumberReturnTarget.toInputMode()
            }
        }
        // ← WRITE to MutableStateFlow:
        _currentInputMode.update { newInputMode }
        inputModeChangedListener?.invoke(newInputMode)
        // We don’t need to manually call setKeysInXXX or setInputMode(...) here,
        // because our collector in init { … } already calls `handleCurrentInputModeSwitch(...)`
        // and `binding.keySwitchKeyMode.setInputMode(...)`.
    }

    private fun switchToNumberMode() {
        if (
            NumberOnlyModePolicy.isSpecialKeyBlocked(
                key = Key.SideKeyNumberMode,
                inputMode = currentInputMode.value,
                isNumberOnlyLocked = isNumberOnlyLocked,
            )
        ) {
            return
        }
        if (currentInputMode.value == InputMode.ModeNumber) {
            if (!useThreeStateKeyboard && useQwertyNumberWhenThreeStateOff) {
                // 2 状態トグル設定時は 123 キーで横長の数字・記号パネルへ切り替える
                qwertyNumberModeRequestedListener?.invoke()
                return
            }
            // Exit number mode without relying on the hidden あA key.
            _currentInputMode.update { InputMode.ModeJapanese }
            inputModeChangedListener?.invoke(InputMode.ModeJapanese)
            return
        }
        rememberTwoStateNumberReturnTargetFromCurrentMode()
        if (!useThreeStateKeyboard && useQwertyNumberWhenThreeStateOff) {
            qwertyNumberModeRequestedListener?.invoke()
            return
        }
        _currentInputMode.update { InputMode.ModeNumber }
        inputModeChangedListener?.invoke(InputMode.ModeNumber)
    }

    private fun exitNumberMode() {
        if (
            NumberOnlyModePolicy.isSpecialKeyBlocked(
                key = Key.SideKeySymbol,
                inputMode = currentInputMode.value,
                isNumberOnlyLocked = isNumberOnlyLocked,
            )
        ) {
            return
        }
        val target = if (useThreeStateKeyboard) {
            InputMode.ModeJapanese
        } else {
            twoStateNumberReturnTarget.toInputMode()
        }
        _currentInputMode.update { target }
        inputModeChangedListener?.invoke(target)
    }

    fun toggleEnglishShift() {
        // 3-state toggle: normal -> shift (one-shot) -> caps -> normal
        englishCapsLockState = when {
            englishCapsLockState.capsLockOn -> CapsLockState()
            englishCapsLockState.shiftOn -> CapsLockState(shiftOn = false, capsLockOn = true)
            else -> CapsLockState(shiftOn = true)
        }
        lastEnglishShiftTapTime = 0L
        setKeysInEnglishText()
    }

    private fun consumeEnglishShiftAfterLetter() {
        if (englishCapsLockState.shiftOn && !englishCapsLockState.capsLockOn) {
            englishCapsLockState = englishCapsLockState.copy(shiftOn = false)
            setKeysInEnglishText()
        }
    }

    private fun applyNumberModeBottomRowLayout(expanded: Boolean) {
        fun setWeight(view: View, weight: Float, visibility: Int = View.VISIBLE) {
            val params = view.layoutParams as? LayoutParams ?: return
            params.horizontalWeight = weight
            view.layoutParams = params
            view.visibility = visibility
        }
        if (expanded) {
            setWeight(binding.keySwitchKeyMode, 0f, View.GONE)
            setWeight(binding.keyReturn, 0f, View.GONE)
            setWeight(binding.keySmallLetter, 1.6f)
            setWeight(binding.keyEnter, 1.6f)
            setWeight(binding.key11, 1f)
            setWeight(binding.key12, 1f)
        } else {
            setWeight(binding.keySwitchKeyMode, 1f)
            setWeight(binding.keyReturn, 1f)
            setWeight(binding.keySmallLetter, 1f)
            setWeight(binding.keyEnter, 1f)
            setWeight(binding.key11, 1f)
            setWeight(binding.key12, 1f)
        }
        requestLayout()
    }

    private fun rememberTwoStateNumberReturnTargetFromCurrentMode() {
        currentInputMode.value.toTwoStateNumberReturnTargetOrNull()?.let { target ->
            twoStateNumberReturnTarget = target
        }
    }

    /** Sync UI to a specified input mode (called from collector) **/
    private fun handleCurrentInputModeSwitch(inputMode: InputMode) {
        if (inputMode != InputMode.ModeEnglish) {
            englishCapsLockState = CapsLockState()
            lastEnglishShiftTapTime = 0L
        }
        when (inputMode) {
            InputMode.ModeJapanese -> setKeysInJapaneseText()
            InputMode.ModeEnglish -> setKeysInEnglishText()
            InputMode.ModeNumber -> setKeysInNumberText()
        }
    }

    /** Populate all main keys with Japanese labels **/
    private fun setKeysInJapaneseText() {
        binding.apply {
            characterButtons().forEach { button ->
                setJapaneseTextFor(button)
                button.setCompoundDrawables(null, null, null, null)
            }
            resetDefaultKeyPresentation(binding)
            applyNumberModeBottomRowLayout(expanded = false)
            setJasmineDakutenPresentation()
            setSideKeySpaceDrawable(null)
            keyMoveCursorRight.setImageDrawable(
                cachedArrowRightDrawable
            )
            keySoftLeft.setImageDrawable(
                cachedArrowLeftDrawable
            )
            keyDelete.setImageDrawable(cachedBackSpaceDrawable)
        }
    }

    /** Populate all main keys with English labels **/
    private fun setKeysInEnglishText() {
        binding.apply {
            characterButtons().forEach { button ->
                setEnglishTextFor(button)
                button.setCompoundDrawables(null, null, null, null)
            }
            resetDefaultKeyPresentation(binding)
            applyNumberModeBottomRowLayout(expanded = false)
            setEnglishShiftKeyPresentation()
            setSideKeySpaceDrawable(null)
            keyMoveCursorRight.setImageDrawable(
                cachedArrowRightDrawable
            )
            keySoftLeft.setImageDrawable(
                cachedArrowLeftDrawable
            )
            keyDelete.setImageDrawable(cachedBackSpaceDrawable)
        }
    }

    /** Populate all main keys with Number labels **/
    private fun setKeysInNumberText() {
        binding.apply {
            characterButtons().forEach { button ->
                setNumberTextFor(button)
                button.setCompoundDrawables(null, null, null, null)
            }
            resetDefaultKeyPresentation(binding)
            applyNumberModeBottomRowLayout(expanded = false)
            setNumberPageTogglePresentation()
            setSideKeySpaceDrawable(null)
            // 数字モードでは左上キーに戻るアイコンを表示する
            keyReturn.setImageDrawable(cachedUndoDrawable)
            keyMoveCursorRight.setImageDrawable(
                cachedArrowRightDrawable
            )
            keySoftLeft.setImageDrawable(
                cachedArrowLeftDrawable
            )
            keyDelete.setImageDrawable(cachedBackSpaceDrawable)
            sideKeySymbolModeContainer.setJasmineNumberModeOnly(true)
            applyNumberOnlySpecialKeyPresentation(blocked = isNumberOnlyLocked)
        }
    }

    private fun applyNumberOnlySpecialKeyPresentation(blocked: Boolean) {
        val visibility = if (blocked) View.INVISIBLE else View.VISIBLE
        val accessibility = if (blocked) {
            View.IMPORTANT_FOR_ACCESSIBILITY_NO
        } else {
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        binding.apply {
            keyReturn.visibility = visibility
            keyReturn.isEnabled = !blocked
            keyReturn.importantForAccessibility = accessibility

            sideKeySymbolModeContainer.visibility = visibility
            sideKeySymbolModeContainer.isEnabled = !blocked
            sideKeySymbolModeContainer.importantForAccessibility = accessibility

            keySwitchKeyMode.visibility = visibility
            keySwitchKeyMode.isEnabled = !blocked
            keySwitchKeyMode.importantForAccessibility = accessibility
        }
    }

    private fun resetDefaultKeyPresentation(binding: KeyboardLayoutBinding) {
        binding.apply {
            keyReturn.apply {
                setImageDrawable(
                    cachedSymbolDrawable
                )
            }
            sideKeySymbolModeContainer.apply {
                setJasmineNumberModeOnly(true)
            }
            applyNumberOnlySpecialKeyPresentation(blocked = false)
            keySpace.apply {
                visibility = View.VISIBLE
                setImageDrawable(cachedSpaceDrawable)
            }
            keySpaceLabel.visibility = View.GONE
            keyEnter.visibility = View.VISIBLE
            key11.visibility = View.VISIBLE
            key12.visibility = View.VISIBLE
            keySmallLetter.visibility = View.VISIBLE
        }
    }

    /** Mark all key Views as non‐focusable so touches go directly to onTouch **/
    private fun setViewsNotFocusable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            binding.key1.focusable = View.NOT_FOCUSABLE
            binding.key2.focusable = View.NOT_FOCUSABLE
            binding.key3.focusable = View.NOT_FOCUSABLE
            binding.key4.focusable = View.NOT_FOCUSABLE
            binding.key5.focusable = View.NOT_FOCUSABLE
            binding.key6.focusable = View.NOT_FOCUSABLE
            binding.key7.focusable = View.NOT_FOCUSABLE
            binding.key8.focusable = View.NOT_FOCUSABLE
            binding.key9.focusable = View.NOT_FOCUSABLE
            binding.key11.focusable = View.NOT_FOCUSABLE
            binding.key12.focusable = View.NOT_FOCUSABLE
            binding.keySmallLetter.focusable = View.NOT_FOCUSABLE

            binding.keyReturn.focusable = View.NOT_FOCUSABLE
            binding.keySoftLeft.focusable = View.NOT_FOCUSABLE
            binding.sideKeySymbolModeContainer.focusable = View.NOT_FOCUSABLE
            binding.keySwitchKeyMode.focusable = View.NOT_FOCUSABLE
            binding.keyDelete.focusable = View.NOT_FOCUSABLE
            binding.keyMoveCursorRight.focusable = View.NOT_FOCUSABLE
            binding.keySpace.focusable = View.NOT_FOCUSABLE
            binding.keyEnter.focusable = View.NOT_FOCUSABLE
        } else {
            binding.key1.isFocusable = false
            binding.key2.isFocusable = false
            binding.key3.isFocusable = false
            binding.key4.isFocusable = false
            binding.key5.isFocusable = false
            binding.key6.isFocusable = false
            binding.key7.isFocusable = false
            binding.key8.isFocusable = false
            binding.key9.isFocusable = false
            binding.key11.isFocusable = false
            binding.key12.isFocusable = false
            binding.keySmallLetter.isFocusable = false

            binding.keyReturn.isFocusable = false
            binding.keySoftLeft.isFocusable = false
            binding.sideKeySymbolModeContainer.isFocusable = false
            binding.keySwitchKeyMode.isFocusable = false
            binding.keyDelete.isFocusable = false
            binding.keyMoveCursorRight.isFocusable = false
            binding.keySpace.isFocusable = false
            binding.keyEnter.isFocusable = false
        }
    }
}
