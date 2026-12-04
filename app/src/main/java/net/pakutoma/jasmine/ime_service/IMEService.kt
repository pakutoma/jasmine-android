package net.pakutoma.jasmine.ime_service

import android.annotation.SuppressLint
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.input.InputManager
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.ResultReceiver
import android.os.SystemClock
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.Choreographer
import android.view.InputDevice
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.ColorInt
import androidx.appcompat.view.ContextThemeWrapper
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.toColorInt
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.DynamicColorsOptions
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexWrap
import com.google.android.flexbox.FlexboxLayoutManager
import com.google.android.flexbox.JustifyContent
import net.pakutoma.jasmine.core.data.clicked_symbol.SymbolMode
import net.pakutoma.jasmine.core.data.clipboard.ClipboardItem
import net.pakutoma.jasmine.core.data.floating_candidate.CandidateItem
import net.pakutoma.jasmine.core.domain.extensions.dpToPx
import net.pakutoma.jasmine.core.domain.extensions.getThemeColorOrFallback
import net.pakutoma.jasmine.core.domain.extensions.hiraganaToKatakana
import net.pakutoma.jasmine.core.domain.extensions.isAsciiDigitForRomajiQwerty
import net.pakutoma.jasmine.core.domain.extensions.isAsciiSymbolForRomajiQwerty
import net.pakutoma.jasmine.core.domain.extensions.kanjiCount
import net.pakutoma.jasmine.core.domain.extensions.setDrawableSolidColor
import net.pakutoma.jasmine.core.domain.extensions.setLayerTypeSolidColor
import net.pakutoma.jasmine.core.domain.extensions.toHankakuAlphabet
import net.pakutoma.jasmine.core.domain.extensions.toHankakuKatakana
import net.pakutoma.jasmine.core.domain.extensions.toHankakuKigou
import net.pakutoma.jasmine.core.domain.extensions.toHiragana
import net.pakutoma.jasmine.core.domain.extensions.toRomajiQwertyOutputChar
import net.pakutoma.jasmine.core.domain.extensions.toZenkaku
import net.pakutoma.jasmine.core.domain.extensions.toZenkakuAlphabet
import net.pakutoma.jasmine.core.domain.extensions.toZenkakuKatakana
import net.pakutoma.jasmine.core.domain.flick.FlickThresholdShape
import net.pakutoma.jasmine.core.domain.flick.FlickTextPreviewListener
import net.pakutoma.jasmine.core.domain.flick.MutableRuntimeGestureSettingsSource
import net.pakutoma.jasmine.core.domain.flick.RuntimeGestureSettings
import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.listener.FlickListener
import net.pakutoma.jasmine.core.domain.listener.KeyTouchCancelListener
import net.pakutoma.jasmine.core.domain.listener.KeyTouchCancelReason
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalette
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.core.domain.physical_keyboard.FloatingCandidateTailResolver
import net.pakutoma.jasmine.core.domain.physical_keyboard.KanaDakutenComposer
import net.pakutoma.jasmine.core.domain.physical_keyboard.PhysicalKanaMapper
import net.pakutoma.jasmine.core.domain.physical_keyboard.PhysicalKeyboardInputMode
import net.pakutoma.jasmine.core.domain.state.GestureType
import net.pakutoma.jasmine.core.domain.state.InputMode
import net.pakutoma.jasmine.core.domain.state.TwoStateNumberReturnTarget
import net.pakutoma.jasmine.core.domain.state.toInputMode
import net.pakutoma.jasmine.core.domain.state.toTwoStateNumberReturnTargetOrNull
import net.pakutoma.jasmine.core.domain.window.getScreenHeight
import net.pakutoma.jasmine.symbol_keyboard.data.clicked_symbol.ClickedSymbol
import net.pakutoma.jasmine.symbol_keyboard.data.emoji.Emoji
import net.pakutoma.jasmine.symbol_keyboard.data.emoticon.Emoticon
import net.pakutoma.jasmine.symbol_keyboard.data.symbol.Symbol
import net.pakutoma.jasmine.symbol_keyboard.listeners.DeleteButtonSymbolViewClickListener
import net.pakutoma.jasmine.symbol_keyboard.listeners.ReturnToTenKeyButtonClickListener
import net.pakutoma.jasmine.symbol_keyboard.listeners.SymbolRecyclerViewItemClickListener
import net.pakutoma.jasmine.symbol_keyboard.listeners.SymbolRecyclerViewItemLongClickListener
import net.pakutoma.jasmine.BuildConfig
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_ENGLISH
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_ENGLISH_TYPO
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_ERA
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_LEARNED_DICTIONARY
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_TIME
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_USER_DICTIONARY
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.converter.candidate.CandidateConversionSegment
import net.pakutoma.jasmine.converter.candidate.ExactInputCandidatePromotionPolicy
import net.pakutoma.jasmine.converter.candidate.JasmineCandidateFinalizer
import net.pakutoma.jasmine.converter.engine.EnglishEngine
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineCompletionReranker
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineConversionDraftConverter
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineConversionRuntime
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelStorage
import net.pakutoma.jasmine.converter.engine.PredictionConfig
import net.pakutoma.jasmine.converter.session.CandidateQueryMode
import net.pakutoma.jasmine.converter.session.KanaKanjiConversionSession
import net.pakutoma.jasmine.converter.session.KanaKanjiQueryRequest
import net.pakutoma.jasmine.converter.session.KanaKanjiQueryResult
import net.pakutoma.jasmine.databinding.MainLayoutBinding
import net.pakutoma.jasmine.dictionary_override.DictionaryBinaryReader
import net.pakutoma.jasmine.dictionary_override.DictionaryCategory
import net.pakutoma.jasmine.dictionary_override.DictionaryOverrideStore
import net.pakutoma.jasmine.ime_service.adapters.FloatingCandidateListAdapter
import net.pakutoma.jasmine.ime_service.adapters.GridSpacingItemDecoration
import net.pakutoma.jasmine.ime_service.adapters.SuggestionAdapter
import net.pakutoma.jasmine.ime_service.candidate.CandidateStripContent
import net.pakutoma.jasmine.ime_service.candidate.CandidateStripContentResolver
import net.pakutoma.jasmine.ime_service.candidate.CandidateStripInputState
import net.pakutoma.jasmine.ime_service.candidate.JasminePredictionGatePolicy
import net.pakutoma.jasmine.ime_service.candidate.CandidateRefreshCoordinator
import net.pakutoma.jasmine.ime_service.candidate.CandidateRefreshTransitionPolicy
import net.pakutoma.jasmine.ime_service.candidate.CandidateRequestToken
import net.pakutoma.jasmine.ime_service.candidate.CandidateRequestTracker
import net.pakutoma.jasmine.ime_service.clipboard.ClipboardUtil
import net.pakutoma.jasmine.ime_service.extensions.containsHentaigana
import net.pakutoma.jasmine.ime_service.extensions.correctReading
import net.pakutoma.jasmine.ime_service.extensions.getCurrentInputTypeForIME2
import net.pakutoma.jasmine.ime_service.extensions.getLastCharacterAsString
import net.pakutoma.jasmine.ime_service.extensions.getQWERTYReturnTextInEn
import net.pakutoma.jasmine.ime_service.extensions.getQWERTYReturnTextInJp
import net.pakutoma.jasmine.ime_service.extensions.hasNoSuggestionsFlag
import net.pakutoma.jasmine.ime_service.extensions.isAllEnglishLetters
import net.pakutoma.jasmine.ime_service.extensions.isAllHiraganaWithSymbols
import net.pakutoma.jasmine.ime_service.extensions.isPassword
import net.pakutoma.jasmine.ime_service.floating_view.BubbleTextView
import net.pakutoma.jasmine.ime_service.floating_view.FloatingDockListener
import net.pakutoma.jasmine.ime_service.floating_view.FloatingDockView
import net.pakutoma.jasmine.ime_service.flick_preview.ComposingTextArbiter
import net.pakutoma.jasmine.ime_service.flick_preview.FlickInputPreviewCoordinator
import net.pakutoma.jasmine.ime_service.flick_preview.FlickPreviewContext
import net.pakutoma.jasmine.ime_service.flick_preview.FlickPreviewSource
import net.pakutoma.jasmine.ime_service.input_behavior.DirectCommitHandler
import net.pakutoma.jasmine.ime_service.input_behavior.InputBehaviorResolver
import net.pakutoma.jasmine.ime_service.input_behavior.KeyInputBehaviorDispatcher
import net.pakutoma.jasmine.ime_service.input_behavior.ResolvedInputBehavior
import net.pakutoma.jasmine.ime_service.input_behavior.RuntimeInputBehaviorPolicy
import net.pakutoma.jasmine.ime_service.input_behavior.RuntimeInputBehaviorSafetyState
import net.pakutoma.jasmine.ime_service.input_behavior.TypeNullInputBehaviorSetting
import net.pakutoma.jasmine.ime_service.models.CandidateEvaluationResult
import net.pakutoma.jasmine.ime_service.models.CandidateShowFlag
import net.pakutoma.jasmine.ime_service.models.SymbolKeyboardState
import net.pakutoma.jasmine.ime_service.romaji_kana.RomajiKanaConverter
import net.pakutoma.jasmine.ime_service.state.InputTypeForIME
import net.pakutoma.jasmine.ime_service.surface.CandidateStripController
import net.pakutoma.jasmine.ime_service.surface.KeyboardSurfaceController
import net.pakutoma.jasmine.ime_service.surface.PhysicalKeyboardOverlayController
import net.pakutoma.jasmine.learning.LearningEligibilityPolicy
import net.pakutoma.jasmine.learning.database.LearnedPosPairs
import net.pakutoma.jasmine.learning.session.ConversionLearningSession
import net.pakutoma.jasmine.learning.session.LearningFragment
import net.pakutoma.jasmine.ng_word.database.NgWord
import net.pakutoma.jasmine.physical_keyboard.shortcut.PhysicalKeyboardShortcutAction
import net.pakutoma.jasmine.physical_keyboard.shortcut.PhysicalKeyboardShortcutContext
import net.pakutoma.jasmine.physical_keyboard.shortcut.PhysicalShortcutMatcher
import net.pakutoma.jasmine.physical_keyboard.shortcut.database.PhysicalKeyboardShortcutItem
import net.pakutoma.jasmine.repository.ClickedSymbolRepository
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.NgWordRepository
import net.pakutoma.jasmine.repository.PhysicalKeyboardShortcutRepository
import net.pakutoma.jasmine.repository.RomajiMapRepository
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.symbol_keyboard.CustomSymbolKeyboardView
import net.pakutoma.jasmine.tenkey.TenKey
import net.pakutoma.jasmine.tenkey.number_panel.NumberSymbolPanelView
import net.pakutoma.jasmine.tenkey.extensions.getDakutenFlickLeft
import net.pakutoma.jasmine.tenkey.extensions.getDakutenFlickRight
import net.pakutoma.jasmine.tenkey.extensions.getDakutenFlickTop
import net.pakutoma.jasmine.tenkey.extensions.getDakutenSmallChar
import net.pakutoma.jasmine.tenkey.extensions.getNextInputChar
import net.pakutoma.jasmine.tenkey.extensions.getNextReturnInputChar
import net.pakutoma.jasmine.tenkey.extensions.isHiragana
import net.pakutoma.jasmine.tenkey.extensions.isLatinAlphabet
import net.pakutoma.jasmine.tenkey.extensions.toggleDakutenWithSeion
import net.pakutoma.jasmine.tenkey.extensions.toggleHandakutenWithSeion
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.BreakIterator
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.Executors
import java.util.regex.Pattern
import javax.inject.Inject
import kotlin.coroutines.resume
import androidx.appcompat.R as AppCompatR
import com.google.android.material.R as MaterialR

@AndroidEntryPoint
class IMEService : InputMethodService(), LifecycleOwner, InputConnection,
    InputManager.InputDeviceListener {

    private sealed class CandidateLongPressAction {
        object ForgetLearnedEntry : CandidateLongPressAction()
        object HideWord : CandidateLongPressAction()

        object Close : CandidateLongPressAction()
    }

    @Inject
    lateinit var appPreference: AppPreference

    @Inject
    lateinit var inputMethodManager: InputMethodManager

    @Inject
    lateinit var kanaKanjiEngine: KanaKanjiEngine

    @Inject
    lateinit var dictionaryOverrideStore: DictionaryOverrideStore

    @Inject
    lateinit var dictionaryBinaryReader: DictionaryBinaryReader

    @Inject
    lateinit var englishEngine: EnglishEngine

    @Inject
    lateinit var learnRepository: LearnRepository

    @Inject
    lateinit var userDictionaryRepository: UserDictionaryRepository

    @Inject
    lateinit var clickedSymbolRepository: ClickedSymbolRepository

    @Inject
    lateinit var romajiMapRepository: RomajiMapRepository

    @Inject
    lateinit var ngWordRepository: NgWordRepository

    @Inject
    lateinit var physicalKeyboardShortcutRepository: PhysicalKeyboardShortcutRepository

    @Inject
    lateinit var clipboardUtil: ClipboardUtil

    private var romajiConverter: RomajiKanaConverter? = null

    private var tenkeyUseThreeStateKeyboard: Boolean = true
    private var numberPanelReturnTarget: TwoStateNumberReturnTarget =
        TwoStateNumberReturnTarget.Japanese
    private var tenkeyKeymapGuideSettings = ModeKeymapGuideSettings()

    private lateinit var keyboardSurfaceController: KeyboardSurfaceController
    private lateinit var candidateStripController: CandidateStripController
    private val physicalKeyboardOverlayController = PhysicalKeyboardOverlayController(
        pageSize = PAGE_SIZE,
    )

    private val suggestionAdapter: SuggestionAdapter?
        get() = if (::candidateStripController.isInitialized) candidateStripController.suggestionAdapter else null
    private val suggestionAdapterFull: SuggestionAdapter?
        get() = if (::candidateStripController.isInitialized) candidateStripController.suggestionAdapterFull else null
    private val listAdapter: FloatingCandidateListAdapter
        get() = physicalKeyboardOverlayController.listAdapter

    private val editorConnectionReadMutex = Mutex()

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val ioScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val kanaKanjiConversionDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(
            {
                Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
                runnable.run()
            },
            "KanaKanjiConversion",
        ).apply { isDaemon = true }
    }.asCoroutineDispatcher()
    // JasmineConversion の表 (アプリ専用内部ストレージ noBackupFilesDir/jasmine_conversion)。最初に呼んだときに変換のスレッドで読む
    private val jasmineConversionRuntimeDelegate = lazy {
        JasmineConversionRuntime(JasmineModelStorage.runtimeModelDir(this), assets)
    }
    private val jasmineConversionRuntime: JasmineConversionRuntime by jasmineConversionRuntimeDelegate
    @Volatile
    private var jasmineConversionEnabled: Boolean = true
    @Volatile
    private var jasminePredictionEnabled: Boolean = true
    private val mainHandler = Handler(Looper.getMainLooper())
    private val runtimeGestureSettingsSource = MutableRuntimeGestureSettingsSource(
        RuntimeGestureSettings()
    )
    private lateinit var runtimeInputSharedPreferences: SharedPreferences
    private var runtimeInputPreferenceListenerRegistered = false
    private val runtimeInputPreferenceKeys = setOf(
        AppPreference.FLICK_SENSITIVITY_KEY,
        AppPreference.FLICK_THRESHOLD_SHAPE_KEY,
        AppPreference.FLICK_EDITOR_PREVIEW_KEY,
        AppPreference.TENKEY_KEYMAP_GUIDE_JAPANESE_KEY,
        AppPreference.TENKEY_KEYMAP_GUIDE_ENGLISH_KEY,
        AppPreference.TENKEY_KEYMAP_GUIDE_NUMBER_KEY
    )
    private val runtimeInputPreferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                AppPreference.JASMINE_MODEL_GENERATION_KEY -> {
                    if (jasmineConversionRuntimeDelegate.isInitialized()) {
                        jasmineConversionRuntime.reload()
                    }
                }
                AppPreference.JASMINE_CONVERSION_ENABLE_KEY -> {
                    jasmineConversionEnabled = appPreference.jasmine_conversion_enable_preference
                }
                AppPreference.JASMINE_PREDICTION_ENABLE_KEY -> {
                    jasminePredictionEnabled = appPreference.jasmine_prediction_enable_preference
                }
                else -> if (key != null && key in runtimeInputPreferenceKeys) {
                    runOnMainThread {
                        syncRuntimeInputPreferences()
                    }
                }
            }
        }

    private fun assertMainThread(functionName: String) {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "$functionName must be called on the main thread."
        }
    }

    private fun runOnMainThread(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post {
                action()
            }
        }
    }

    private fun setSuggestionAdapterSuggestionsOnMain(candidates: List<Candidate>) {
        runOnMainThread {
            measureDebugSection("IMEService.setSuggestionAdapterSuggestionsOnMain") {
                candidateStripController.currentCandidates = candidates
                if (candidates.isNotEmpty() || candidateStripController.currentFullCandidates.isEmpty()) {
                    candidateStripController.currentFullCandidates = candidates
                }
                refreshCandidateStripContent()
            }
        }
    }

    private fun setSuggestionAdaptersOnMain(
        candidates: List<Candidate>,
        fullCandidates: List<Candidate> = candidates
    ) {
        runOnMainThread {
            measureDebugSection("IMEService.setSuggestionAdaptersOnMain") {
                candidateStripController.currentCandidates = candidates
                candidateStripController.currentFullCandidates = fullCandidates
                refreshCandidateStripContent()
            }
        }
    }

    private suspend fun updateSuggestionAdaptersOnMain(
        candidates: List<Candidate>,
        insertString: String,
        fullCandidates: List<Candidate> = candidates,
        token: CandidateRequestToken? = null,
    ) = measureDebugStage("IMEService.updateSuggestionAdaptersOnMain") {
        withContext(Dispatchers.Main.immediate) {
            if (!shouldApplyCandidateResult(insertString, token)) return@withContext
            candidateStripController.currentCandidates = candidates
            candidateStripController.currentFullCandidates = fullCandidates
            refreshCandidateStripContent()
        }
    }

    private fun currentSuggestionColumnNum(isPortrait: Boolean): String =
        if (isPortrait) {
            candidateColumns ?: "1"
        } else {
            candidateColumnsLandscape ?: "1"
        }

    private fun refreshCandidateStripContent(
        candidatesShown: Boolean = candidatesShownForCandidateStrip,
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnMainThread {
                refreshCandidateStripContent(
                    candidatesShown = candidatesShown,
                )
            }
            return
        }
        val isPortrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        candidateStripController.submitCurrentContent(
            mainView = mainLayoutBinding,
            candidatesShown = candidatesShown,
            inputStringEmpty = inputString.value.isEmpty(),
            tailEmpty = stringInTail.get().isEmpty(),
            symbolKeyboardShown = keyboardSymbolViewState.value.isShown,
            isPortrait = isPortrait,
            columnNum = currentSuggestionColumnNum(isPortrait),
        )
    }

    private suspend fun updateFloatingCandidatesOnMain(
        candidates: List<CandidateItem>,
        insertString: String,
        highlightedAbsoluteIndex: Int? = null
    ) {
        withContext(Dispatchers.Main.immediate) {
            if (!shouldApplyCandidateResult(insertString)) return@withContext
            updateSuggestionsForFloatingCandidate(
                suggestions = candidates,
                highlightedAbsoluteIndex = highlightedAbsoluteIndex
            )
        }
    }

    @Volatile
    private var lastAppliedDictionaryOverrideRevision: Long = Long.MIN_VALUE

    @Volatile
    private var dictionaryOverrideApplyJob: Job? = null

    private var cachedEmoji: List<Emoji>? = null
    private var cachedEmoticons: List<Emoticon>? = null
    private var cachedSymbols: List<Symbol>? = null
    private var cachedClickedSymbolHistory: List<ClickedSymbol>? = null

    private var mainLayoutBinding: MainLayoutBinding? = null
    private var isInputViewActive: Boolean = false
    private val _inputString = MutableStateFlow("")
    private val inputString = _inputString.asStateFlow()
    private var stringInTail = AtomicReference("")
    private var functionKeyConversionSource: String? = null
    private var suppressedSelectionCleanupCount = 0
    private var preservePreEditOnNextSelectionUpdate: String? = null
    private val _dakutenPressed = MutableStateFlow(false)
    private val candidateRefreshCoordinator = CandidateRefreshCoordinator()
    private val candidateRefreshRequests = candidateRefreshCoordinator.requests
    private val deleteLongPressConversionGate = DeleteLongPressConversionGate()
    private var defaultInputFinalizeJob: Job? = null
    private val _suggestionViewStatus = MutableStateFlow(true)
    private val suggestionViewStatus = _suggestionViewStatus.asStateFlow()
    private val _keyboardSymbolViewState = MutableStateFlow(SymbolKeyboardState())
    private val keyboardSymbolViewState: StateFlow<SymbolKeyboardState> =
        _keyboardSymbolViewState.asStateFlow()
    private val _isNumberSymbolPanelShown = MutableStateFlow(false)
    private val isNumberSymbolPanelShown = _isNumberSymbolPanelShown.asStateFlow()
    private val _physicalKeyboardEnable = MutableSharedFlow<Boolean>(replay = 1)
    private val physicalKeyboardEnable: SharedFlow<Boolean> = _physicalKeyboardEnable

    private var currentInputType: InputTypeForIME = InputTypeForIME.Text
    private var baselineInputBehavior: ResolvedInputBehavior = ResolvedInputBehavior.COMPOSING_TEXT
    private var currentInputBehavior: ResolvedInputBehavior = ResolvedInputBehavior.COMPOSING_TEXT
    private val inputBehaviorResolver by lazy {
        InputBehaviorResolver {
            TypeNullInputBehaviorSetting.DEFAULT
        }
    }
    private val directCommitHandler = DirectCommitHandler()
    private val keyInputBehaviorDispatcher = KeyInputBehaviorDispatcher(directCommitHandler)
    private val lastFlickConvertedNextHiragana = AtomicBoolean(false)
    private val isContinuousTapInputEnabled = AtomicBoolean(false)
    private val englishSpaceKeyPressed = AtomicBoolean(false)
    private var suggestionClickNum = 0
    private val isHenkan = AtomicBoolean(false)
    private var isFlickOnlyMode: Boolean? = true
    private var flickEditorPreviewPreference: Boolean = false
    private var flickPreviewEditorSessionId: Long = 0L
    private val composingTextArbiter = ComposingTextArbiter(
        writeComposingText = { text, cursorPosition ->
            currentInputConnection?.setComposingText(text, cursorPosition) ?: false
        },
        finishComposingText = {
            currentInputConnection?.finishComposingText() ?: false
        },
        copyText = { text -> SpannableString(text) },
    )
    private val flickInputPreviewCoordinator = FlickInputPreviewCoordinator(
        composingTextArbiter = composingTextArbiter,
        createPreviewText = ::createFlickPreviewComposingText,
    )
    private val tenKeyFlickTextPreviewListener = FlickTextPreviewListener { event ->
        flickInputPreviewCoordinator.onEvent(
            event = event,
            context = currentFlickPreviewContext(FlickPreviewSource.TENKEY),
        )
    }
    private var delayTime: Int? = 1000
    private var isLearnDictionaryMode: Boolean? = false
    private var isUserDictionaryEnable: Boolean? = false
    private var suppressHentaiganaCandidates: Boolean = true
    private var hankakuPreference: Boolean? = true
    private var nBest: Int? = 4
    private var conversionBeamWidth: Int = 20
    private var flickSensitivityPreferenceValue: Int? = 20
    private var flickThresholdShapePreferenceValue: FlickThresholdShape =
        FlickThresholdShape.Radial
    private var showCandidateInPasswordPreference: Boolean? = true
    private var candidatesShownForCandidateStrip: Boolean = false
    private var candidateViewHeightPreferenceValue: Int? = 46
    private var candidateViewLandScapeHeightPreferenceValue: Int? = 30

    private var keyboardThemeMode: String? = "default"
    private var keyboardColorScheme: String = JasmineThemePalettePolicy.COLOR_SCHEME_JASMINE

    private var enableTypoCorrectionJapaneseFlickKeyboardPreference: Boolean? = false

    @Deprecated(
        message = "Use the new input key type management system instead. This field is kept only for backward compatibility."
    )
    private var candidateColumns: String? = "1"
    private var candidateColumnsLandscape: String? = "1"
    private var candidateViewHeight: String? = "2"
    private var predictionConfig: PredictionConfig = PredictionConfig()
    private var kanaKanjiConversionSession: KanaKanjiConversionSession? = null
    private val jasmineLeftContextCache = JasmineLeftContextCache(JASMINE_CONVERSION_LEFT_CONTEXT_CHARS)
    private val candidateRequestTracker = CandidateRequestTracker()
    private var isNgWordEnable: Boolean? = false
    private var deleteKeyHighLight: Boolean? = true

    private var learnFirstCandidateDictionaryPreference: Boolean? = false
    private var learnDictionaryAllowMixedSymbolsNumbersPreference: Boolean = true
    private var enablePredictionSearchLearnDictionaryPreference: Boolean? = false
    private var learnPredictionPreference: Int? = 4
    private var learnDictionaryPredictionCandidateLimit: Int = 4
    private val conversionLearningSession = ConversionLearningSession()

    private var customRomajiZenkakuConversionEnablePreference: Boolean? = true

    private var enableTypoCorrectionJapaneseFlickKeyboardOffsetScorePreference: Int? = 3000

    private val _ngWordsList = MutableStateFlow<List<NgWord>>(emptyList())
    private val ngWordsList: StateFlow<List<NgWord>> = _ngWordsList
    private val _ngPattern = MutableStateFlow("".toRegex())
    private val ngPattern: StateFlow<Regex> = _ngPattern
    private var isPrivateMode = false
    private var incognitoModeDetectionPreference: Boolean = true
    private var showLearnedCandidatesInIncognitoPreference: Boolean = true

    private var keyboardContainer: FrameLayout? = null

    private var numberKeyboardRenderJob: Job? = null

    private var currentNightMode: Int = 0

    private lateinit var lifecycleRegistry: LifecycleRegistry

    private lateinit var inputManager: InputManager

    private val cachedSpaceDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.baseline_space_bar_24
        )
    }
    private val cachedLogoDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.language_24dp
        )
    }
    private val cachedKanaDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(applicationContext, net.pakutoma.jasmine.core.R.drawable.kana_small)
    }

    private val cachedNumberDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.number_small
        )
    }

    private val cachedArrowDropDownDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.outline_arrow_drop_down_24
        )
    }

    private val cachedArrowDropUpDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.outline_arrow_drop_up_24
        )
    }

    private val cachedArrowRightDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.baseline_arrow_right_alt_24
        )
    }

    private val cachedReturnDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.baseline_keyboard_return_24
        )
    }

    private val cachedTabDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.keyboard_tab_24px
        )
    }

    private val cachedCheckDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.baseline_check_24
        )
    }

    private val cachedSearchDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.baseline_search_24
        )
    }

    private val cachedEnglishDrawable: Drawable? by lazy {
        ContextCompat.getDrawable(
            applicationContext, net.pakutoma.jasmine.core.R.drawable.english_small
        )
    }

    companion object {
        private const val DEFAULT_DELAY_MS = 1000L
        private const val JASMINE_CONVERSION_LEFT_CONTEXT_CHARS = 100
        private const val PAGE_SIZE: Int = 5

        private val passwordTypes = setOf(
            InputTypeForIME.TextWebPassword,
            InputTypeForIME.TextPassword,
            InputTypeForIME.NumberPassword,
            InputTypeForIME.TextVisiblePassword,
        )

        private val passwordTypesWithOutNumber = setOf(
            InputTypeForIME.TextWebPassword,
            InputTypeForIME.TextPassword,
            InputTypeForIME.TextVisiblePassword,
        )

        private val numberTypes = setOf(
            InputTypeForIME.Number,
            InputTypeForIME.NumberDecimal,
            InputTypeForIME.NumberPassword,
            InputTypeForIME.NumberSigned,
            InputTypeForIME.Phone,
            InputTypeForIME.Date,
            InputTypeForIME.Datetime,
            InputTypeForIME.Time,
        )

    }

    private var currentPage: Int = 0
    private var currentHighlightIndex: Int = RecyclerView.NO_POSITION
    private var fullSuggestionsList: List<CandidateItem> = emptyList()

    private var initialCursorDetectInFloatingCandidateView = false
    private var initialCursorXPosition: Int = 0

    private var physicalKeyboardFloatingXPosition = 200
    private var physicalKeyboardFloatingYPosition = 150

    private var dismissJob: Job? = null

    private var hasHardwareKeyboardConnected: Boolean? = false
    private var currentEnterKeyIndex: Int = 0 // 0:改行, 1:確定,
    private var currentDakutenKeyIndex: Int = 0 // 0:^_^, 1:゛゜
    private var currentSpaceKeyIndex: Int = 0 // 0: Space, 1: Convert
    private var currentKatakanaKeyIndex: Int = 0 // 0: SiwtchToNumber, 1: Katakana
    private var currentInputModeForSession: InputMode = InputMode.ModeJapanese

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var systemBottomInset = 0

    private var suppressSuggestions: Boolean = false

    private var countToggleKatakana = 0

    private var hardKeyboardShiftPressd = false
    private var physicalKeyboardInputMode: PhysicalKeyboardInputMode =
        PhysicalKeyboardInputMode.ROMAJI
    private var physicalKeyboardShortcuts: List<PhysicalKeyboardShortcutItem> = emptyList()

    private var isDefaultRomajiHenkanMap = false

    private var addUserDictionaryPopup: PopupWindow? = null

    private var filteredCandidateList: List<Candidate>? = emptyList()
    private var pendingCandidateDisplayInput: String = ""

    private data class KeyboardSurface(
        val rootView: View,
        val keyboardView: TenKey?,
        val numberSymbolPanel: NumberSymbolPanelView?,
        val suggestionRecyclerView: RecyclerView?,
        val symbolKeyboard: CustomSymbolKeyboardView?
    )

    override fun onCreate() {
        super.onCreate()
        Timber.d("onCreate")
        lifecycleRegistry = LifecycleRegistry(this)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        runtimeInputSharedPreferences =
            PreferenceManager.getDefaultSharedPreferences(applicationContext)
        runtimeInputSharedPreferences.registerOnSharedPreferenceChangeListener(
            runtimeInputPreferenceListener
        )
        runtimeInputPreferenceListenerRegistered = true
        syncRuntimeInputPreferences()


        keyboardSurfaceController = KeyboardSurfaceController(
            context = this,
            onCollapseExpandedCandidates = {
                _suggestionViewStatus.update { true }
            },
        )
        candidateStripController = CandidateStripController(
            context = this,
            assertMainThread = ::assertMainThread,
        )
        candidateStripController.initializeAdapters(
            onMainListUpdated = {
                runOnMainThread {
                    updateMainCandidateStripAfterListUpdated()
                }
            },
            onMainStartAnchoredContentCommitted = {
                runOnMainThread {
                    anchorActiveSuggestionStripStartForLeadingContent()
                }
            },
        )
        currentNightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK

        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager
        inputManager.registerInputDeviceListener(this, null)
        listAdapter.onSuggestionClicked = { suggestion: CandidateItem ->
            val tail = FloatingCandidateTailResolver.resolveTail(
                originalInput = inputString.value,
                selectedCandidateLength = suggestion.length.toInt()
            )
            stringInTail.set(tail)
            if (tail.isNotEmpty()) {
                commitText(suggestion.word, 1)
                finishComposingText()
                updateSuggestionsForFloatingCandidate(emptyList())
                _inputString.update { tail }
                listAdapter.updateHighlightPosition(RecyclerView.NO_POSITION)
                currentHighlightIndex = RecyclerView.NO_POSITION
                scope.launch {
                    delay(64)
                    floatingCandidateNextItem(insertString = tail)
                }
            } else {
                commitText(suggestion.word, 1)
                finishComposingText()
                updateSuggestionsForFloatingCandidate(emptyList())
                _inputString.update { "" }
                listAdapter.updateHighlightPosition(RecyclerView.NO_POSITION)
                currentHighlightIndex = RecyclerView.NO_POSITION
            }
        }
        listAdapter.onPagerClicked = {
            goToNextPageForFloatingCandidate()
        }
        ioScope.launch {
            physicalKeyboardShortcutRepository.ensureDefaultShortcuts()
        }
    }

    override fun onCreateInputView(): View? {
        Timber.d("onCreateInputView")
        // もしコンテナがすでに存在している場合、システムが再追加できるように
        // 古い親から切り離す。
        keyboardContainer?.let {
            (it.parent as? ViewGroup)?.removeView(it)
        }

        // もしコンテナがまだ一度も作成されていない場合（初回起動時）のみ、
        // 作成とセットアップを行う。
        if (keyboardContainer == null) {
            keyboardContainer = FrameLayout(this)

            // コンテナの内部にキーボードのUIをセットアップする
            setupKeyboardView()
            // 初回のみ実行したい他のセットアップ処理

            mainLayoutBinding?.let { mainView ->
                if (lifecycle.currentState == Lifecycle.State.CREATED) {
                    startScope(mainView)
                } else {
                    scope.coroutineContext.cancelChildren()
                    startScope(mainView)
                }
            }
        } else {
            scope.coroutineContext.cancelChildren()
            mainLayoutBinding?.let { mainView ->
                rebindMainKeyboardInputListeners(mainView)
                scheduleMainKeyboardInputListenerRebind(mainView)
                startScope(mainView)
            }
        }
        return keyboardContainer
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        jasmineLeftContextCache.invalidate()
        flickPreviewEditorSessionId += 1L
        // When restarting in the same field, restore any active flick preview to the canonical
        // composing text before resetting session state so finishComposingText() does not commit
        // an unconfirmed preview character. Skip restoring when switching to a different field
        // (restarting == false), because currentInputConnection already points to the new editor.
        if (restarting) {
            flickInputPreviewCoordinator.cancel(restore = true)
        }
        flickInputPreviewCoordinator.resetForEditorSession()
        Timber.d("onStartInput: ${Build.MANUFACTURER}")
        Timber.d("onUpdate onStartInput called $restarting ${attribute?.imeOptions}")
        resetAllFlags()
        // Mirror Mozc's onStartInput behavior: when an editor restarts input (e.g. a browser or
        // WebView calling restartInput() mid-composition), InputMethodService skips
        // onFinishInput(), so the attached field can still hold an open composing span.
        // Finish composing text after resetting IME state so the next setComposingText() does
        // not overwrite the leftover composing text.
        finishComposingText()
        candidatesShownForCandidateStrip = false
        physicalKeyboardFloatingXPosition = 200
        physicalKeyboardFloatingYPosition = 150
        _suggestionViewStatus.update { true }
        val preferences = ImePreferencesSnapshot.from(
            appPreference = appPreference,
        )
        applyImePreferences(preferences)
        startKanaKanjiConversionSession()
        resetKeyboard()
        initializeMozcDictionaries(preferences)
        refreshCandidateStripContent()
    }

    private fun startKanaKanjiConversionSession() {
        kanaKanjiConversionSession = KanaKanjiConversionSession(engine = kanaKanjiEngine)
        candidateRequestTracker.restart()
        candidateRefreshCoordinator.restart()
    }

    /**
     * Keeps settings that users expect to take effect immediately in sync with every
     * already-inflated keyboard surface. The same AppPreference keys used by the settings
     * screen are read here; no second preference store is involved.
     */
    private fun syncRuntimeInputPreferences() {
        assertMainThread("syncRuntimeInputPreferences")

        val sensitivity = (appPreference.flick_sensitivity_preference ?: 20).coerceIn(1, 200)
        val thresholdShape = FlickThresholdShape.Radial

        flickSensitivityPreferenceValue = sensitivity
        flickThresholdShapePreferenceValue = thresholdShape
        flickEditorPreviewPreference = false
        tenkeyKeymapGuideSettings = ModeKeymapGuideSettings(
            japanese = appPreference.tenkey_keymap_guide_layout ?: false,
            english = appPreference.tenkey_keymap_guide_english,
            number = appPreference.tenkey_keymap_guide_number
        )
        runtimeGestureSettingsSource.update(
            flickSensitivity = sensitivity,
            flickThresholdShape = thresholdShape
        )

        mainLayoutBinding?.apply {
            keyboardView.setFlickSensitivityValue(sensitivity)
            keyboardView.setFlickThresholdShape(thresholdShape)
            keyboardView.setFlickGuideEnabled(
                japaneseEnabled = tenkeyKeymapGuideSettings.japanese,
                englishEnabled = tenkeyKeymapGuideSettings.english,
                numberEnabled = tenkeyKeymapGuideSettings.number
            )
        }
    }

    private fun applyImePreferences(preferences: ImePreferencesSnapshot) {
        predictionConfig = preferences.predictionConfig
        isFlickOnlyMode = preferences.isFlickOnlyMode
        flickEditorPreviewPreference = preferences.flickEditorPreviewPreference
        delayTime = preferences.delayTime
        isLearnDictionaryMode = preferences.isLearnDictionaryMode
        incognitoModeDetectionPreference = preferences.incognitoModeDetectionPreference
        showLearnedCandidatesInIncognitoPreference =
            preferences.showLearnedCandidatesInIncognitoPreference
        isUserDictionaryEnable = preferences.isUserDictionaryEnable
        listOfNotNull(suggestionAdapter, suggestionAdapterFull).forEach { adapter ->
            adapter.setShowDictionaryCandidateLabels(preferences.showDictionaryCandidateLabels)
        }
        suppressHentaiganaCandidates = preferences.suppressHentaiganaCandidates
        jasmineConversionEnabled = preferences.jasmineConversionEnabled
        jasminePredictionEnabled = preferences.jasminePredictionEnabled
        hankakuPreference = preferences.hankakuPreference
        nBest = preferences.nBest
        conversionBeamWidth = preferences.conversionBeamWidth
        flickSensitivityPreferenceValue = preferences.flickSensitivityPreferenceValue
        flickThresholdShapePreferenceValue = FlickThresholdShape.fromPreferenceValue(
            preferences.flickThresholdShapePreferenceValue
        )
        showCandidateInPasswordPreference = preferences.showCandidateInPasswordPreference
        isNgWordEnable = preferences.isNgWordEnable
        deleteKeyHighLight = preferences.deleteKeyHighLight
        candidateColumns = preferences.candidateColumns
        candidateColumnsLandscape = preferences.candidateColumnsLandscape
        tenkeyUseThreeStateKeyboard = preferences.tenkeyUseThreeStateKeyboard
        tenkeyKeymapGuideSettings = ModeKeymapGuideSettings(
            japanese = preferences.tenkeyJapaneseKeymapGuide,
            english = preferences.tenkeyEnglishKeymapGuide,
            number = preferences.tenkeyNumberKeymapGuide
        )
        physicalKeyboardInputMode =
            PhysicalKeyboardInputMode.fromPreferenceValue(preferences.physicalKeyboardInputMode)
        candidateViewHeightPreferenceValue = preferences.candidateViewHeightPreferenceValue
        candidateViewLandScapeHeightPreferenceValue =
            preferences.candidateViewLandscapeHeightPreferenceValue
        keyboardThemeMode = preferences.keyboardThemeMode
        keyboardColorScheme = preferences.keyboardColorScheme
        learnFirstCandidateDictionaryPreference =
            preferences.learnFirstCandidateDictionaryPreference
        learnDictionaryAllowMixedSymbolsNumbersPreference =
            preferences.learnDictionaryAllowMixedSymbolsNumbersPreference
        enablePredictionSearchLearnDictionaryPreference =
            preferences.enablePredictionSearchLearnDictionaryPreference
        learnPredictionPreference = preferences.learnPredictionPreference
        learnDictionaryPredictionCandidateLimit =
            preferences.learnDictionaryPredictionCandidateLimit.coerceIn(1, 8)
        customRomajiZenkakuConversionEnablePreference =
            preferences.customRomajiZenkakuConversionEnablePreference
        enableTypoCorrectionJapaneseFlickKeyboardOffsetScorePreference =
            preferences.enableTypoCorrectionJapaneseFlickKeyboardOffsetScorePreference
        enableTypoCorrectionJapaneseFlickKeyboardPreference =
            preferences.enableTypoCorrectionJapaneseFlickKeyboardPreference

        refreshCandidateStripContent()
    }

    private fun initializeMozcDictionaries(@Suppress("UNUSED_PARAMETER") preferences: ImePreferencesSnapshot) {
        applyDictionaryOverrideRevisionIfNeeded()
    }

    private fun updateIncognitoModeState(editorInfo: EditorInfo?) {
        val detected = incognitoModeDetectionPreference &&
                editorInfo != null &&
                (editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
        isPrivateMode = detected
        val iconDrawable = if (detected) {
            ContextCompat.getDrawable(this, net.pakutoma.jasmine.core.R.drawable.incognito)
        } else {
            null
        }
        candidateStripController.updateIncognitoState(
            visible = detected,
            iconDrawable = iconDrawable,
        )
        refreshCandidateStripContent()
    }

    private fun userDictionaryRepositoryForConversion(): UserDictionaryRepository? =
        if (isUserDictionaryEnable == true) userDictionaryRepository else null

    private fun learnedRepositoryForSuggestion(): LearnRepository? {
        if (isLearnDictionaryMode != true) return null
        if (isPrivateMode && !showLearnedCandidatesInIncognitoPreference) return null
        return learnRepository
    }

    private fun applyDictionaryOverrideRevisionIfNeeded() {
        val currentRevision = dictionaryOverrideStore.currentRevision
        if (currentRevision == lastAppliedDictionaryOverrideRevision) return
        if (dictionaryOverrideApplyJob?.isActive == true) return

        dictionaryOverrideApplyJob = ioScope.launch {
            val revisionToApply = dictionaryOverrideStore.currentRevision
            val initialOptionalStateOnly =
                lastAppliedDictionaryOverrideRevision == Long.MIN_VALUE &&
                    !kanaKanjiEngine.isInitialOptionalDictionaryStateLoaded()
            val startedAt = System.nanoTime()
            val success = runCatching {
                if (initialOptionalStateOnly) {
                    kanaKanjiEngine.initializeOptionalDictionaryStateFromCurrentSources()
                } else {
                    kanaKanjiEngine.applyDictionaryOverrideState(applicationContext)
                    englishEngine.reloadDictionariesFromCurrentSources(
                        reader = dictionaryBinaryReader,
                    )
                }
            }.onFailure {
                Timber.w(it, "Failed to apply dictionary override revision $revisionToApply")
            }.isSuccess

            if (success && dictionaryOverrideStore.currentRevision == revisionToApply) {
                lastAppliedDictionaryOverrideRevision = revisionToApply
                if (initialOptionalStateOnly) {
                    Timber.d(
                        "Initial optional dictionary state loaded without core reload: " +
                            "elapsed_ms=${(System.nanoTime() - startedAt) / 1_000_000.0}"
                    )
                }
            }
        }
    }

    private fun currentJasmineThemePalette(): JasmineThemePalette =
        JasmineThemePalettePolicy.resolve(
            themeMode = keyboardThemeMode,
            currentNightMode = currentNightMode,
            colorScheme = keyboardColorScheme,
        )

    private fun applyJasminePaletteToCandidateAdapters(
        palette: JasmineThemePalette = currentJasmineThemePalette()
    ) {
        candidateStripController.applyPalette(palette)
    }

    private fun applyNormalKeyboardChrome(mainView: MainLayoutBinding) {
        keyboardSurfaceController.applyNormalKeyboardChrome(mainView, currentJasmineThemePalette())
    }

    private fun prepareNormalRootForPhysicalKeyboard(mainView: MainLayoutBinding) {
        keyboardSurfaceController.prepareNormalRootForPhysicalKeyboard(mainView)
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        jasmineLeftContextCache.invalidate()
        if (jasmineConversionRuntimeDelegate.isInitialized()) jasmineConversionRuntime.onStartInputView()
        flickInputPreviewCoordinator.cancel(restore = true)
        // The input view can restart without onStartInput() after returning from settings.
        // Re-read preferences that may change while the existing input session is retained.
        syncRuntimeInputPreferences()
        isInputViewActive = true
        // A hidden input view must not carry the previous candidate-display phase into
        // the next render. The editor can restart the view without onStartInput().
        candidatesShownForCandidateStrip = false
        keyboardSelectionPopupWindow?.dismiss()
        addUserDictionaryPopup?.dismiss()
        mainLayoutBinding?.let { mainView ->
            rebindMainKeyboardInputListeners(mainView)
            scheduleMainKeyboardInputListenerRebind(mainView)
        }
        _keyboardSymbolViewState.update { SymbolKeyboardState() }
        val hasPhysicalKeyboard = inputManager.inputDeviceIds.any { deviceId ->
            isDevicePhysicalKeyboard(inputManager.getInputDevice(deviceId))
        }
        setSuggestionAdapterSuggestionsOnMain(emptyList())
        candidateStripController.setCandidateTextSize(18.0f)
        val palette = currentJasmineThemePalette()
        applyJasminePaletteToCandidateAdapters(palette)
        mainLayoutBinding?.let { mainView ->
            keyboardSurfaceController.applyPalette(mainView, palette)
        }
        suggestionClickNum = 0
        setCurrentInputType(editorInfo)
        val isNumberInputType = currentInputType in numberTypes

        suppressSuggestions = if (showCandidateInPasswordPreference == true) {
            currentInputType.isPassword()
        } else {
            false
        }

        if (currentInputType in passwordTypesWithOutNumber) {
            Timber.d("current input type in OnStartView passwordTypesWithOutNumber: [$currentInputType] [$restarting]")
            setCurrentInputModeForSession(InputMode.ModeEnglish)
        } else if (isNumberInputType) {
            Timber.d("current input type in OnStartView number: [$currentInputType] [$restarting]")
            showNumberKeyboardForCurrentInputType()
        } else {
            Timber.d("current input type in OnStartView not password: [$currentInputType] [$restarting]")
            resetKeyboard()
        }

        mainLayoutBinding?.let { mainView ->
            if (!hasPhysicalKeyboard) {
                setKeyboardSizeSwitchKeyboard(mainView)
            } else {
                checkForPhysicalKeyboard(true)
            }
            mainView.apply {
                applyNormalKeyboardChrome(mainView)

                suggestionRecyclerView.isVisible = true
                suggestionVisibility.isVisible = false
                keyboardView.setFlickSensitivityValue(flickSensitivityPreferenceValue ?: 20)
                keyboardView.setFlickThresholdShape(flickThresholdShapePreferenceValue)
                keyboardView.setUseThreeStateKeyboard(tenkeyUseThreeStateKeyboard)
                keyboardView.setUseQwertyNumberWhenThreeStateOff(true)
                keyboardView.setNumberOnlyLocked(isNumberInputType)
                keyboardView.setOnQwertyNumberModeRequestedListener {
                    openNumberSymbolPanelFromTenKey()
                }
                val defaultLetterSize = when (currentInputModeForSession) {
                    InputMode.ModeJapanese -> 17f
                    InputMode.ModeEnglish -> 12f
                    InputMode.ModeNumber -> 16f
                    else -> 17f
                }
                keyboardView.setKeyLetterSize(defaultLetterSize)
                keyboardView.setBackgroundSmallLetterKey()

                keyboardView.setFlickGuideEnabled(
                    japaneseEnabled = tenkeyKeymapGuideSettings.japanese,
                    englishEnabled = tenkeyKeymapGuideSettings.english,
                    numberEnabled = tenkeyKeymapGuideSettings.number
                )

                numberSymbolPanel.resetToFirstPage()
                setDrawableToEnterKeyCorrespondingToImeOptions(mainView)
                suggestionRecyclerView.adapter = suggestionAdapter
                candidatesRowView.adapter = suggestionAdapterFull
                refreshCandidateStripContent(candidatesShown = false)
            }
            setMainSuggestionColumn(mainView)
        }
        updateIncognitoModeState(editorInfo)
        anchorActiveSuggestionStripStartIfLeadingContentExpected()
        if (hasPhysicalKeyboard) {
            physicalKeyboardOverlayController.setDockText("あ")
            ensurePhysicalKeyboardPopupWindows()
        }
        refreshBaselineInputBehaviorForCurrentKeyboard("start input keyboard layout settled")
    }

    override fun onWindowShown() {
        super.onWindowShown()
    }

    override fun onFinishInput() {
        jasmineLeftContextCache.invalidate()
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        if (jasmineConversionRuntimeDelegate.isInitialized()) jasmineConversionRuntime.onFinishInputView()
        jasmineLeftContextCache.invalidate()
        deleteLongPressConversionGate.forceReset()
        flickInputPreviewCoordinator.cancel(restore = false)
        candidateRequestTracker.invalidate()
        candidateRefreshCoordinator.invalidate()
        defaultInputFinalizeJob?.cancel()
        defaultInputFinalizeJob = null
        super.onFinishInputView(finishingInput)
        Timber.d("onUpdate onFinishInputView")
        isInputViewActive = false
        candidatesShownForCandidateStrip = false
        physicalKeyboardOverlayController.dismissAll(clearReferences = true)
    }

    override fun onWindowHidden() {
        finishDeleteKeyLongPressRepeat()
        flickInputPreviewCoordinator.cancel(restore = true)
        super.onWindowHidden()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (jasmineConversionRuntimeDelegate.isInitialized()) jasmineConversionRuntime.onTrimMemory(level)
    }

    override fun onDestroy() {
        if (jasmineConversionRuntimeDelegate.isInitialized()) jasmineConversionRuntime.onDestroy()
        jasmineLeftContextCache.invalidate()
        deleteLongPressConversionGate.forceReset()
        flickInputPreviewCoordinator.cancel(restore = false)
        Timber.d("onUpdate onDestroy")
        if (runtimeInputPreferenceListenerRegistered) {
            runtimeInputSharedPreferences.unregisterOnSharedPreferenceChangeListener(
                runtimeInputPreferenceListener
            )
            runtimeInputPreferenceListenerRegistered = false
        }
        isInputViewActive = false
        super.onDestroy()
        mainLayoutBinding?.apply {
            keyboardView.cancelTenKeyScope()
            keyboardSymbolView.release()
        }
        candidateStripController.release()
        keyboardSurfaceController.release()
        dismissJob = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        clearSymbols()
        physicalKeyboardOverlayController.release()
        keyboardSelectionPopupWindow = null
        hasHardwareKeyboardConnected = null
        filteredCandidateList = null
        isFlickOnlyMode = null
        delayTime = null
        isLearnDictionaryMode = null
        incognitoModeDetectionPreference = true
        showLearnedCandidatesInIncognitoPreference = true
        isUserDictionaryEnable = null
        suppressHentaiganaCandidates = true
        jasmineConversionEnabled = true
        jasminePredictionEnabled = true
        hankakuPreference = null
        nBest = null
        conversionBeamWidth = 20
        predictionConfig = PredictionConfig()
        flickSensitivityPreferenceValue = null
        flickThresholdShapePreferenceValue = FlickThresholdShape.Radial
        candidatesShownForCandidateStrip = false
        showCandidateInPasswordPreference = null
        candidateViewHeightPreferenceValue = null
        candidateViewLandScapeHeightPreferenceValue = null

        keyboardThemeMode = null
        keyboardColorScheme = JasmineThemePalettePolicy.COLOR_SCHEME_JASMINE

        romajiConverter = null
        candidateColumns = null
        candidateColumnsLandscape = null
        candidateViewHeight = null
        isNgWordEnable = null
        deleteKeyHighLight = null
        tenkeyUseThreeStateKeyboard = true
        numberPanelReturnTarget = TwoStateNumberReturnTarget.Japanese
        tenkeyKeymapGuideSettings = ModeKeymapGuideSettings()

        learnFirstCandidateDictionaryPreference = null
        learnDictionaryAllowMixedSymbolsNumbersPreference = true
        enablePredictionSearchLearnDictionaryPreference = null
        learnPredictionPreference = null
        learnDictionaryPredictionCandidateLimit = 4
        customRomajiZenkakuConversionEnablePreference = null
        enableTypoCorrectionJapaneseFlickKeyboardOffsetScorePreference = null

        enableTypoCorrectionJapaneseFlickKeyboardPreference = null

        inputManager.unregisterInputDeviceListener(this)
        actionInDestroy()
        System.gc()
        dismissFloatingDock()
    }

    override fun onComputeInsets(outInsets: Insets?) {
        super.onComputeInsets(outInsets)
        if (physicalKeyboardEnable.replayCache.isNotEmpty() && physicalKeyboardEnable.replayCache.first()) {
            val inputHeight = window.window?.decorView?.height ?: 0
            outInsets?.contentTopInsets = inputHeight
            outInsets?.visibleTopInsets = inputHeight
            outInsets?.touchableInsets = Insets.TOUCHABLE_INSETS_CONTENT
        }
    }

    override fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo?) {
        super.onUpdateCursorAnchorInfo(cursorAnchorInfo)

        Timber.d("onUpdateCursorAnchorInfo start: [${cursorAnchorInfo == null}] [${!physicalKeyboardOverlayController.isCandidateWindowCreated()}]")
        val insertString = inputString.value
        if (cursorAnchorInfo == null || insertString.isEmpty()) {
            return
        }
        ensurePhysicalKeyboardPopupWindows()
        if (!physicalKeyboardOverlayController.isCandidateWindowCreated()) return

        val matrix: Matrix = cursorAnchorInfo.matrix
        // カーソルのローカル座標を取得
        val cursorX = cursorAnchorInfo.insertionMarkerHorizontal
        val cursorY = cursorAnchorInfo.insertionMarkerTop
        // スクリーン座標に変換するための配列
        val screenCoords = floatArrayOf(cursorX, cursorY)
        // 行列を適用してスクリーン座標に変換
        matrix.mapPoints(screenCoords)
        val screenX = screenCoords[0]
        val screenY = screenCoords[1]
        Timber.d("onUpdateCursorAnchorInfo X: $screenX")
        Timber.d("onUpdateCursorAnchorInfo Y: $screenY")

        val x = if (initialCursorDetectInFloatingCandidateView) {
            initialCursorXPosition
        } else {
            (screenX - 64).coerceAtLeast(0f).toInt()
        }
        val y = screenY.toInt()

        Timber.d("onUpdateCursorAnchorInfo: baseLine:${cursorAnchorInfo.insertionMarkerBaseline}")
        Timber.d("onUpdateCursorAnchorInfo: bottom:${cursorAnchorInfo.insertionMarkerBottom}")
        Timber.d("onUpdateCursorAnchorInfo: top:${cursorAnchorInfo.insertionMarkerTop}")
        Timber.d("onUpdateCursorAnchorInfo: horizontal:${cursorAnchorInfo.insertionMarkerHorizontal}")

        physicalKeyboardFloatingXPosition = x
        physicalKeyboardFloatingYPosition = y
        initialCursorXPosition = x
        initialCursorDetectInFloatingCandidateView = true
        physicalKeyboardOverlayController.showOrUpdateCandidateWindow(
            anchorView = window.window?.decorView,
            x = x,
            y = y,
            isInputViewActive = isInputViewActive,
        )
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        when (newConfig.orientation) {
            Configuration.ORIENTATION_PORTRAIT -> {
                finishComposingText()
                setComposingText("", 0)
                Timber.d("onConfigurationChanged: ORIENTATION_PORTRAIT")
            }

            Configuration.ORIENTATION_LANDSCAPE -> {
                finishComposingText()
                setComposingText("", 0)
                Timber.d("onConfigurationChanged: ORIENTATION_LANDSCAPE")
            }

            Configuration.ORIENTATION_UNDEFINED -> {
                finishComposingText()
                setComposingText("", 0)
                Timber.d("onConfigurationChanged: ORIENTATION_UNDEFINED")
            }

            else -> {
                finishComposingText()
                setComposingText("", 0)
                Timber.d("onConfigurationChanged: else")
            }
        }

        val newNightMode = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK

        if (newNightMode != currentNightMode) {
            setupKeyboardView()
            currentNightMode = newNightMode
        }

        keyboardSurfaceController.invalidateLayoutCache()
        refreshKeyboardForCurrentOrientation()
        mainLayoutBinding?.let { mainView ->
            rebindMainKeyboardInputListeners(mainView)
            scheduleMainKeyboardInputListenerRebind(mainView)
            mainView.root.post {
                if (mainLayoutBinding?.root === mainView.root) {
                    keyboardSurfaceController.invalidateLayoutCache()
                    updateKeyboardLayout(mainView)
                    rebindMainKeyboardInputListeners(mainView)
                }
            }
        }

    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }


    override fun onEvaluateFullscreenMode(): Boolean {
        val imeOptions = currentInputEditorInfo?.imeOptions ?: 0

        // Keep treating NO_EXTRACT_UI as NO_FULLSCREEN. Android's framework does not
        // reliably support the former without the latter.
        return FullscreenModePolicy.shouldUseFullscreenMode(
            frameworkRequestsFullscreen = super.onEvaluateFullscreenMode(),
            imeOptions = imeOptions,
        )
    }

    private fun dismissFloatingDock() {
        physicalKeyboardOverlayController.dismissFloatingDock(clearReference = true)
    }

    private fun ensurePhysicalKeyboardPopupWindows() {
        physicalKeyboardOverlayController.ensurePopupWindows(
            layoutInflater = layoutInflater,
            context = this,
        )
    }

    private fun setupKeyboardView() {
        Timber.d("setupKeyboardView: Called")
        val isDynamicColorsEnable = DynamicColors.isDynamicColorAvailable()
        val ctx = if (isDynamicColorsEnable) {
            val seedColor = appPreference.seedColor
            if (seedColor == 0x00000000) {
                DynamicColors.wrapContextIfAvailable(this, R.style.Theme_MarkdownKeyboard)
            } else {
                val baseThemedContext =
                    ContextThemeWrapper(this, R.style.Theme_MarkdownKeyboard)
                val options =
                    DynamicColorsOptions.Builder().setContentBasedSource(seedColor).build()
                DynamicColors.wrapContextIfAvailable(baseThemedContext, options)
            }
        } else {
            ContextThemeWrapper(this, R.style.Theme_MarkdownKeyboard)
        }

        physicalKeyboardOverlayController.initViews(
            themedContext = ctx,
            onDockClick = {
                Timber.d("setOnFloatingDockListener: Dockがクリックされました")
            },
            onIconClick = {
                Timber.d("setOnFloatingDockListener: Iconがクリックされました")
                scope.launch {
                    _physicalKeyboardEnable.emit(false)
                }
                physicalKeyboardOverlayController.dismissDockAndModeSwitch()
            },
        )

        keyboardSurfaceController.resetForNewView()
        mainLayoutBinding = MainLayoutBinding.inflate(LayoutInflater.from(ctx)).also { binding ->
            binding.root.fallbackTouchTargetProvider = {
                sequenceOf(
                    binding.keyboardView,
                    binding.numberSymbolPanel,
                ).firstOrNull {
                    it.isAttachedToWindow && it.isShown
                }
            }
        }

        keyboardContainer?.let { container ->
            container.removeAllViews()
            mainLayoutBinding?.root?.let { newRootView ->
                container.addView(newRootView)
                mainLayoutBinding?.let { mainView ->
                    val palette = currentJasmineThemePalette()
                    keyboardSurfaceController.applyContainerBackgrounds(mainView, palette)
                    keyboardSurfaceController.applySymbolPalette(mainView, palette)
                    applyJasminePaletteToCandidateAdapters(palette)
                    mainView.root.outlineProvider = ViewOutlineProvider.BACKGROUND
                    mainView.root.clipToOutline = false
                    ViewCompat.setOnApplyWindowInsetsListener(mainView.root) { _, windowInsets ->
                        val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())

                        val updated = systemBottomInset != insets.bottom
                        systemBottomInset = insets.bottom

                        if (updated) {
                            mainLayoutBinding?.let { currentMainView ->
                                updateKeyboardLayout(currentMainView)
                            }
                        }

                        windowInsets
                    }
                    setSuggestionRecyclerView(
                        mainView, SafeFlexboxLayoutManager(applicationContext).apply {
                            flexDirection = FlexDirection.ROW
                            flexWrap = FlexWrap.WRAP
                            justifyContent = JustifyContent.SPACE_EVENLY
                        })
                    setSymbolKeyboard(mainView)
                    rebindMainKeyboardInputListeners(mainView)
                    hideAllKeyboards()
                    setKeyboardSizeSwitchKeyboard(mainView)
                    mainView.suggestionRecyclerView.isVisible = suggestionViewStatus.value
                }
            }
        }
    }

    /**
     * Reconnects input listeners after the IME input view is reused.
     *
     * InputMethodService may detach and reattach the same keyboard hierarchy during
     * rotation or an input-view restart. TenKey intentionally clears its listeners when
     * detached, while the service keeps reusing the existing hierarchy. Rebinding all
     * main-surface keyboard listeners here keeps the view lifecycle and the service
     * lifecycle synchronized.
     */
    private fun rebindMainKeyboardInputListeners(mainView: MainLayoutBinding) {
        setNumberSymbolPanelListeners(mainView)
        setTenKeyListeners(mainView)
    }

    /**
     * Configuration callbacks and input-view detach/attach callbacks can be delivered in
     * either order. Run one more binding pass after the current main-loop turn so a detach
     * that clears view-owned listeners cannot win the race against the service rebind.
     */
    private fun scheduleMainKeyboardInputListenerRebind(mainView: MainLayoutBinding) {
        mainView.root.post {
            if (mainLayoutBinding?.root === mainView.root) {
                rebindMainKeyboardInputListeners(mainView)
            }
        }
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(
            oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd
        )
        jasmineLeftContextCache.onSelectionUpdated(candidatesStart, candidatesEnd)
        // Skip if composing text is active
        if (candidatesStart != -1 || candidatesEnd != -1) {
            return
        }

        val hasSelection =
            newSelStart >= 0 && newSelEnd >= 0 && newSelStart != newSelEnd

        if (suppressedSelectionCleanupCount > 0) {
            suppressedSelectionCleanupCount -= 1
            Timber.d("onUpdateSelection suppressed: [${inputString.value}] [${stringInTail.get()}]")
            return
        }

        if (hasSelection) {
            return
        }

        val preservedPreEdit = preservePreEditOnNextSelectionUpdate
        if (preservedPreEdit != null) {
            preservePreEditOnNextSelectionUpdate = null
            if (_inputString.value == preservedPreEdit && preservedPreEdit.isNotEmpty()) {
                Timber.d("onUpdateSelection preserve preedit after cancel: $preservedPreEdit")
                refreshCandidateStripContent()
                return
            }
        }

        Timber.d("onUpdateSelection end called: [${inputString.value}] [${stringInTail.get()}]")

        val tail = stringInTail.get()
        val hasTail = tail.isNotEmpty()
        val caretTop = newSelStart == 0 && newSelEnd == 0

        Timber.d("onUpdateSelection tail: $tail")

        when {

            hasTail && caretTop -> {
                Timber.d("onUpdateSelection hasTail && caretTop: $tail $caretTop")
                stringInTail.set("")
                if (_inputString.value.isNotEmpty()) {
                    clearFunctionKeyConversionSource()
                    _inputString.update { "" }
                    beginBatchEdit()
                    setComposingText("", 0)
                    endBatchEdit()
                }
                setSuggestionAdapterSuggestionsOnMain(
                    emptyList()
                ) // avoid unnecessary allocations elsewhere
            }

            // Caret moved while tail exists → commit tail
            hasTail -> {
                Timber.d("onUpdateSelection hasTail : $tail")
                scope.launch {
                    _inputString.update { tail }
                    stringInTail.set("")
                }
            }

            // No tail but still holding input → cleanup
            _inputString.value.isNotEmpty() -> {
                Timber.d("onUpdateSelection _inputString.value.isNotEmpty() : $tail")
                clearFunctionKeyConversionSource()
                _inputString.update { "" }
                beginBatchEdit()
                setComposingText("", 0)
                endBatchEdit()
            }
        }

        // A cursor move can finish the editor's ComposingText without going through one of the
        // IME commit handlers. In that path inputString is already empty, but the candidate
        // adapters and the last refresh request can still describe the old composing session.
        // Clear that state before the next IME show/reopen so an empty editor cannot expose the
        // previous conversion tab or candidates.
        if (stringInTail.get().isEmpty() && _inputString.value.isEmpty()) {
            clearSuggestionStateAfterEditorSelectionChange()
        }
        refreshCandidateStripContent()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        mainLayoutBinding?.let { mainView ->
            event?.let { e ->
                logPhysicalKeyEventForDebug(keyCode, e)
                val insertString = inputString.value
                val suggestions = listAdapter.currentList
                if (handlePhysicalKeyboardShortcut(
                        keyCode,
                        e,
                        mainView,
                        insertString,
                        suggestions
                    )
                ) {
                    return true
                }
            }

            // モードに応じて処理を振り分ける
            return when (currentInputModeForSession) {
                InputMode.ModeJapanese -> handleJapaneseKeyDown(keyCode, event, mainView)
                InputMode.ModeEnglish -> handleEnglishKeyDown(keyCode, event, mainView)
                InputMode.ModeNumber -> handleNumberKeyDown(keyCode, event, mainView)
            }
        }
        return super.onKeyDown(keyCode, event)
    }

// ---------------------------------------------------------------------------------
// 1. メインのモード別ハンドラ
// ---------------------------------------------------------------------------------

    /**
     * 日本語入力モード時のキーダウン処理
     */
    private fun handleJapaneseKeyDown(
        keyCode: Int, event: KeyEvent?, mainView: MainLayoutBinding
    ): Boolean {
        val e = event ?: return super.onKeyDown(keyCode, event)
        val insertString = inputString.value
        val suggestions = listAdapter.currentList

        if (!isFunctionKeyConversionKeyCode(keyCode)) {
            clearFunctionKeyConversionSource()
        }

        if (isHenkan.get() && (keyCode == KeyEvent.KEYCODE_DEL ||
                    keyCode == KeyEvent.KEYCODE_FORWARD_DEL ||
                    keyCode == KeyEvent.KEYCODE_ESCAPE)
        ) {
            return handleJapaneseDeleteFloating(keyCode, e, insertString)
        }

        if (e.isCtrlPressed) {
            return handleJapaneseCtrlPressed(keyCode, e, mainView, insertString)
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_F6, KeyEvent.KEYCODE_F7, KeyEvent.KEYCODE_F8, KeyEvent.KEYCODE_F9, KeyEvent.KEYCODE_F10 -> handleConversionKeyFloating(
                keyCode,
                insertString
            )

            KeyEvent.KEYCODE_ZENKAKU_HANKAKU -> toggleJapaneseEnglishMode(mainView)
            KeyEvent.KEYCODE_HENKAN -> switchToJapaneseFromPhysicalKey(
                mainView,
                insertString,
                suggestions
            )

            KeyEvent.KEYCODE_MUHENKAN -> switchToEnglishModeFloating(mainView)
            KeyEvent.KEYCODE_KATAKANA_HIRAGANA,
            KeyEvent.KEYCODE_KANA -> switchToHiraganaMode(mainView)

            KeyEvent.KEYCODE_EISU -> switchToEnglishModeFloating(mainView)

            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> handleJapaneseDeleteFloating(
                keyCode,
                e,
                insertString
            )

            KeyEvent.KEYCODE_SPACE -> handleJapaneseSpaceFloating(
                mainView, insertString, suggestions
            )

            KeyEvent.KEYCODE_DPAD_LEFT -> handleJapaneseDpadLeft(insertString)
            KeyEvent.KEYCODE_DPAD_RIGHT -> handleJapaneseDpadRight(insertString)
            KeyEvent.KEYCODE_DPAD_UP -> handleJapaneseDpadUp(
                e,
                mainView,
                insertString,
                suggestions
            )
            KeyEvent.KEYCODE_DPAD_DOWN -> handleJapaneseDpadDown(
                e,
                mainView,
                insertString,
                suggestions
            )

            KeyEvent.KEYCODE_ENTER -> handleJapaneseEnterFloating(
                mainView, insertString, suggestions
            )

            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> super.onKeyDown(keyCode, e)

            in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z, in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_LEFT_BRACKET, KeyEvent.KEYCODE_RIGHT_BRACKET, KeyEvent.KEYCODE_BACKSLASH, KeyEvent.KEYCODE_SEMICOLON, KeyEvent.KEYCODE_APOSTROPHE, KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD, KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_GRAVE, KeyEvent.KEYCODE_AT, KeyEvent.KEYCODE_YEN, KeyEvent.KEYCODE_RO, KeyEvent.KEYCODE_NUMPAD_DIVIDE, KeyEvent.KEYCODE_NUMPAD_MULTIPLY, KeyEvent.KEYCODE_NUMPAD_SUBTRACT, KeyEvent.KEYCODE_NUMPAD_ADD, KeyEvent.KEYCODE_NUMPAD_DOT -> {
                handleJapaneseCharacterKeyFloating(
                    keyCode, e, insertString
                )
            }

            else -> super.onKeyDown(keyCode, e)
        }
    }

    /**
     * 英語入力モード時のキーダウン処理
     */
    private fun handleEnglishKeyDown(
        keyCode: Int, event: KeyEvent?, mainView: MainLayoutBinding // mainViewの実際の型に置き換えてください
    ): Boolean {
        event?.let { e ->
            if (e.isCtrlPressed) {
                if (keyCode == KeyEvent.KEYCODE_SPACE) {
                    // 英語モード時のCtrl+Spaceは日本語モードへ
                    updateKeyboardLayout()

                    val inputMode = InputMode.ModeJapanese
                    physicalKeyboardOverlayController.setDockText("あ")
                    setCurrentInputModeForSession(inputMode)
                    showFloatingModeSwitchView("あ")
                    return true
                }
            }
            when (keyCode) {
                KeyEvent.KEYCODE_ZENKAKU_HANKAKU -> return toggleJapaneseEnglishMode(mainView)
                KeyEvent.KEYCODE_HENKAN -> {
                    // 変換キーで日本語モードへ
                    return switchToHiraganaMode(mainView)
                }

                KeyEvent.KEYCODE_KATAKANA_HIRAGANA,
                KeyEvent.KEYCODE_KANA -> return switchToHiraganaMode(mainView)

                KeyEvent.KEYCODE_MUHENKAN,
                KeyEvent.KEYCODE_EISU -> return switchToEnglishModeFloating(mainView)

                else -> return super.onKeyDown(keyCode, event)
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    /**
     * 数字入力モード時のキーダウン処理
     */
    private fun handleNumberKeyDown(
        keyCode: Int, event: KeyEvent?, mainView: MainLayoutBinding // mainViewの実際の型に置き換えてください
    ): Boolean {
        event?.let { e ->
            if (e.isCtrlPressed) {
                if (keyCode == KeyEvent.KEYCODE_SPACE) {
                    // 数字モード時のCtrl+Spaceは日本語モードへ (日本語モードのロジックと同じ)
                    return cycleInputMode(mainView)
                }
            }
            when (keyCode) {
                KeyEvent.KEYCODE_ZENKAKU_HANKAKU -> return toggleJapaneseEnglishMode(mainView)
                KeyEvent.KEYCODE_HENKAN -> {
                    // 変換キーで日本語モードへ
                    return switchToHiraganaMode(mainView)
                }

                KeyEvent.KEYCODE_KATAKANA_HIRAGANA,
                KeyEvent.KEYCODE_KANA -> return switchToHiraganaMode(mainView)

                KeyEvent.KEYCODE_MUHENKAN,
                KeyEvent.KEYCODE_EISU -> return switchToEnglishModeFloating(mainView)

                else -> return super.onKeyDown(keyCode, event)
            }
        }
        return super.onKeyDown(keyCode, event)
    }


// ---------------------------------------------------------------------------------
// 2. 日本語入力のヘルパー関数
// ---------------------------------------------------------------------------------

    private fun currentPhysicalShortcutContext(): PhysicalKeyboardShortcutContext {
        return when {
            isHenkan.get() -> PhysicalKeyboardShortcutContext.CONVERSION
            inputString.value.isNotEmpty() -> PhysicalKeyboardShortcutContext.COMPOSITION
            else -> PhysicalKeyboardShortcutContext.ANY
        }
    }

    private fun isFunctionKeyConversionKeyCode(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_F6,
            KeyEvent.KEYCODE_F7,
            KeyEvent.KEYCODE_F8,
            KeyEvent.KEYCODE_F9,
            KeyEvent.KEYCODE_F10 -> true

            else -> false
        }
    }

    private fun clearFunctionKeyConversionSource() {
        functionKeyConversionSource = null
    }

    private fun getFunctionKeyConversionSource(insertString: String): String {
        val currentSource = functionKeyConversionSource
        if (currentSource != null) {
            return currentSource
        }
        functionKeyConversionSource = insertString
        return insertString
    }

    private fun handlePhysicalKeyboardShortcut(
        keyCode: Int,
        event: KeyEvent,
        mainView: MainLayoutBinding,
        insertString: String,
        suggestions: List<CandidateItem>
    ): Boolean {
        val shortcut = PhysicalShortcutMatcher.match(
            shortcuts = physicalKeyboardShortcuts,
            currentContext = currentPhysicalShortcutContext(),
            keyCode = keyCode,
            event = event
        ) ?: physicalKeyboardShortcuts.firstOrNull {
            it.enabled &&
                    it.actionId == PhysicalKeyboardShortcutAction.CYCLE_INPUT_MODE.id &&
                    it.keyCode == keyCode &&
                    it.ctrl == event.isCtrlPressed &&
                    it.shift == event.isShiftPressed &&
                    it.alt == event.isAltPressed &&
                    it.meta == event.isMetaPressed &&
                    (it.scanCode == null || it.scanCode == event.scanCode)
        } ?: return false
        val action = PhysicalKeyboardShortcutAction.fromId(shortcut.actionId) ?: return false
        return executePhysicalKeyboardShortcutAction(action, mainView, insertString, suggestions)
    }

    private fun executePhysicalKeyboardShortcutAction(
        action: PhysicalKeyboardShortcutAction,
        mainView: MainLayoutBinding,
        insertString: String,
        suggestions: List<CandidateItem>
    ): Boolean {
        return when (action) {
            PhysicalKeyboardShortcutAction.COPY -> {
                copyAction()
                true
            }

            PhysicalKeyboardShortcutAction.PASTE -> {
                pasteAction()
                true
            }

            PhysicalKeyboardShortcutAction.CUT -> {
                cutAction()
                true
            }

            PhysicalKeyboardShortcutAction.SELECT_ALL -> {
                selectAllText()
                true
            }

            PhysicalKeyboardShortcutAction.SWITCH_TO_JAPANESE -> switchToJapaneseFromPhysicalKey(
                mainView,
                insertString,
                suggestions
            )

            PhysicalKeyboardShortcutAction.SWITCH_TO_ENGLISH -> switchToEnglishModeFloating(mainView)
            PhysicalKeyboardShortcutAction.CYCLE_INPUT_MODE -> toggleJapaneseEnglishMode(mainView)
            PhysicalKeyboardShortcutAction.CONVERT -> handleJapaneseSpaceFloating(
                mainView,
                insertString,
                suggestions
            )

            PhysicalKeyboardShortcutAction.CONVERT_NEXT -> {
                floatingCandidateNextItem(insertString)
                true
            }

            PhysicalKeyboardShortcutAction.CONVERT_PREV -> {
                floatingCandidatePreviousItem(insertString)
                true
            }

            PhysicalKeyboardShortcutAction.COMMIT -> {
                handleJapaneseEnterFloating(mainView, insertString, suggestions)
                true
            }

            PhysicalKeyboardShortcutAction.CANCEL -> {
                if (isHenkan.get()) {
                    cancelFloatingCandidateConversion(insertString)
                }
                true
            }

            PhysicalKeyboardShortcutAction.CONVERT_TO_HIRAGANA -> handleConversionKeyFloating(
                KeyEvent.KEYCODE_F6,
                insertString
            )

            PhysicalKeyboardShortcutAction.CONVERT_TO_FULL_KATAKANA -> handleConversionKeyFloating(
                KeyEvent.KEYCODE_F7,
                insertString
            )

            PhysicalKeyboardShortcutAction.CONVERT_TO_HALF_WIDTH -> handleConversionKeyFloating(
                KeyEvent.KEYCODE_F8,
                insertString
            )

            PhysicalKeyboardShortcutAction.CONVERT_TO_FULL_ALPHANUMERIC -> handleConversionKeyFloating(
                KeyEvent.KEYCODE_F9,
                insertString
            )

            PhysicalKeyboardShortcutAction.CONVERT_TO_HALF_ALPHANUMERIC -> handleConversionKeyFloating(
                KeyEvent.KEYCODE_F10,
                insertString
            )
        }
    }

    private fun handleJapaneseShiftPressed(
        keyCode: Int, event: KeyEvent, insertString: String
    ): Boolean {
        if (hasPhysicalTextShortcutModifier(event)) return super.onKeyDown(keyCode, event)
        hardKeyboardShiftPressd = true
        val unicode = event.getUnicodeChar(event.metaState)
        if (unicode != 0) {
            val text = unicode.toChar().toString()
            val sb = StringBuilder()
            if (insertString.isNotEmpty()) {
                sb.append(insertString).append(text)
                _inputString.update { sb.toString() }
            } else {
                _inputString.update { text }
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleJapaneseCtrlPressed(
        keyCode: Int, event: KeyEvent, mainView: MainLayoutBinding, // mainViewの実際の型に置き換えてください
        insertString: String
    ): Boolean {
        if (keyCode == KeyEvent.KEYCODE_SPACE) {
            return cycleInputMode(mainView)
        }
        if (insertString.isNotEmpty()) return true
        return super.onKeyDown(keyCode, event)
    }

    /**
     * F6-F10の文字種変換処理
     */
    private fun handleConversionKeyFloating(keyCode: Int, insertString: String): Boolean {
        if (insertString.isEmpty()) {
            clearFunctionKeyConversionSource()
            return true // 元のロジックでは何もせず true を返していた
        }

        val sourceString = getFunctionKeyConversionSource(insertString)

        Timber.d("onKeyDown: F-Key $keyCode Pressed $sourceString")

        val resultString = when (keyCode) {
            KeyEvent.KEYCODE_F6, KeyEvent.KEYCODE_F7, KeyEvent.KEYCODE_F8 -> {
                if (sourceString.isAllEnglishLetters()) {
                    romajiConverter?.let { converter ->
                        val romajiResult = if (isDefaultRomajiHenkanMap) {
                            converter.convertCustomLayout(sourceString.lowercase())
                        } else {
                            converter.convert(sourceString.lowercase())
                        }
                        when (keyCode) {
                            KeyEvent.KEYCODE_F6 -> romajiResult.toHiragana()
                            KeyEvent.KEYCODE_F7 -> romajiResult.toZenkakuKatakana()
                            KeyEvent.KEYCODE_F8 -> romajiResult.toHankakuKatakana()
                            else -> sourceString // ありえない
                        }
                    } ?: sourceString
                } else {
                    when (keyCode) {
                        KeyEvent.KEYCODE_F6 -> sourceString.toHiragana()
                        KeyEvent.KEYCODE_F7 -> sourceString.toZenkakuKatakana()
                        KeyEvent.KEYCODE_F8 -> sourceString.toHankakuKatakana()
                        else -> sourceString // ありえない
                    }
                }
            }

            KeyEvent.KEYCODE_F9 -> {
                if (sourceString.isAllEnglishLetters()) {
                    sourceString.lowercase().toZenkakuAlphabet()
                } else {
                    romajiConverter?.hiraganaToRomaji(sourceString.toHiragana())
                        ?.toZenkakuAlphabet() ?: sourceString
                }
            }

            KeyEvent.KEYCODE_F10 -> {
                if (sourceString.isAllEnglishLetters()) {
                    sourceString.lowercase().toHankakuAlphabet()
                } else {
                    romajiConverter?.hiraganaToRomaji(sourceString.toHiragana())
                        ?.toHankakuAlphabet() ?: sourceString
                }
            }

            else -> sourceString // 来ないはず
        }

        _inputString.update { resultString }
        return true
    }

    private fun handleJapaneseDeleteFloating(
        keyCode: Int, event: KeyEvent?, insertString: String
    ): Boolean {
        if (dispatchDirectBackspaceIfNeeded()) return true
        if (insertString.isEmpty()) {
            return super.onKeyDown(keyCode, event)
        }

        deleteStringCommon(insertString)
        resetFlagsDeleteKey()
        event?.let { e ->
            romajiConverter?.handleDelete(e)
        }
        return true
    }

    private fun cancelFloatingCandidateConversion(insertString: String) {
        preservePreEditOnNextSelectionUpdate = insertString
        isHenkan.set(false)
        stringInTail.set("")
        currentHighlightIndex = RecyclerView.NO_POSITION
        suggestionClickNum = 0
        isFirstClickHasStringTail = false
        listAdapter.updateHighlightPosition(RecyclerView.NO_POSITION)
        suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
        setSuggestionAdaptersOnMain(emptyList())
        updateSuggestionsForFloatingCandidate(emptyList())
        val spannableString = SpannableString(insertString)
        setComposingTextAfterEdit(
            inputString = insertString,
            spannableString = spannableString,
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.blue),
            textColor = null
        )
    }

    private fun handleJapaneseSpaceFloating(
        mainView: MainLayoutBinding, // mainViewの実際の型に置き換えてください
        insertString: String, suggestions: List<CandidateItem> // suggestionsの実際の型に置き換えてください
    ): Boolean {
        if (dispatchDirectSpaceIfNeeded()) return true

        when (currentInputModeForSession) {
            InputMode.ModeJapanese -> {
                if (insertString.isNotEmpty()) {
                    val normalizedInsertString = if (isDefaultRomajiHenkanMap) {
                        romajiConverter?.flushZenkaku(insertString)?.first
                    } else {
                        romajiConverter?.flush(insertString)?.first
                    } ?: insertString

                    isHenkan.set(true)
                    Timber.d("KEYCODE_SPACE is pressed: $normalizedInsertString $stringInTail")
                    _inputString.update { normalizedInsertString }

                    floatingCandidateNextItem(normalizedInsertString)
                } else {
                    if (stringInTail.get().isNotEmpty()) return true
                    val isFlick = hankakuPreference ?: false
                    setSpaceKeyActionEnglishAndNumberEmpty(
                        isFlick = isFlick,
                        currentInputMode = currentInputModeForSession
                    )
                }
            }

            else -> {
                handleSpaceKeyClick(false, insertString, suggestions.map {
                    Candidate(
                        string = it.word,
                        type = (1).toByte(),
                        length = insertString.length.toUByte(),
                        score = 0
                    )
                }, mainView)
            }
        }
        return true
    }

    private fun handleJapaneseDpadLeft(insertString: String): Boolean {
        if (isHenkan.get()) {
            floatingCandidatePreviousItem(insertString)
            return true
        } else {
            handleLeftKeyPress(
                GestureType.Tap, insertString
            )
            romajiConverter?.clear()
        }
        return true
    }

    private fun handleJapaneseDpadRight(insertString: String): Boolean {
        if (isHenkan.get()) {
            Timber.d("KEYCODE_DPAD_RIGHT: called")
            floatingCandidateNextItem(insertString)
            return true
        } else {
            actionInRightKeyPressed(
                GestureType.Tap, insertString
            )
            romajiConverter?.clear()
        }
        return true
    }

    private fun handleJapaneseDpadUp(
        event: KeyEvent,
        mainView: MainLayoutBinding, // mainViewの実際の型に置き換えてください
        insertString: String, suggestions: List<CandidateItem> // suggestionsの実際の型に置き換えてください
    ): Boolean {
        if (insertString.isNotEmpty()) {
            if (isHenkan.get()) {
                floatingCandidatePreviousItem(insertString)
                return true
            } else {
                // 非変換時はSpaceキーと同一のロジック
                return handleJapaneseSpaceFloating(mainView, insertString, suggestions)
            }
        }
        // insertStringが空の場合、元のロジックではフォールスルーしていた
        return super.onKeyDown(KeyEvent.KEYCODE_DPAD_UP, event)
    }

    private fun handleJapaneseDpadDown(
        event: KeyEvent,
        mainView: MainLayoutBinding, // mainViewの実際の型に置き換えてください
        insertString: String, suggestions: List<CandidateItem> // suggestionsの実際の型に置き換えてください
    ): Boolean {
        if (insertString.isNotEmpty()) {
            if (isHenkan.get()) {
                floatingCandidateNextItem(insertString)
                return true
            } else {
                // 非変換時はSpaceキーと同一のロジック
                return handleJapaneseSpaceFloating(mainView, insertString, suggestions)
            }
        }
        // insertStringが空の場合、元のロジックではフォールスルーしていた
        return super.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN, event)
    }

    private fun handleJapaneseEnterFloating(
        mainView: MainLayoutBinding, insertString: String, suggestions: List<CandidateItem>
    ): Boolean {
        if (dispatchDirectEnterIfNeeded()) {
            romajiConverter?.clear()
            return true
        }
        if (insertString.isNotEmpty()) {
            if (isHenkan.get()) {
                floatingCandidateEnterPressed()
                romajiConverter?.clear()
                return true
            } else {
                handleNonEmptyInputEnterKey(suggestions.map {
                    Candidate(
                        string = it.word,
                        type = (1).toByte(),
                        length = insertString.length.toUByte(),
                        score = 0
                    )
                }, mainView, insertString)
            }
        } else {
            handleEmptyInputEnterKey(mainView)
        }
        romajiConverter?.clear()
        return true
    }

    private fun handleJapaneseCharacterKeyFloating(
        keyCode: Int, event: KeyEvent?, insertString: String
    ): Boolean {
        event?.let { e ->
            scope.launch {
                _physicalKeyboardEnable.emit(true)
            }
            val sb = StringBuilder() // ここで宣言

            if (hasPhysicalTextShortcutModifier(e)) {
                return super.onKeyDown(keyCode, e)
            }

            if (isHenkan.get()) {
                listAdapter.selectHighlightedItem()
                scope.launch {
                    delay(32)
                    if (physicalKeyboardInputMode == PhysicalKeyboardInputMode.KANA) {
                        PhysicalKanaMapper.resolve(
                            keyCode = keyCode,
                            isShift = e.isShiftPressed
                        )?.let { kana ->
                            if (dispatchDirectTextIfNeeded(kana)) return@launch
                            _inputString.update { KanaDakutenComposer.append("", kana) }
                        }
                    } else {
                        handlePhysicalRomajiOrUnicodeKey(keyCode, e)?.let { romajiResult ->
                            Timber.d("KeyEvent Key Henkan: $e\n$insertString\n${romajiResult.first}")
                            if (dispatchDirectTextIfNeeded(romajiResult.first)) return@launch
                            _inputString.update {
                                romajiResult.first
                            }
                        }
                    }
                }
                return true
            }
            if (physicalKeyboardInputMode == PhysicalKeyboardInputMode.KANA) {
                val kana = PhysicalKanaMapper.resolve(
                    keyCode = keyCode,
                    isShift = e.isShiftPressed
                )
                kana?.let {
                    if (dispatchDirectTextIfNeeded(it)) return true
                    _inputString.update { current ->
                        KanaDakutenComposer.append(current, it)
                    }
                    return true
                }
                return super.onKeyDown(keyCode, e)
            }

            val letterConverted = handlePhysicalRomajiOrUnicodeKey(keyCode, e)
                ?: return super.onKeyDown(keyCode, e)
            Timber.d("onKeyDown: $letterConverted")
            if (dispatchDirectTextIfNeeded(letterConverted.first)) return true
            if (insertString.isNotEmpty()) {
                sb.append(
                    insertString.dropLast((letterConverted.second))
                ).append(letterConverted.first)
                _inputString.update {
                    sb.toString()
                }
            } else {
                _inputString.update {
                    letterConverted.first
                }
            }
            return true
        }
        return false
    }

    private fun hasPhysicalTextShortcutModifier(event: KeyEvent): Boolean {
        return event.isCtrlPressed || event.isAltPressed || event.isMetaPressed
    }

    private fun handlePhysicalRomajiOrUnicodeKey(
        keyCode: Int,
        event: KeyEvent
    ): Pair<String, Int>? {
        val unicode = event.getUnicodeChar(event.metaState)
        if (unicode == 0) return null

        return if (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            if (isDefaultRomajiHenkanMap) {
                romajiConverter?.handleKeyEventZenkaku(event)
            } else {
                romajiConverter?.handleKeyEvent(event)
            }
        } else {
            if (isDefaultRomajiHenkanMap) {
                romajiConverter?.handleUnicodeCharZenkaku(unicode)
            } else {
                romajiConverter?.handleUnicodeChar(unicode)
            }
        }
    }


// ---------------------------------------------------------------------------------
// 3. 共通ヘルパー関数（モード切替など）
// ---------------------------------------------------------------------------------

    private fun logPhysicalKeyEventForDebug(keyCode: Int, event: KeyEvent) {
        if (!BuildConfig.DEBUG) return
        Timber.d(
            "PhysicalKeyEvent keyCode=%d keyName=%s scanCode=%d unicodeChar=%d metaState=%d shift=%b alt=%b ctrl=%b meta=%b inputMode=%s",
            keyCode,
            KeyEvent.keyCodeToString(keyCode),
            event.scanCode,
            event.unicodeChar,
            event.metaState,
            event.isShiftPressed,
            event.isAltPressed,
            event.isCtrlPressed,
            event.isMetaPressed,
            physicalKeyboardInputMode
        )
    }

    private fun switchToJapaneseFromPhysicalKey(
        mainView: MainLayoutBinding,
        insertString: String,
        suggestions: List<CandidateItem>
    ): Boolean {
        if (currentInputModeForSession == InputMode.ModeJapanese && insertString.isNotEmpty()) {
            return handleJapaneseSpaceFloating(mainView, insertString, suggestions)
        }
        return switchToHiraganaMode(mainView)
    }

    /**
     * Ctrl+Space押下時の入力モードサイクル（日→英→数→日）
     */
    private fun cycleInputMode(mainView: MainLayoutBinding): Boolean {
        updateKeyboardLayout()

        val inputMode = when (currentInputModeForSession) {
            InputMode.ModeJapanese -> InputMode.ModeEnglish
            InputMode.ModeEnglish -> InputMode.ModeNumber
            InputMode.ModeNumber -> InputMode.ModeJapanese
        }
        val showInputModeText = when (inputMode) {
            InputMode.ModeJapanese -> "あ"
            InputMode.ModeEnglish -> "A"
            InputMode.ModeNumber -> "A"
        }
        Timber.d("e.isCtrlPressed Space: $inputMode $showInputModeText")
        physicalKeyboardOverlayController.setDockText(showInputModeText)
        setCurrentInputModeForSession(inputMode)

        showFloatingModeSwitchView(showInputModeText)
        finishComposingText()
        _inputString.update { "" }
        return true
    }

    /**
     * ひらがなモード（日本語入力）へ切り替える
     */
    private fun switchToHiraganaMode(mainView: MainLayoutBinding): Boolean {
        updateKeyboardLayout()
        val inputMode = InputMode.ModeJapanese
        val showInputModeText = "あ"
        Timber.d("switchToHiraganaMode: $inputMode $showInputModeText")
        physicalKeyboardOverlayController.setDockText(showInputModeText)
        setCurrentInputModeForSession(inputMode)
        showFloatingModeSwitchView(showInputModeText)
        finishComposingText()
        _inputString.update { "" }
        return true
    }

    private fun toggleJapaneseEnglishMode(mainView: MainLayoutBinding): Boolean {
        return when (currentInputModeForSession) {
            InputMode.ModeEnglish -> switchToHiraganaMode(mainView)
            else -> switchToEnglishModeFloating(mainView)
        }
    }

    /**
     * 英語モードへ切り替える (無変換キー用)
     */
    private fun switchToEnglishModeFloating(mainView: MainLayoutBinding): Boolean {
        updateKeyboardLayout()
        val inputMode = InputMode.ModeEnglish
        val showInputModeText = "A"
        Timber.d("switchToEnglishMode (MUHENKAN): $inputMode $showInputModeText")
        physicalKeyboardOverlayController.setDockText(showInputModeText)
        setCurrentInputModeForSession(inputMode)
        showFloatingModeSwitchView(showInputModeText)
        finishComposingText()
        _inputString.update { "" }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_ENTER -> {
                Timber.d("onKeyUp KEYCODE_ENTER: ${inputString.value} ${isHenkan.get()}")
                if (isHenkan.get()) {
                    if (inputString.value.isNotEmpty()) {
                        return true
                    }
                    isHenkan.set(false)
                }
                return super.onKeyUp(keyCode, event)
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun showFloatingModeSwitchView(showInputModeText: String) {
        // 以前のdismiss処理がスケジュールされていればキャンセルする
        dismissJob?.cancel()

        ensurePhysicalKeyboardPopupWindows()
        val shown = physicalKeyboardOverlayController.showModeSwitchBubble(
            anchorView = window.window?.decorView,
            text = showInputModeText,
            x = physicalKeyboardFloatingXPosition,
            y = physicalKeyboardFloatingYPosition,
            isInputViewActive = isInputViewActive,
        )
        if (shown) {
            dismissJob = scope.launch {
                delay(1500)
                physicalKeyboardOverlayController.dismissModeSwitchBubble()
            }
        }
    }

    private fun floatingCandidateNextItem(insertString: String) {
        Timber.d("floatingCandidateNextItem called. Current highlight: $currentHighlightIndex ${stringInTail.get()}")
        if (listAdapter.currentList.isEmpty()) return

        val suggestionCount = listAdapter.currentList.size.coerceAtMost(PAGE_SIZE)
        if (suggestionCount == 0) return

        // 次のページが存在するかどうかを確認
        val maxPage = (fullSuggestionsList.size - 1) / PAGE_SIZE
        val hasNextPage = currentPage < maxPage

        // ハイライトがページの最後尾 かつ 次のページが存在する場合
        if (currentHighlightIndex == suggestionCount - 1 && hasNextPage) {
            goToNextPageForFloatingCandidate() // 次のページに移動
            scope.launch {
                delay(64)
                Timber.d("floatingCandidateNextItem hasNextPage: ${listAdapter.getHighlightedItem()}")
                displayComposingTextInHardwareKeyboardConnected(insertString)
            }
        } else if (currentHighlightIndex == suggestionCount - 1 && !hasNextPage) {
            currentPage = -1
            scope.launch {
                delay(64)
                Timber.d("floatingCandidateNextItem hasNextPage: ${listAdapter.getHighlightedItem()}")
                displayComposingTextInHardwareKeyboardConnected(insertString)
            }
        } else {
            // 上記以外の場合は、現在のページ内でハイライトをループさせる
            currentHighlightIndex = if (currentHighlightIndex == RecyclerView.NO_POSITION) {
                0
            } else {
                (currentHighlightIndex + 1) % suggestionCount
            }
            listAdapter.updateHighlightPosition(currentHighlightIndex)
            displayComposingTextInHardwareKeyboardConnected(insertString)
            Timber.d("floatingCandidateNextItem: ${listAdapter.getHighlightedItem()} ${inputString.value} $stringInTail")
        }
    }

    private fun floatingCandidatePreviousItem(insertString: String) {
        if (listAdapter.currentList.isEmpty()) return
        val suggestionCount = listAdapter.currentList.size.coerceAtMost(PAGE_SIZE)
        if (suggestionCount == 0) return
        val hasPreviousPage = currentPage > 0

        if (currentHighlightIndex <= 0 && hasPreviousPage) {
            goToPreviousPageForFloatingCandidate()
            scope.launch {
                delay(64)
                displayComposingTextInHardwareKeyboardConnected(insertString = insertString)
                Timber.d("floatingCandidatePreviousItem hasPreviousPage: ${listAdapter.getHighlightedItem()}")
            }
        } else {
            currentHighlightIndex = if (currentHighlightIndex <= 0) {
                suggestionCount - 1
            } else {
                currentHighlightIndex - 1
            }
            listAdapter.updateHighlightPosition(currentHighlightIndex)
            displayComposingTextInHardwareKeyboardConnected(insertString = insertString)
            Timber.d("floatingCandidatePreviousItem: ${listAdapter.getHighlightedItem()}")
        }
    }

    private fun displayComposingTextInHardwareKeyboardConnected(
        insertString: String
    ) {
        val selectedSuggestion = listAdapter.currentList.getOrNull(currentHighlightIndex) ?: return
        val tail = FloatingCandidateTailResolver.resolveTail(
            originalInput = insertString,
            selectedCandidateLength = selectedSuggestion.length.toInt()
        )
        stringInTail.set(tail)
        Timber.d("displayComposingTextInHardwareKeyboardConnected: ${selectedSuggestion.word} ${selectedSuggestion.length} $insertString $tail ${insertString.length} ${selectedSuggestion.length.toInt()}")
        val spannableString = SpannableString(selectedSuggestion.word + tail)
        setComposingTextAfterEdit(
            inputString = selectedSuggestion.word,
            spannableString = spannableString,
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.blue),
            textColor = null
        )
    }

    private fun floatingCandidateEnterPressed() {
        val selectedSuggestion = listAdapter.getHighlightedItem()
        if (selectedSuggestion != null) {
            val subString = stringInTail.get()
            if (subString.isNotEmpty()) {
                commitText(selectedSuggestion.word, 1)
                updateSuggestionsForFloatingCandidate(emptyList())
                _inputString.update { subString }
                listAdapter.updateHighlightPosition(-1)
                currentHighlightIndex = -1
                scope.launch {
                    delay(64)
                    floatingCandidateNextItem(insertString = subString)
                }
            } else {
                commitText(selectedSuggestion.word, 1)
                updateSuggestionsForFloatingCandidate(emptyList())
                _inputString.update { "" }
                listAdapter.updateHighlightPosition(-1)
                currentHighlightIndex = -1
            }
        }
    }

    private fun getNormalKeyboardSurface(): KeyboardSurface? {
        val mainView = mainLayoutBinding ?: return null
        return KeyboardSurface(
            rootView = mainView.root,
            keyboardView = mainView.keyboardView,
            numberSymbolPanel = mainView.numberSymbolPanel,
            suggestionRecyclerView = mainView.suggestionRecyclerView,
            symbolKeyboard = mainView.keyboardSymbolView
        )
    }

    private fun getActiveKeyboardSurface(): KeyboardSurface? {
        return getNormalKeyboardSurface()
    }

    private fun hideKeyboardViews(surface: KeyboardSurface) {
        surface.keyboardView?.isVisible = false
        surface.numberSymbolPanel?.isVisible = false
    }

    private fun renderCurrentKeyboardSurface() {
        val surface = getActiveKeyboardSurface() ?: return
        hideKeyboardViews(surface)
        if (isNumberSymbolPanelShown.value) {
            surface.numberSymbolPanel?.isVisible = true
        } else {
            surface.keyboardView?.isVisible = true
        }
    }

    private fun currentTenkeyInputMode(mainView: MainLayoutBinding): InputMode {
        return mainView.keyboardView.currentInputMode.value
    }

    private fun openNumberSymbolPanelFromTenKey() {
        if (tenkeyUseThreeStateKeyboard) return
        if (currentInputType in numberTypes) return
        currentInputModeForSession.toTwoStateNumberReturnTargetOrNull()?.let { target ->
            numberPanelReturnTarget = target
        }
        currentInputModeForSession = InputMode.ModeNumber
        mainLayoutBinding?.let { mainView ->
            mainView.numberSymbolPanel.resetToFirstPage()
            setDrawableToEnterKeyCorrespondingToImeOptions(mainView)
        }
        _isNumberSymbolPanelShown.value = true
        renderCurrentKeyboardStateOnActiveSurface()
    }

    private fun returnToTenKeyFromNumberSymbolPanel() {
        val returnInputMode = numberPanelReturnTarget.toInputMode()
        _isNumberSymbolPanelShown.value = false
        setCurrentInputModeForSession(returnInputMode)
        renderCurrentKeyboardStateOnActiveSurface()
    }

    private fun setInputModeOnActiveSurface(inputMode: InputMode) {
        mainLayoutBinding?.let { mainView ->
            mainView.keyboardView.setNumberOnlyLocked(currentInputType in numberTypes)
            mainView.keyboardView.setCurrentMode(inputMode)
        }
    }

    private fun setCurrentInputModeForSession(inputMode: InputMode) {
        currentInputModeForSession = inputMode
        setInputModeOnActiveSurface(inputMode)
    }

    private fun renderCurrentKeyboardStateOnActiveSurface() {
        renderCurrentKeyboardSurface()
        setInputModeOnActiveSurface(currentInputModeForSession)
        refreshBaselineInputBehaviorForCurrentKeyboard("keyboard state rendered")
    }

    private fun defaultInputModeFor(inputType: InputTypeForIME): InputMode {
        return when (inputType) {
            InputTypeForIME.TextEmailAddress,
            InputTypeForIME.TextEditTextInWebView,
            InputTypeForIME.TextPostalAddress,
            InputTypeForIME.TextWebEmailAddress,
            InputTypeForIME.TextPassword,
            InputTypeForIME.TextVisiblePassword,
            InputTypeForIME.TextWebPassword -> InputMode.ModeEnglish

            InputTypeForIME.Number,
            InputTypeForIME.NumberDecimal,
            InputTypeForIME.NumberPassword,
            InputTypeForIME.NumberSigned,
            InputTypeForIME.Phone,
            InputTypeForIME.Date,
            InputTypeForIME.Datetime,
            InputTypeForIME.Time -> InputMode.ModeNumber

            else -> InputMode.ModeJapanese
        }
    }

    private fun showNumberKeyboardForCurrentInputType() {
        setCurrentInputModeForSession(InputMode.ModeNumber)
        _isNumberSymbolPanelShown.value = false
        mainLayoutBinding?.apply {
            hideAllKeyboards()
            // 数字専用フィールドはテンキー (12 キー) の数字モードをロック表示する
            keyboardView.setNumberOnlyLocked(true)
            keyboardView.isVisible = true
            suggestionRecyclerView.isVisible = true
            refreshCandidateStripContent()
        }
        renderCurrentKeyboardStateOnActiveSurface()
    }

    private fun setTenKeyListeners(
        mainView: MainLayoutBinding
    ) {
        mainView.keyboardView.apply {
            setOnAttachedToWindowListener {
                rebindMainKeyboardInputListeners(mainView)
            }
            setOnFlickTextPreviewListener(tenKeyFlickTextPreviewListener)
            applyPalette(currentJasmineThemePalette())
            setUseThreeStateKeyboard(tenkeyUseThreeStateKeyboard)
            setUseQwertyNumberWhenThreeStateOff(true)
            setNumberOnlyLocked(currentInputType in numberTypes)
            setOnQwertyNumberModeRequestedListener {
                openNumberSymbolPanelFromTenKey()
            }
            setOnLongPressRepeatListener { key, isFirstTrigger ->
                handleTenKeyLongPressRepeat(
                    key = key,
                    isFirstTrigger = isFirstTrigger,
                    mainView = mainView,
                )
            }
            setOnLongPressRepeatEndListener { key ->
                if (key == Key.SideKeyDelete) {
                    finishDeleteKeyLongPressRepeat()
                }
            }
            setOnFlickListener(object : FlickListener {
                override fun onFlick(gestureType: GestureType, key: Key, char: Char?) {
                    Timber.d("Flick: $char $key $gestureType")
                    val insertString = inputString.value
                    val sb = StringBuilder()
                    val suggestionList = suggestionAdapter?.suggestions ?: emptyList()
                    when (gestureType) {
                        GestureType.Null -> {

                        }

                        GestureType.Down -> {
                            performKeyPressHapticFeedback()
                        }

                        GestureType.Tap -> {
                            handleTapAndFlick(
                                key = key,
                                char = char,
                                insertString = insertString,
                                sb = sb,
                                isFlick = false,
                                gestureType = gestureType,
                                suggestions = suggestionList,
                                mainView = mainView
                            )
                        }


                        else -> {
                            handleTapAndFlick(
                                key = key,
                                char = char,
                                insertString = insertString,
                                sb = sb,
                                isFlick = true,
                                gestureType = gestureType,
                                suggestions = suggestionList,
                                mainView = mainView
                            )
                        }
                    }
                }
            })
            setOnInputModeChangedListener { inputMode ->
                handleTenKeyInputModeChanged(inputMode, mainView)
            }
        }
    }

    private fun handleTenKeyInputModeChanged(
        inputMode: InputMode,
        mainView: MainLayoutBinding
    ) {
        currentInputModeForSession = inputMode
        setTenkeyIconsInHenkan(inputString.value, mainView)
    }

    private fun updateSuggestionsForFloatingCandidate(
        suggestions: List<CandidateItem>,
        highlightedAbsoluteIndex: Int? = null
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post {
                updateSuggestionsForFloatingCandidate(
                    suggestions = suggestions,
                    highlightedAbsoluteIndex = highlightedAbsoluteIndex
                )
            }
            return
        }
        Timber.d("updateSuggestionsForFloatingCandidate: $suggestions")
        fullSuggestionsList = suggestions
        highlightedAbsoluteIndex?.let { absoluteIndex ->
            if (suggestions.isNotEmpty() && absoluteIndex != RecyclerView.NO_POSITION) {
                val safeIndex = absoluteIndex.coerceIn(0, suggestions.lastIndex)
                currentPage = safeIndex / PAGE_SIZE
                currentHighlightIndex = safeIndex % PAGE_SIZE
            } else {
                currentPage = 0
                currentHighlightIndex = RecyclerView.NO_POSITION
            }
        } ?: run {
            currentPage = 0
        }
        displayCurrentPage()
    }

    private fun displayCurrentPage() {
        if (fullSuggestionsList.isEmpty()) {
            Timber.d("onUpdateCursorAnchorInfo displayCurrentPage empty called")
            listAdapter.submitList(emptyList())
            physicalKeyboardOverlayController.dismissFloatingCandidate()
            return
        }

        val startIndex = currentPage * PAGE_SIZE
        val endIndex = (startIndex + PAGE_SIZE).coerceAtMost(fullSuggestionsList.size)
        val suggestionsForPage = fullSuggestionsList.subList(startIndex, endIndex)

        val itemsToShow = mutableListOf<CandidateItem>()
        itemsToShow.addAll(suggestionsForPage)

        val totalPages = (fullSuggestionsList.size + PAGE_SIZE - 1) / PAGE_SIZE
        if (totalPages > 1) {
            val pagerLabel = "▶ (${currentPage + 1}/$totalPages)"
            itemsToShow.add(CandidateItem(word = pagerLabel, length = (1).toUByte()))
        }
        listAdapter.submitList(itemsToShow) {
            listAdapter.updateHighlightPosition(currentHighlightIndex)
            Timber.d("floatingCandidateNextItem (after update): ${listAdapter.getHighlightedItem()} [$itemsToShow]")
        }
    }

    private fun handleTapAndFlick(
        key: Key,
        char: Char?,
        insertString: String,
        sb: StringBuilder,
        isFlick: Boolean,
        gestureType: GestureType,
        suggestions: List<Candidate>,
        mainView: MainLayoutBinding
    ) {
        when (key) {
            Key.NotSelected -> {}
            Key.SideKeyEnter -> {
                if (insertString.isNotEmpty()) {
                    handleNonEmptyInputEnterKey(suggestions, mainView, insertString)
                } else {
                    handleEmptyInputEnterKey(mainView)
                }
            }

            Key.KeyDakutenSmall -> {
                handleDakutenSmallLetterKey(
                    sb = sb,
                    isFlick = isFlick,
                    char = char,
                    insertString = insertString,
                    mainView = mainView,
                    gestureType = gestureType
                )
            }

            Key.SideKeyCursorLeft -> {
                if (isHenkan.get()) {
                    handleDeleteKeyInHenkan(suggestions, insertString)
                } else {
                    handleLeftCursor(gestureType, insertString)
                }
            }

            Key.SideKeyCursorRight -> {
                if (isHenkan.get()) {
                    handleJapaneseModeSpaceKey(
                        mainView, suggestions, insertString
                    )
                } else {
                    actionInRightKeyPressed(gestureType, insertString)
                }
            }

            Key.SideKeyDelete -> {
                if (!isFlick) {
                    handleDeleteKeyTap(insertString, suggestions)
                }
            }

            Key.SideKeyInputMode -> {
                setTenkeyIconsInHenkan(insertString, mainView)
            }

            Key.SideKeyPreviousChar -> {
                when (currentTenkeyInputMode(mainView)) {
                    is InputMode.ModeNumber -> {

                    }

                    else -> {
                        if (!isFlick) setNextReturnInputCharacter(insertString)
                    }
                }
            }

            Key.SideKeySpace -> {
                if (gestureType == GestureType.FlickLeft) {
                    val isHankaku = hankakuPreference == true
                    if (isHankaku) {
                        handleSpaceKeyClick(false, insertString, suggestions, mainView)
                    } else {
                        handleSpaceKeyClick(true, insertString, suggestions, mainView)
                    }
                } else {
                    val isHankaku = hankakuPreference == true
                    handleSpaceKeyClick(isHankaku, insertString, suggestions, mainView)
                }
            }

            Key.SideKeySymbol -> {
                if (currentInputType in numberTypes) return
                _keyboardSymbolViewState.value = SymbolKeyboardState(
                    isShown = !_keyboardSymbolViewState.value.isShown
                )
                stringInTail.set("")
                finishComposingText()
                setComposingText("", 0)
            }

            else -> {
                if (isFlick) {
                    handleFlick(char, insertString, sb, mainView)
                } else {
                    handleTap(char, insertString, sb, mainView)
                }
            }
        }
    }

    private fun handleFlick(
        char: Char?, insertString: String, sb: StringBuilder, _mainView: MainLayoutBinding
    ) {
        if (isHenkan.get()) {
            commitCurrentHenkanForNewInput()
            char?.let {
                sendCharFlick(
                    charToSend = it, insertString = "", sb = sb
                )
            }
            isContinuousTapInputEnabled.set(true)
            lastFlickConvertedNextHiragana.set(true)
        } else {
            char?.let {
                sendCharFlick(
                    charToSend = it, insertString = insertString, sb = sb
                )
            }
            isContinuousTapInputEnabled.set(true)
            lastFlickConvertedNextHiragana.set(true)
        }
    }

    private fun handleTap(
        char: Char?, insertString: String, sb: StringBuilder, _mainView: MainLayoutBinding
    ) {
        char?.let {
            if (dispatchDirectTextIfNeeded(it.toString())) return
        }
        if (isHenkan.get()) {
            commitCurrentHenkanForNewInput()
            char?.let {
                sendCharTap(
                    charToSend = it, insertString = "", sb = sb
                )
            }
        } else {
            char?.let {
                sendCharTap(
                    charToSend = it, insertString = insertString, sb = sb
                )
            }
        }
    }

    private fun Char.toRomajiQwertyOutputChar(): Char {
        return toRomajiQwertyOutputChar(
            useHankakuNumber = false,
            useHankakuSymbol = false
        )
    }

    private fun Char.shouldApplyRomajiQwertyWidthPreference(): Boolean {
        return isLowerCase() ||
                isAsciiDigitForRomajiQwerty() ||
                isAsciiSymbolForRomajiQwerty()
    }

    private fun Char.shouldUseRomajiQwertyOutputCharAfterShift(): Boolean {
        return !hardKeyboardShiftPressd || shouldApplyRomajiQwertyWidthPreference()
    }


    private var keyboardSelectionPopupWindow: PopupWindow? = null

    private fun shouldShowCandidateLongPressActions(candidate: Candidate): Boolean {
        return candidate.type == CANDIDATE_TYPE_LEARNED_DICTIONARY ||
            isNgWordEnable == true
    }

    private fun showCandidateLongPressActions(
        insertString: String, candidate: Candidate, candidatePosition: Int
    ) {
        showCandidateLongPressActionsPopup(
            insertString = insertString,
            candidate = candidate,
            candidatePosition = candidatePosition,
        )
    }

    private fun showCandidateLongPressActionsPopup(
        insertString: String,
        candidate: Candidate,
        candidatePosition: Int,
    ) {
        mainLayoutBinding?.let { mainView ->
            val inflater = getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
            val popupView = inflater.inflate(R.layout.popup_list_layout, mainView.root, false)
            val listView = popupView.findViewById<ListView>(R.id.popup_listview)

            listView.choiceMode = ListView.CHOICE_MODE_SINGLE

            val actions = buildList {
                if (candidate.type == CANDIDATE_TYPE_LEARNED_DICTIONARY) {
                    add(CandidateLongPressAction.ForgetLearnedEntry)
                }
                if (isNgWordEnable == true) {
                    add(CandidateLongPressAction.HideWord)
                }
                add(CandidateLongPressAction.Close)
            }

            val items = actions.map { action ->
                when (action) {
                    CandidateLongPressAction.ForgetLearnedEntry ->
                        getString(R.string.candidate_action_forget_learning)
                    CandidateLongPressAction.HideWord -> "この単語を非表示"
                    CandidateLongPressAction.Close -> getString(R.string.candidate_action_close)
                }
            }

            val adapter = ArrayAdapter(this, R.layout.list_item_layout, items)
            listView.adapter = adapter

            keyboardSelectionPopupWindow = PopupWindow(
                popupView,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                true
            )
            listView.setOnItemClickListener { _, _, position, _ ->
                Timber.d("candidate long click: $candidate $candidatePosition")
                val selectedAction = actions.getOrNull(position)
                when (selectedAction) {
                    CandidateLongPressAction.ForgetLearnedEntry -> {
                        val reading = resolveLearnedCandidateReading(insertString, candidate)
                        if (reading.isNotEmpty()) {
                            ioScope.launch {
                                learnRepository.deleteByInputAndOutput(
                                    input = reading,
                                    output = candidate.string,
                                )
                                withContext(Dispatchers.Main) {
                                    requestCandidateRefresh(CandidateShowFlag.Updating)
                                }
                            }
                        }
                    }

                    CandidateLongPressAction.HideWord -> {
                        ioScope.launch {
                            val exist = ngWordRepository.exists(
                                yomi = insertString, tango = candidate.string
                            )
                            if (!exist) {
                                ngWordRepository.addNgWord(
                                    yomi = insertString, tango = candidate.string
                                )
                                withContext(Dispatchers.Main) {
                                    requestCandidateRefresh(CandidateShowFlag.Updating)
                                }
                            }
                        }
                    }

                    CandidateLongPressAction.Close, null -> Unit
                }
                keyboardSelectionPopupWindow?.dismiss()
            }

            keyboardSelectionPopupWindow?.let { popupWindow ->
                physicalKeyboardOverlayController.showPopupWindowSafely(
                    popupWindow = popupWindow,
                    anchorView = mainView.suggestionRecyclerView,
                    gravity = Gravity.TOP,
                    x = 0,
                    y = 0,
                    isInputViewActive = isInputViewActive,
                    source = "registerNGWord"
                )
            }
        }
    }

    private fun resolveLearnedCandidateReading(
        insertString: String,
        candidate: Candidate,
    ): String {
        candidate.yomi?.takeIf { it.isNotEmpty() }?.let { return it }
        val readingLength = candidate.length.toInt().coerceAtMost(insertString.length)
        return insertString.take(readingLength)
    }

    /**
     * 色の明るさを調整するヘルパー関数
     * @param color 元の色
     * @param factor 1.0より大＝明るく、1.0より小＝暗く
     */
    private fun manipulateColor(color: Int, factor: Float): Int {
        val a = Color.alpha(color)
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.argb(a, r, g, b)
    }

    /**
     * 全てのキーボードビューを確実に非表示にする
     */
    private fun hideAllKeyboards() {
        mainLayoutBinding?.let { keyboardSurfaceController.hideAllKeyboards(it) }
    }

    /**
     * 12 キーキーボードを表示するための統一された関数
     */
    private fun showTenKeyKeyboard() {
        hideAllKeyboards()
        _isNumberSymbolPanelShown.value = false
        mainLayoutBinding?.apply {
            keyboardView.isVisible = true
            suggestionRecyclerView.isVisible = true
            renderCurrentKeyboardStateOnActiveSurface()
            refreshBaselineInputBehaviorForCurrentKeyboard("keyboard layout change")
        }
    }

    private fun updateKeyboardLayout() {
        Timber.d("updateKeyboardLayout: ${isNumberSymbolPanelShown.value} $currentEnterKeyIndex")
        renderCurrentKeyboardStateOnActiveSurface()
    }

    private fun copyAction() {
        readSelectedTextOffMain { selectedText ->
            if (selectedText.isNotEmpty()) {
                copySelectedTextToClipboard(selectedText)
            }
        }
    }

    private fun readSelectedTextOffMain(onRead: (String) -> Unit) {
        val inputConnection = currentInputConnection ?: return
        ioScope.launch {
            val selectedText = runCatching {
                inputConnection.getSelectedText(0)?.toString().orEmpty()
            }.getOrDefault("")
            runOnMainThread {
                if (currentInputConnection === inputConnection) {
                    onRead(selectedText)
                }
            }
        }
    }

    private fun shareSelectedTextAction() {
        readSelectedTextOffMain { selectedText ->
            if (selectedText.isEmpty()) return@readSelectedTextOffMain
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, selectedText)
            }
            val chooser = Intent.createChooser(sendIntent, "Share text via").apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(chooser)
            clearSelection()
        }
    }

    private fun copySelectedTextToClipboard(selectedText: CharSequence) {
        val text = selectedText.toString()
        val isSensitive = currentInputType.isPassword()
        clipboardUtil.setClipBoard(text, isSensitive = isSensitive)
    }

    /**
     * クリップボードからの貼り付けアクション。
     */
    private fun pasteAction() {
        val inputConnection = currentInputConnection ?: return
        scope.launch {
            val item = withContext(Dispatchers.IO) {
                clipboardUtil.getPrimaryClipContent()
            }
            if (currentInputConnection !== inputConnection) return@launch
            when (item) {
                is ClipboardItem.Image -> {
                    commitBitmap(item.bitmap)
                }

                is ClipboardItem.Text -> {
                    if (item.text.isNotEmpty()) {
                        commitText(item.text, 1)
                    }
                }

                is ClipboardItem.Empty -> {
                    // Do nothing
                }
            }
        }
    }

    private fun cutAction() {
        readSelectedTextOffMain { selectedText ->
            if (selectedText.isNotEmpty()) {
                copySelectedTextToClipboard(selectedText)
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            }
        }
    }

    private fun showOrHideKeyboard() {
        if (isInputViewShown) {
            requestHideSelf(0)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                requestShowSelf(0)
            } else {
                val token = window?.window?.attributes?.token
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInputFromInputMethod(
                    token, InputMethodManager.SHOW_IMPLICIT
                )
            }
        }
        refreshCandidateStripContent()
    }

    /**
     * Bitmapを入力先アプリに送信します。
     * この関数を呼び出す前に、FileProviderが正しく設定されている必要があります。
     *
     * @param bitmap 送信するBitmapオブジェクト。
     */
    private fun commitBitmap(bitmap: Bitmap) {
        // ▼▼▼ ログ追加 ▼▼▼
        Timber.d("commitBitmap: 開始")

        // APIレベルが低い場合は何もせずに終了
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            Timber.w("このAPIレベルではcommitContentはサポートされていません。")
            return
        }

        // ▼▼▼ ログ追加 ▼▼▼
        // InputConnectionとEditorInfoが有効か確認
        val inputConnection = currentInputConnection
        val editorInfo = currentInputEditorInfo
        if (inputConnection == null || editorInfo == null) {
            Timber.e("commitBitmap: InputConnectionまたはEditorInfoがnullです。処理を中断します。")
            return
        }

        // ▼▼▼ ログ追加 ▼▼▼
        // ターゲットエディタがサポートするMIMEタイプをログに出力
        val supportedMimeTypes = editorInfo.contentMimeTypes ?: emptyArray()
        if (supportedMimeTypes.isEmpty()) {
            Timber.w("commitBitmap: ターゲットエディタはどのMIMEタイプもサポートしていません。")
        } else {
            Timber.d("commitBitmap: ターゲットエディタがサポートするMIMEタイプ: ${supportedMimeTypes.joinToString()}")
        }

        // ▼▼▼ ログ追加 ▼▼▼
        // "image/png"をサポートしているか確認
        val isPngSupported = supportedMimeTypes.any { mimeType ->
            ClipDescription.compareMimeTypes(mimeType, "image/png")
        }
        if (!isPngSupported) {
            Timber.w("commitBitmap: ターゲットエディタは 'image/png' をサポートしていません。")
            // ここで処理を中断するか、別の形式（例: "image/jpeg"）を試すか判断できます
        }

        ioScope.launch {
            val imageFile = withContext(Dispatchers.IO) {
                val cachePath = File(cacheDir, "images")
                cachePath.mkdirs()
                val file = File(cachePath, "clipboard_image.png")
                runCatching {
                    FileOutputStream(file).use { outputStream ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                    }
                    file
                }.onFailure {
                    Timber.e(it, "Bitmapのファイルへの保存に失敗しました")
                }.getOrNull()
            } ?: return@launch

            runOnMainThread {
                if (currentInputConnection !== inputConnection) return@runOnMainThread
                commitBitmapContent(inputConnection, editorInfo, imageFile)
            }
        }
    }

    private fun commitBitmapContent(
        inputConnection: InputConnection,
        editorInfo: EditorInfo,
        imageFile: File,
    ) {
        // 2. FileProviderを使用してContent URIを取得
        val contentUri: Uri
        try {
            val authority = "${applicationContext.packageName}.fileprovider"
            contentUri = FileProvider.getUriForFile(this, authority, imageFile)
            // ▼▼▼ ログ追加 ▼▼▼
            Timber.d("commitBitmap: Content URIを取得しました: $contentUri")
        } catch (e: IllegalArgumentException) {
            Timber.e(
                e, "FileProviderが正しく設定されていません。AndroidManifest.xmlを確認してください。"
            )
            return
        }

        // 3. InputContentInfoCompatを作成
        val mimeType = "image/png"
        val description = ClipDescription("Image from keyboard", arrayOf(mimeType))

        // ★★★ 修正点 ★★★
        // linkUri（3番目の引数）にはnullを渡します。
        // この引数はhttp/httpsのウェブURIを要求するため、content:// URIを渡すとクラッシュします。
        val inputContentInfo = InputContentInfoCompat(
            contentUri, description, null // linkUriはnullにする
        )

        // 4. 読み取り権限をターゲットアプリに付与
        val flags = InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION

        // ▼▼▼ ログ追加 ▼▼▼
        Timber.d("commitBitmap: commitContentを呼び出します...")

        // 5. コンテンツをコミット (InputConnectionCompatを使用)
        val didCommit = InputConnectionCompat.commitContent(
            inputConnection,
            editorInfo,
            inputContentInfo,
            flags,
            null // opts (Bundle) は通常nullで問題ありません
        )

        // ▼▼▼ ログ追加 ▼▼▼
        if (didCommit) {
            Timber.d("commitBitmap: コンテンツのコミットに成功しました。")
        } else {
            // このログは元のコードにもありますが、ここに来た場合の直前のログが重要になります
            Timber.e("commitBitmap: コンテンツのコミットに失敗しました。エディタが画像の挿入をサポートしていない可能性があります。")
            commitBitmapViaClipboard(contentUri)
        }
    }

    /**
     * クリップボード経由でBitmapを貼り付けます。
     * commitContentが失敗した場合のフォールバックとして使用します。
     *
     * @param contentUri 貼り付ける画像のContent URI
     */
    private fun commitBitmapViaClipboard(contentUri: Uri) {
        Timber.d("commitBitmapViaClipboard: 開始")
        try {
            clipboardUtil.setClipBoardUri(
                uri = contentUri,
                label = "Image",
                isSensitive = false
            )

            // 2. ターゲットアプリに読み取り権限を一時的に付与
            // (FileProviderのgrantUriPermissions属性がtrueなら不要な場合もあるが、明示的に行うのが安全)
            grantUriPermission(
                currentInputEditorInfo.packageName,
                contentUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            Timber.d("commitBitmapViaClipboard: クリップボードにコピー完了")

            // 3. 「貼り付け」コマンドを実行
            jasmineLeftContextCache.invalidate()
            val didPaste =
                currentInputConnection?.performContextMenuAction(android.R.id.paste) ?: false
            if (didPaste) {
                Timber.d("commitBitmapViaClipboard: 貼り付けコマンドの実行に成功")
            } else {
                Timber.w("commitBitmapViaClipboard: 貼り付けコマンドの実行に失敗")
                // ここでユーザーに「クリップボードにコピーしました。手動で貼り付けてください」と通知するのも良い
            }

        } catch (e: Exception) {
            Timber.e(e, "commitBitmapViaClipboard: 処理中に例外が発生")
        }
    }


    private fun smallConversionEnglish(
        sb: StringBuilder, insertString: String,
    ) {
        _dakutenPressed.value = true
        englishSpaceKeyPressed.set(false)

        if (insertString.isNotEmpty()) {
            val insertPosition = insertString.last()
            insertPosition.let { c ->
                if (!c.isHiragana()) {
                    c.getDakutenSmallChar()?.let { dakutenChar ->
                        setStringBuilderForConvertStringInHiragana(dakutenChar, sb, insertString)
                    }
                }
            }
        }
    }

    private fun resetKeyboard() {
        Timber.d("resetKeyboard called for showTenKeyKeyboard")
        showTenKeyKeyboard()
    }

    private fun isLandscapeOrientation(): Boolean {
        return resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    private fun refreshKeyboardForCurrentOrientation() {
        val mainView = mainLayoutBinding ?: return
        showTenKeyKeyboard()
        setKeyboardSizeSwitchKeyboard(mainView)
    }

    private fun handleLeftCursor(gestureType: GestureType, insertString: String) {
        handleLeftKeyPress(gestureType, insertString)
    }

    /**
     * テキスト中の「offset」位置から見て、一つ前のグラフェムクラスタ開始位置を返す。
     * 文字列先頭または取得失敗時は 0 を返す。
     */
    private fun previousGraphemeOffset(text: String, offset: Int): Int {
        if (offset <= 0) return 0
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val pos = it.preceding(offset)
        return if (pos == BreakIterator.DONE) 0 else pos
    }

    /**
     * テキスト中の「offset」位置から見て、一つ次のグラフェムクラスタ開始位置を返す。
     * 文字列末尾または取得失敗時は text.length を返す。
     */
    private fun nextGraphemeOffset(text: String, offset: Int): Int {
        if (offset >= text.length) return text.length
        val it = BreakIterator.getCharacterInstance()
        it.setText(text)
        val pos = it.following(offset)
        return if (pos == BreakIterator.DONE) text.length else pos
    }

////////////////////////////////////////////////////////////////////////////////
// ─────────────────────────────────────────────────────────────────────────────
//    extendOrShrinkLeftOneChar / extendOrShrinkSelectionRight の修正版
//    （グラフェムクラスタ単位で選択範囲を伸縮）
// ─────────────────────────────────────────────────────────────────────────────
////////////////////////////////////////////////////////////////////////////////

    /** 選択開始時の固定端（アンカー）。-1 は「未設定」を示す */
    private var anchorPos = -1

    /**
     * Shift + ← 相当：左へ「拡張グラフェムクラスタ」1つ分だけ伸ばす／縮める
     */
    private fun extendOrShrinkLeftOneChar() {
        val extracted = getExtractedText(ExtractedTextRequest(), 0) ?: return
        val textStr = extracted.text?.toString() ?: return
        val selStart = extracted.selectionStart
        val selEnd = extracted.selectionEnd

        // 0) まだ選択がない（キャレットのみ）
        if (selStart == selEnd) {
            // キャレットが先頭なら何もしない
            if (selStart == 0) return

            // アンカーを現在位置に固定
            anchorPos = selStart

            // 前のグラフェムクラスタ開始位置を取得して選択開始
            val newStart = previousGraphemeOffset(textStr, selStart)

            beginBatchEdit()
            finishComposingText()
            setSelection(newStart, selEnd)
            endBatchEdit()
            return
        }

        // 1) すでに選択がある
        val cursorOnLeft = (anchorPos == selEnd)   // カーソルが選択範囲の左端にあるか
        val cursorOnRight = (anchorPos == selStart) // カーソルが選択範囲の右端にあるか

        when {
            // 1-A: カーソルが左端 → さらに左へ1文字（グラフェム）分伸ばす
            cursorOnLeft -> {
                if (selStart == 0) return
                val newStart = previousGraphemeOffset(textStr, selStart)
                beginBatchEdit()
                finishComposingText()
                setSelection(newStart, selEnd)
                endBatchEdit()
            }

            // 1-B: カーソルが右端 → 右端を1文字（グラフェム）分縮める
            cursorOnRight -> {
                val newEnd = previousGraphemeOffset(textStr, selEnd)
                if (newEnd <= selStart) {
                    // 選択範囲がなくなるのでキャレットのみの状態に戻す
                    beginBatchEdit()
                    finishComposingText()
                    setSelection(selStart, selStart)
                    endBatchEdit()
                    anchorPos = -1
                } else {
                    beginBatchEdit()
                    finishComposingText()
                    setSelection(selStart, newEnd)
                    endBatchEdit()
                }
            }

            else -> {
                // 状態不整合ならアンカーをリセット
                anchorPos = -1
            }
        }
    }

    /**
     * Shift + → 相当：右へ「拡張グラフェムクラスタ」1つ分だけ伸ばす／縮める
     */
    private fun extendOrShrinkSelectionRight() {
        val extracted = getExtractedText(ExtractedTextRequest(), 0) ?: return
        val textStr = extracted.text?.toString() ?: return
        val selStart = extracted.selectionStart
        val selEnd = extracted.selectionEnd
        val textLen = textStr.length

        // 0) まだ選択がない（キャレットのみ）
        if (selStart == selEnd) {
            anchorPos = selStart
            if (selEnd < textLen) {
                val newEnd = nextGraphemeOffset(textStr, selEnd)
                beginBatchEdit()
                finishComposingText()
                setSelection(selStart, newEnd)
                endBatchEdit()
            }
            return
        }

        // 1) すでに選択がある
        val cursorIsOnRight = (anchorPos == selStart)
        if (cursorIsOnRight) {
            // 1-A: カーソルが右端 → さらに右へ1文字（グラフェム）分伸ばす
            if (selEnd < textLen) {
                val newEnd = nextGraphemeOffset(textStr, selEnd)
                beginBatchEdit()
                finishComposingText()
                setSelection(anchorPos, newEnd)
                endBatchEdit()
            }
        } else {
            // 1-B: カーソルが左端 → 左端を1文字（グラフェム）分縮める
            val newStart = nextGraphemeOffset(textStr, selStart)
            if (newStart >= selEnd) {
                // 選択範囲がなくなるのでキャレットのみの状態に戻す
                beginBatchEdit()
                finishComposingText()
                setSelection(selEnd, selEnd)
                endBatchEdit()
                anchorPos = -1
            } else {
                beginBatchEdit()
                finishComposingText()
                setSelection(newStart, selEnd)
                endBatchEdit()
            }
        }
    }

    /**
     * 入力フィールドの全文を全選択する
     */
    private fun selectAllText() {
        if (inputString.value.isNotEmpty()) return
        val request = ExtractedTextRequest()
        // 必要に応じて request.flags を設定（デフォルトで OK）
        val extracted: ExtractedText? = getExtractedText(request, 0)
        val fullText: CharSequence = extracted?.text ?: return
        // 3. テキスト長を取得
        val textLen = fullText.length
        if (textLen == 0) return
        // 4. 選択開始：先頭(0) → 選択終了：全文長
        // ※ beginBatchEdit() / endBatchEdit() で一連の編集をまとめると滑らか
        beginBatchEdit()
        finishComposingText() // もし変換中の文字列があれば確定しておく
        setSelection(0, textLen)
        endBatchEdit()
    }

    private fun clearSelection() {
        // 1. Get the current InputConnection
        val ic = currentInputConnection ?: return

        // 2. Request the extracted text so we know where the selection is
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return

        // 3. Determine where to collapse the cursor.
        //    If there is a selection, `selectionEnd` is the index after the last selected char.
        //    If there is no selection, selStart == selEnd, so this just keeps the cursor where it is.
        val collapsePos = extracted.selectionEnd

        if (collapsePos < 0) return

        // 4. Do a batch edit: finish any composing text, then collapse
        beginBatchEdit()
        finishComposingText()
        ic.setSelection(collapsePos, collapsePos)
        endBatchEdit()
    }

    private fun cancelHenkanByLongPressDeleteKey() {
        val insertString = inputString.value
        val selectedSuggestion = suggestionAdapter?.suggestions?.getOrNull(suggestionClickNum)

        suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
        suggestionClickNum = 0
        isFirstClickHasStringTail = false
        isContinuousTapInputEnabled.set(true)
        lastFlickConvertedNextHiragana.set(true)
        isHenkan.set(false)

        val spannableString = if (insertString.length == selectedSuggestion?.length?.toInt()) {
            SpannableString(insertString + stringInTail)
        } else {
            stringInTail.set("")
            SpannableString(insertString)
        }
        setComposingTextAfterEdit(
            inputString = insertString,
            spannableString = spannableString,
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.blue),
            textColor = null
        )
        mainLayoutBinding?.suggestionRecyclerView?.apply {
            scrollToPosition(0)
        }
    }

    private fun resolveNonLoadingCandidateIndex(
        suggestions: List<Candidate>,
        insertString: String,
        requestedIndex: Int
    ): Int? {
        if (suggestions.isEmpty()) return null
        return requestedIndex.coerceIn(0, suggestions.lastIndex)
    }

    @OptIn(FlowPreview::class)
    private fun startScope(mainView: MainLayoutBinding) = scope.launch {
        launch {
            var prevFlag: CandidateShowFlag? = null
            candidateRefreshRequests.collectLatest { request ->
                deleteLongPressConversionGate.onCandidateRefreshStarted()
                val currentFlag = request.flag
                val insertString = request.input
                Timber.d(
                    "candidateRefresh: session=%d revision=%d input=[%s] tail=[%s] previous=%s current=%s",
                    request.sessionId,
                    request.revision,
                    insertString,
                    stringInTail,
                    prevFlag,
                    currentFlag,
                )
                if (CandidateRefreshTransitionPolicy.shouldEnterActiveCandidatePhase(
                        previousFlag = prevFlag,
                        currentFlag = currentFlag,
                        input = insertString,
                    )
                ) {
                    candidatesShownForCandidateStrip = true
                    refreshCandidateStripContent(candidatesShown = true)
                    when {
                        physicalKeyboardEnable.replayCache.isEmpty() && (mainView.keyboardView.isVisible || mainView.numberSymbolPanel.isVisible) -> {
                            if (!suppressSuggestions) {
                                animateSuggestionImageViewVisibility(
                                    mainView.suggestionVisibility, true
                                )
                            }
                        }

                        (physicalKeyboardEnable.replayCache.isNotEmpty() && !physicalKeyboardEnable.replayCache.first()) &&
                                (mainView.keyboardView.isVisible ||
                                        mainView.numberSymbolPanel.isVisible) -> {
                            animateSuggestionImageViewVisibility(
                                mainView.suggestionVisibility, true
                            )
                        }

                    }
                    updateUIinHenkan(mainView, insertString)
                }
                when (currentFlag) {
                    CandidateShowFlag.Idle -> {
                        setSuggestionAdaptersOnMain(emptyList())
                        if (stringInTail.get().isEmpty()) {
                            candidatesShownForCandidateStrip = false
                            if (mainView.suggestionVisibility.isVisible) {
                                animateSuggestionImageViewVisibility(
                                    mainView.suggestionVisibility, false
                                )
                            }
                            setKeyboardHeightDefault(mainView)
                            countToggleKatakana = 0
                        }
                        refreshCandidateStripContent(
                            candidatesShown = false,
                        )
                    }

                    CandidateShowFlag.Updating -> {
                        val candidateStripActive = insertString.isNotEmpty()
                        candidatesShownForCandidateStrip = candidateStripActive
                        refreshCandidateStripContent(candidatesShown = candidateStripActive)
                        val softwareKeyboardVisible =
                            physicalKeyboardEnable.replayCache.firstOrNull() != true
                        val normalKeyboardSurfaceVisible =
                            mainView.keyboardView.isVisible ||
                                mainView.numberSymbolPanel.isVisible
                        if (
                            candidateStripActive &&
                            softwareKeyboardVisible &&
                            normalKeyboardSurfaceVisible
                        ) {
                            // セッション最初の Updating でも候補欄の高さを保証する。
                            setKeyboardHeightWithAdditional(mainView)
                        } else if (!candidateStripActive && normalKeyboardSurfaceVisible) {
                            setKeyboardHeightDefault(mainView)
                        }
                        try {
                            setSuggestionOnView(insertString, mainView)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.e(
                                e,
                                "Candidate refresh failed: session=%d revision=%d input=[%s]",
                                request.sessionId,
                                request.revision,
                                insertString,
                            )
                        }
                    }
                }
                prevFlag = CandidateRefreshTransitionPolicy.nextUiPreviousFlag(
                    currentFlag = currentFlag,
                    input = insertString,
                )
            }
        }

        launch {
            suggestionViewStatus.collectLatest { isVisible ->
                Timber.d("suggestionViewStatus: $isVisible")
                updateSuggestionViewVisibility(mainView, isVisible)
            }
        }

        launch {
            keyboardSymbolViewState.collectLatest { isSymbolKeyboardShow ->
                Timber.d("keyboardSymbolViewState: $isSymbolKeyboardShow")
                setKeyboardSizeSwitchKeyboard(mainView)
                setKeyboardSizeForHeightSymbol(mainView, isSymbolKeyboardShow.isShown)
                mainView.apply {
                    refreshCandidateStripContent()
                    if (isSymbolKeyboardShow.isShown) {
                        when {



                            keyboardView.isVisible -> {
                                keyboardView.visibility = View.INVISIBLE
                            }

                            numberSymbolPanel.isVisible -> {
                                numberSymbolPanel.visibility = View.INVISIBLE
                            }
                        }
                        animateViewVisibility(keyboardSymbolView, true)
                        suggestionRecyclerView.isVisible = false
                        setSymbols(mainView)
                    } else {
                        when {
                            keyboardView.isInvisible -> {
                                keyboardView.isVisible = true
                            }

                            numberSymbolPanel.isInvisible -> {
                                numberSymbolPanel.isVisible = true
                            }

                        }
                    
                        animateViewVisibility(keyboardSymbolView, false)
                        suggestionRecyclerView.isVisible = true
                    }
                }
            }
        }

        launch {
            isNumberSymbolPanelShown.collectLatest {
                Timber.d("isNumberSymbolPanelShown value: $it")
                refreshCandidateStripContent()
                renderCurrentKeyboardStateOnActiveSurface()
            }
        }

        launch {
            romajiMapRepository.getActiveMap().map { entity ->
                entity?.let {
                    Pair(it.mapData, it.isDeletable)
                } ?: Pair(romajiMapRepository.getDefaultMapData(), false)
            }.distinctUntilChanged().collectLatest { (activeMapData, isDeletable) ->
                val converterMap = if (!isDeletable) {
                    activeMapData.mapKeys { (key, _) -> key.toZenkaku() }
                } else {
                    activeMapData
                }
                isDefaultRomajiHenkanMap = !isDeletable
                romajiConverter = RomajiKanaConverter(converterMap)
            }
        }

        launch {
        }

        launch {
            ngWordRepository.getAllNgWordsFlow().collectLatest { ngWords ->
                _ngWordsList.value = ngWords.distinct()
                _ngPattern.value = ngWords.joinToString("|") { Pattern.quote(it.tango) }.toRegex()
            }
        }

        launch {
            physicalKeyboardEnable.collect { isPhysicalKeyboardEnable ->
                Timber.d("physicalKeyboardEnable: $isPhysicalKeyboardEnable")
                if (isPhysicalKeyboardEnable) {
                    ensurePhysicalKeyboardPopupWindows()

                    val showInputModeText = when (currentInputModeForSession) {
                        InputMode.ModeJapanese -> "あ"
                        InputMode.ModeEnglish -> "A"
                        InputMode.ModeNumber -> "A"
                    }

                    physicalKeyboardOverlayController.setDockText(showInputModeText)
                    (mainView.root.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
                        params.width = ViewGroup.LayoutParams.MATCH_PARENT
                        params.height = getScreenHeight(this@IMEService)
                        mainView.root.layoutParams = params
                    }
                    prepareNormalRootForPhysicalKeyboard(mainView)
                    requestCursorUpdates(
                        InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR
                    )
                    physicalKeyboardOverlayController.showDockIfNeeded(
                        anchorView = mainView.root,
                        isInputViewActive = isInputViewActive,
                    )

                    listAdapter.updateHighlightPosition(-1)
                    currentHighlightIndex = -1
                    isHenkan.set(false)
                } else {
                    requestCursorUpdates(0)
                    physicalKeyboardOverlayController.dismissCandidateAndDock()

                    mainView.root.alpha = 1f
                    setKeyboardSizeForHeightPhysicalKeyboard(mainView)
                    applyNormalKeyboardChrome(mainView)
                }
                Timber.d("isPhysicalKeyboardEnable: $isPhysicalKeyboardEnable")
            }
        }

        launch {
            physicalKeyboardShortcutRepository.getEnabled().collectLatest {
                physicalKeyboardShortcuts = it
            }
        }

        launch {
            inputString.collect { string ->
                try {
                    measureDebugStage("IMEService.input.immediate") {
                        processInputString(string, mainView)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Immediate input processing failed: input=[%s]", string)
                    if (string.isNotEmpty() && inputString.value == string) {
                        applyRawComposingFallback(string)
                    }
                }
            }
        }

    }


    private fun minMaxNormalize(values: List<Float>): List<Float> {
        if (values.isEmpty()) return emptyList()
        val minValue = values.minOrNull() ?: return List(values.size) { 1.0f }
        val maxValue = values.maxOrNull() ?: return List(values.size) { 1.0f }
        val span = maxValue - minValue
        if (span <= 1e-6f) return List(values.size) { 1.0f }
        return values.map { (it - minValue) / span }
    }

    private fun minMaxNormalizeFinite(values: List<Float>): List<Float> {
        if (values.isEmpty()) return emptyList()

        val result = MutableList(values.size) { 0.0f }
        val finiteValues = values.withIndex().filter { it.value.isFinite() }
        if (finiteValues.isEmpty()) return result

        val minValue = finiteValues.minOf { it.value }
        val maxValue = finiteValues.maxOf { it.value }
        val span = maxValue - minValue

        if (span <= 1e-6f) {
            finiteValues.forEach { result[it.index] = 1.0f }
            return result
        }

        finiteValues.forEach {
            result[it.index] = (it.value - minValue) / span
        }
        return result
    }

    private suspend fun awaitNextCandidateVsync() {
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                val choreographer = Choreographer.getInstance()
                val callback = Choreographer.FrameCallback {
                    if (continuation.isActive) continuation.resume(Unit)
                }
                continuation.invokeOnCancellation {
                    mainHandler.post { choreographer.removeFrameCallback(callback) }
                }
                choreographer.postFrameCallback(callback)
            }
        }
    }

    private suspend fun updateDisplayedCandidates(
        insertString: String,
        candidates: List<Candidate>,
        token: CandidateRequestToken? = null,
    ) {
        if (!shouldApplyCandidateResult(insertString, token)) {
            return
        }
        if (pendingCandidateDisplayInput == insertString) {
            pendingCandidateDisplayInput = ""
        }
        val localCandidates = candidates
        val displayedCandidates = localCandidates
        if (physicalKeyboardEnable.replayCache.isNotEmpty() && physicalKeyboardEnable.replayCache.first()) {
            if (!suppressSuggestions) {
                updateFloatingCandidatesOnMain(
                    candidates = localCandidates.map {
                        CandidateItem(
                            word = it.string, length = it.length
                        )
                    },
                    insertString = insertString
                )
            }
        } else {
            if (!suppressSuggestions) {
                updateSuggestionAdaptersOnMain(
                    candidates = displayedCandidates,
                    insertString = insertString,
                    fullCandidates = localCandidates,
                    token = token,
                )
            }
        }

    }

    private fun shouldApplyCandidateResult(
        requestInput: String,
        token: CandidateRequestToken? = null,
    ): Boolean {
        return deleteLongPressConversionGate.mayApplyCandidateResult() &&
                !suppressSuggestions &&
                requestInput.isNotEmpty() &&
                inputString.value == requestInput &&
                (token == null || candidateRequestTracker.isCurrent(token))
    }

    private fun clearSuggestionStateAfterCommit() {
        setSuggestionAdaptersOnMain(emptyList())
        filteredCandidateList = emptyList()
        if (physicalKeyboardEnable.replayCache.isNotEmpty() && physicalKeyboardEnable.replayCache.first()) {
            updateSuggestionsForFloatingCandidate(emptyList())
            listAdapter.updateHighlightPosition(-1)
            currentHighlightIndex = -1
        }
        requestCandidateRefresh(CandidateShowFlag.Idle)
    }

    private fun clearSuggestionStateAfterEditorSelectionChange() {
        val hasStaleCandidateState =
            candidateStripController.currentCandidates.isNotEmpty() ||
                candidateStripController.currentFullCandidates.isNotEmpty() ||
                filteredCandidateList?.isNotEmpty() == true ||
                candidateStripController.currentContent is CandidateStripContent.Candidates ||
                candidatesShownForCandidateStrip ||
                candidateRefreshRequests.value.flag != CandidateShowFlag.Idle
        if (hasStaleCandidateState) {
            clearSuggestionStateAfterCommit()
        }
    }

    private fun commonPrefixLength(a: String, b: String): Int {
        val n = minOf(a.length, b.length)
        var i = 0
        while (i < n && a[i] == b[i]) i++
        return i
    }

    private fun String.duplicateCharCount(): Int {
        val counts = this.groupingBy { it }.eachCount()
        return counts.values.sumOf { (it - 1).coerceAtLeast(0) } // 2回目以降の総数
    }

    private fun updateKeyboardLayout(
        mainView: MainLayoutBinding,
        isSymbolOverride: Boolean? = null,
    ) {
        val orientation = resources.configuration.orientation
        val isPortrait = orientation == Configuration.ORIENTATION_PORTRAIT
        val candidateHeightDp = if (isPortrait) {
            candidateViewHeightPreferenceValue ?: 46
        } else {
            candidateViewLandScapeHeightPreferenceValue ?: 30
        }
        keyboardSurfaceController.updateKeyboardLayout(
            mainView = mainView,
            palette = currentJasmineThemePalette(),
            isSymbol = isSymbolOverride ?: keyboardSymbolViewState.value.isShown,
            candidateListExpanded = !suggestionViewStatus.value,
            candidateHeightDp = candidateHeightDp,
            systemBottomInsetPx = systemBottomInset,
            orientation = orientation,
            arrowDropUpDrawable = cachedArrowDropUpDrawable,
        )
    }

    private fun setKeyboardSizeForHeightPhysicalKeyboard(mainView: MainLayoutBinding) {
        Timber.d("Keyboard Height: setKeyboardSizeForHeight called $hasHardwareKeyboardConnected")
        updateKeyboardLayout(mainView)
    }

    private fun setKeyboardSizeForHeightSymbol(mainView: MainLayoutBinding, isSymbol: Boolean) {
        Timber.d("Keyboard Height: setKeyboardSizeForHeightSymbol called")
        updateKeyboardLayout(mainView, isSymbolOverride = isSymbol)
    }

    private fun setKeyboardHeightWithAdditional(mainView: MainLayoutBinding) {
        Timber.d("Keyboard Height: setKeyboardHeightWithAdditional called")
        if (currentInputType.isPassword()) return
        updateKeyboardLayout(mainView = mainView)
    }

    private fun setKeyboardHeightDefault(mainView: MainLayoutBinding) {
        Timber.d("Keyboard Height: setKeyboardHeightDefault called")
        updateKeyboardLayout(mainView)
    }

    private fun setKeyboardSizeSwitchKeyboard(mainView: MainLayoutBinding) {
        Timber.d("Keyboard Height: setKeyboardSizeSwitchKeyboard called")
        updateKeyboardLayout(mainView)
    }

    private fun updateSuggestionViewVisibility(
        mainView: MainLayoutBinding, isVisible: Boolean
    ) {
        val candidateListExpanded = !isVisible
        setViewVisibleInstant(mainView.candidatesRowView, candidateListExpanded)
        candidateStripController.applyCandidateListExpansionChrome(
            mainView = mainView,
            palette = currentJasmineThemePalette(),
            expanded = candidateListExpanded,
            collapsedIcon = isVisible,
            arrowDropDownDrawable = cachedArrowDropDownDrawable,
            arrowDropUpDrawable = cachedArrowDropUpDrawable,
            onHideCollapseOverlay = { keyboardSurfaceController.hideExpandedCollapseOverlay() },
        )
        mainView.candidatesRowView.scrollToPosition(0)
        if (isVisible) {
            mainLayoutBinding?.apply {
                when {
                    keyboardView.visibility == View.INVISIBLE ->
                        keyboardView.visibility = View.VISIBLE
                    numberSymbolPanel.visibility == View.INVISIBLE ->
                        numberSymbolPanel.visibility = View.VISIBLE
                }
            }
        } else {
            mainLayoutBinding?.apply {
                when {
                    keyboardView.isVisible -> keyboardView.visibility = View.INVISIBLE
                    numberSymbolPanel.isVisible -> numberSymbolPanel.visibility = View.INVISIBLE
                }
            }
        }
        if (candidateListExpanded) {
            submitExpandedCandidateList()
        }
        updateKeyboardLayout(mainView)
    }

    private fun submitExpandedCandidateList() {
        val isPortrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val submitted = candidateStripController.submitExpandedCandidateList(
            mainView = mainLayoutBinding,
            isPortrait = isPortrait,
            columnNum = currentSuggestionColumnNum(isPortrait),
        )
        if (!submitted) {
            refreshCandidateStripContent(candidatesShown = true)
        }
    }

    private fun setViewVisibleInstant(view: View, isVisible: Boolean) {
        view.animate().cancel()
        view.translationY = 0f
        view.visibility = if (isVisible) View.VISIBLE else View.GONE
    }

    private fun animateViewVisibility(
        mainView: View, isVisible: Boolean, withAnimation: Boolean = true
    ) {
        mainView.animate().cancel()

        if (isVisible) {
            mainView.visibility = View.VISIBLE

            if (withAnimation) {
                mainView.translationY = mainView.height.toFloat() // Start from hidden position
                mainView.animate().translationY(0f) // Animate to visible position
                    .setDuration(150).setInterpolator(AccelerateDecelerateInterpolator()).start()
            } else {
                mainView.translationY = 0f
            }
        } else {
            if (withAnimation) {
                mainView.translationY = 0f
                mainView.animate().translationY(mainView.height.toFloat()).setDuration(200)
                    .setInterpolator(AccelerateDecelerateInterpolator()).withEndAction {
                        mainView.visibility = View.GONE
                    }.start()
            } else {
                mainView.visibility = View.GONE
            }
        }
    }

    private fun animateSuggestionImageViewVisibility(
        mainView: View, isVisible: Boolean
    ) {
        mainView.post {
            mainView.pivotX = mainView.width / 2f
            mainView.pivotY = mainView.height / 2f

            if (isVisible) {
                mainView.visibility = View.VISIBLE
                mainView.scaleX = 0f
                mainView.scaleY = 0f

                mainView.animate().scaleX(1f).scaleY(1f).setDuration(200)
                    .setInterpolator(AccelerateDecelerateInterpolator()).withEndAction {
                        mainView.scaleX = 1f
                        mainView.scaleY = 1f
                    }.start()
            } else {
                mainView.visibility = View.VISIBLE
                mainView.scaleX = 1f
                mainView.scaleY = 1f

                mainView.animate().scaleX(0f).scaleY(0f).setDuration(200)
                    .setInterpolator(AccelerateDecelerateInterpolator()).withEndAction {
                        mainView.visibility = View.GONE
                        mainView.scaleX = 1f
                        mainView.scaleY = 1f
                    }.start()
            }
        }
    }

    private fun processInputString(
        string: String, mainView: MainLayoutBinding,
    ) {
        defaultInputFinalizeJob?.cancel()
        defaultInputFinalizeJob = null
        if (string.isNotEmpty()) {
            if (deleteLongPressConversionGate.shouldRenderRawComposing(string)) {
                setComposingText(string, 1)
                refreshCandidateStripContent()
                return
            }
            if (suppressSuggestions) {
                setComposingText(string, 1)
                refreshCandidateStripContent()
                return
            }
            if (isNumberSymbolPanelShown.value) {
                handleTenKeyQwertyInput(string)
            } else {
                handleDefaultInput(string)
            }
        } else {
            if (stringInTail.get().isNotEmpty()) {
                setComposingText(stringInTail.get(), 1)
            } else {
                setDrawableToEnterKeyCorrespondingToImeOptions(mainView)
            }
            filteredCandidateList = emptyList()
            resetInputString()
            hardKeyboardShiftPressd = false
            initialCursorDetectInFloatingCandidateView = false
            initialCursorXPosition = 0
            if (physicalKeyboardEnable.replayCache.isNotEmpty() && physicalKeyboardEnable.replayCache.first()) {
                updateSuggestionsForFloatingCandidate(emptyList())
                listAdapter.updateHighlightPosition(-1)
                currentHighlightIndex = -1
            }
            mainView.keyboardView.apply {
                setSideKeySpaceDrawable(
                    cachedSpaceDrawable
                )
                when (currentInputMode.value) {
                    InputMode.ModeEnglish,
                    InputMode.ModeJapanese -> {
                        setBackgroundSmallLetterKey()
                    }

                    InputMode.ModeNumber -> {
                        setNumberSmallKeyPresentation()
                    }
                }
            }
        }
        refreshCandidateStripContent()
    }

    /**
     * TenKeyQWERTYモードの入力処理を担当します。
     */
    private fun handleTenKeyQwertyInput(string: String) {
        val spannable = createSpannableWithTail(string)
        requestCandidateRefresh(CandidateShowFlag.Updating, string)
        setComposingTextPreEdit(
            inputString = string,
            spannableString = spannable,
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.char_in_edit_color),
            textColor = null
        )
        setComposingTextAfterEdit(
            inputString = string,
            spannableString = spannable,
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.blue),
            textColor = null
        )
    }

    /**
     * TenKeyQWERTY以外のモードの入力処理を担当します。
     */
    private fun handleDefaultInput(string: String) {
        val spannable = createSpannableWithTail(string)
        setComposingTextPreEdit(
            inputString = string,
            spannableString = spannable,
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.char_in_edit_color),
            textColor = null
        )
        requestCandidateRefresh(CandidateShowFlag.Updating, string)
        scheduleDefaultInputFinalize(string)
    }

    private fun scheduleDefaultInputFinalize(string: String) {
        val timeToDelay = delayTime?.toLong() ?: DEFAULT_DELAY_MS
        defaultInputFinalizeJob = scope.launch {
            measureDebugStage("IMEService.input.finalizeDelay") {
                delay(timeToDelay)
            }

            if (inputString.value != string) {
                return@launch
            }

            val shouldCommitOriginalText =
                inputString.value.isNotEmpty() && !isHenkan.get() && !englishSpaceKeyPressed.get()

            if (shouldCommitOriginalText) {
                isContinuousTapInputEnabled.set(true)
                lastFlickConvertedNextHiragana.set(true)
                setComposingTextAfterEdit(
                    inputString = string,
                    spannableString = createSpannableWithTail(string),
                    backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.blue),
                    textColor = null
                )
            }
        }
    }

    /**
     * サジェスト候補リストの先頭にある文字列を取得し、編集後のテキストとして設定します。
     * このロジックは複数箇所で使われるため、関数として抽出しました。
     */
    private fun getCandidateCommitString(candidate: Candidate): String {
        return if (candidate.type == (15).toByte()) {
            candidate.string.correctReading().first
        } else {
            candidate.string
        }
    }

    private fun requestCandidateRefresh(
        flag: CandidateShowFlag,
        input: String = inputString.value,
    ) {
        candidateRefreshCoordinator.request(input = input, flag = flag)
    }

    private fun applyRawComposingFallback(input: String) {
        setComposingTextAfterEdit(
            inputString = input,
            spannableString = createSpannableWithTail(input),
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.blue),
            textColor = null,
        )
    }

    /**
     * 末尾文字列を結合したSpannableStringを生成します。
     */
    private fun createSpannableWithTail(text: String): SpannableString {
        return SpannableString(text + stringInTail.get())
    }

    private fun resetInputString() {
        Timber.d("resetInputString detect: [${stringInTail.get()}]")
        jasmineLeftContextCache.invalidate()
        val henkanActive = isHenkan.get()
        if (!henkanActive) {
            requestCandidateRefresh(CandidateShowFlag.Idle)
        }
    }

    private fun resolveBaselineInputBehavior(): ResolvedInputBehavior {
        return inputBehaviorResolver.resolve(currentInputType)
    }

    private fun applyEffectiveInputBehavior(reason: String) {
        val previousInputBehavior = currentInputBehavior
        currentInputBehavior = RuntimeInputBehaviorPolicy.effective(
            baseline = baselineInputBehavior,
            shortcutOverride = null,
        )
        Timber.d(
            "applyEffectiveInputBehavior: reason=$reason baseline=$baselineInputBehavior " +
                    "current=$currentInputBehavior"
        )

        if (
            currentInputBehavior == ResolvedInputBehavior.DIRECT_COMMIT &&
            shouldClearDirectCommitCompositionState(previousInputBehavior, reason)
        ) {
            clearDirectCommitCompositionState("direct commit $reason")
        }
    }

    private fun shouldClearDirectCommitCompositionState(
        previousInputBehavior: ResolvedInputBehavior,
        reason: String,
    ): Boolean {
        if (reason == "start input") return true
        if (previousInputBehavior == ResolvedInputBehavior.DIRECT_COMMIT) return false
        return canToggleRuntimeInputBehaviorSafely()
    }

    private fun resetRuntimeInputBehaviorForCurrentInput() {
        baselineInputBehavior = resolveBaselineInputBehavior()
        applyEffectiveInputBehavior("start input")
    }

    private fun refreshBaselineInputBehaviorForCurrentKeyboard(reason: String) {
        baselineInputBehavior = resolveBaselineInputBehavior()
        applyEffectiveInputBehavior(reason)
    }

    private fun canToggleRuntimeInputBehaviorSafely(): Boolean {
        return RuntimeInputBehaviorPolicy.canToggle(
            RuntimeInputBehaviorSafetyState(
                inputStringEmpty = inputString.value.isEmpty(),
                tailEmpty = stringInTail.get().isEmpty(),
                henkanActive = isHenkan.get(),
                candidateHighlightActive = currentHighlightIndex != RecyclerView.NO_POSITION,
            )
        )
    }

    private fun setCurrentInputType(attribute: EditorInfo?) {
        attribute?.apply {
            currentInputType = getCurrentInputTypeForIME2(this)
            currentInputModeForSession = defaultInputModeFor(currentInputType)
            Timber.d("setCurrentInputType: $currentInputType $inputType ${attribute.hintText} ${attribute.actionId} ${attribute.fieldName} ${attribute.inputType} ")
            mainLayoutBinding?.keyboardView?.apply {
                when (currentInputType) {
                    InputTypeForIME.Text,
                    InputTypeForIME.TypeNull,
                    InputTypeForIME.TextAutoComplete,
                    InputTypeForIME.TextAutoCorrect,
                    InputTypeForIME.TextCapCharacters,
                    InputTypeForIME.TextCapSentences,
                    InputTypeForIME.TextCapWords,
                    InputTypeForIME.TextFilter,
                    InputTypeForIME.TextNoSuggestion,
                    InputTypeForIME.TextPersonName,
                    InputTypeForIME.TextPhonetic,
                    InputTypeForIME.TextWebEditText,
                    InputTypeForIME.TextUri,
                        -> {
                        setCurrentMode(InputMode.ModeJapanese)
                        setSideKeyPreviousState(true)
                        this.setSideKeyEnterDrawable(
                            cachedArrowRightDrawable
                        )
                        setFirstKeyboardType()
                    }

                    InputTypeForIME.TextMultiLine,
                    InputTypeForIME.TextImeMultiLine,
                    InputTypeForIME.TextShortMessage,
                    InputTypeForIME.TextLongMessage,
                        -> {
                        setCurrentMode(InputMode.ModeJapanese)
                        setSideKeyPreviousState(true)
                        this.setSideKeyEnterDrawable(
                            cachedReturnDrawable
                        )
                        setFirstKeyboardType()
                    }

                    InputTypeForIME.TextEmailSubject, InputTypeForIME.TextNextLine -> {
                        setCurrentMode(InputMode.ModeJapanese)
                        setSideKeyPreviousState(true)
                        this.setSideKeyEnterDrawable(
                            cachedTabDrawable
                        )
                        setFirstKeyboardType()
                    }

                    InputTypeForIME.TextDone -> {
                        setCurrentMode(InputMode.ModeJapanese)
                        setSideKeyPreviousState(true)
                        this.setSideKeyEnterDrawable(
                            cachedCheckDrawable
                        )
                        setFirstKeyboardType()
                    }

                    InputTypeForIME.TextSend -> {
                        setCurrentMode(InputMode.ModeJapanese)
                        setSideKeyPreviousState(true)
                        this.setSideKeyEnterDrawable(
                            cachedArrowRightDrawable
                        )
                        setFirstKeyboardType()
                    }

                    InputTypeForIME.TextWebSearchView, InputTypeForIME.TextWebSearchViewFireFox, InputTypeForIME.TextSearchView -> {
                        setCurrentMode(InputMode.ModeJapanese)
                        setSideKeyPreviousState(true)
                        this.setSideKeyEnterDrawable(
                            cachedSearchDrawable
                        )
                        setFirstKeyboardType()
                    }

                    InputTypeForIME.TextEmailAddress,
                    InputTypeForIME.TextEditTextInWebView,
                    InputTypeForIME.TextPostalAddress,
                    InputTypeForIME.TextWebEmailAddress,
                    InputTypeForIME.TextPassword,
                    InputTypeForIME.TextVisiblePassword,
                    InputTypeForIME.TextWebPassword,
                        -> {
                        setCurrentMode(InputMode.ModeEnglish)
                        setSideKeyPreviousState(true)
                        this.setSideKeyEnterDrawable(
                            cachedArrowRightDrawable
                        )
                        setFirstKeyboardType()
                    }

                    InputTypeForIME.None, InputTypeForIME.TextNotCursorUpdate -> {
                        setCurrentMode(InputMode.ModeJapanese)
                        setSideKeyPreviousState(true)
                        this.setSideKeyEnterDrawable(
                            cachedArrowRightDrawable
                        )
                        setFirstKeyboardType()
                    }

                    InputTypeForIME.Number,
                    InputTypeForIME.NumberDecimal,
                    InputTypeForIME.NumberPassword,
                    InputTypeForIME.NumberSigned,
                    InputTypeForIME.Phone,
                    InputTypeForIME.Date,
                    InputTypeForIME.Datetime,
                    InputTypeForIME.Time,
                        -> {
                        _isNumberSymbolPanelShown.value = false
                    }

                }
            }
        

            resetRuntimeInputBehaviorForCurrentInput()
        }
    }

    private fun setFirstKeyboardType() {
        _isNumberSymbolPanelShown.value = false
    }

    private fun setSuggestionRecyclerView(
        mainView: MainLayoutBinding, flexboxLayoutManagerRow: FlexboxLayoutManager
    ) {
        suggestionAdapter?.let { adapter ->
            adapter.setOnItemClickListener { candidate, position ->
                val insertString = inputString.value
                val currentInputMode: InputMode = currentTenkeyInputMode(mainView)
                if (pendingCandidateDisplayInput == insertString) {
                    Timber.d("Pending candidate click ignored: input=%s", insertString)
                    return@setOnItemClickListener
                }
                performKeyPressHapticFeedback()
                setCandidateClick(
                    candidate = candidate,
                    insertString = insertString,
                    currentInputMode = currentInputMode,
                    position = position,
                    topCandidate = adapter.suggestions.firstOrNull(),
                )
            }
            adapter.setOnItemLongClickListener { candidate, i ->
                Timber.d("Candidate long tap: $candidate $i")
                if (pendingCandidateDisplayInput == inputString.value) {
                    return@setOnItemLongClickListener
                }
                val insertString = inputString.value
                if (shouldShowCandidateLongPressActions(candidate)) {
                    showCandidateLongPressActions(
                        insertString = insertString,
                        candidate = candidate,
                        candidatePosition = i
                    )
                }
            }

            adapter.setOnPhysicalKeyboardListener {
                mainView.apply {
                    if (keyboardView.isVisible || numberSymbolPanel.isVisible) {
                        hideAllKeyboards()
                        val heightPx = dpToPx(40f)
                        val widthPx = ViewGroup.LayoutParams.MATCH_PARENT
                        (mainView.suggestionViewParent.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
                            params.bottomMargin = heightPx
                            mainView.suggestionViewParent.layoutParams = params
                        }
                        (mainView.root.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
                            params.width = widthPx
                            mainView.root.layoutParams = params
                        }
                    } else {
                        showTenKeyKeyboard()
                        setKeyboardSizeSwitchKeyboard(mainView)
                    }
                }
            }
        }
        suggestionAdapterFull?.let { adapter ->
            adapter.setOnItemClickListener { candidate, position ->
                val insertString = inputString.value
                val currentInputMode: InputMode = currentTenkeyInputMode(mainView)
                if (pendingCandidateDisplayInput == insertString) {
                    Timber.d("Pending full candidate click ignored: input=%s", insertString)
                    return@setOnItemClickListener
                }
                performKeyPressHapticFeedback()
                setCandidateClick(
                    candidate = candidate,
                    insertString = insertString,
                    currentInputMode = currentInputMode,
                    position = position,
                    topCandidate = adapter.suggestions.firstOrNull(),
                )
            }
            adapter.setOnItemLongClickListener { candidate, i ->
                Timber.d("Candidate long tap: $candidate $i")
                if (pendingCandidateDisplayInput == inputString.value) {
                    return@setOnItemLongClickListener
                }
                val insertString = inputString.value
                if (shouldShowCandidateLongPressActions(candidate)) {
                    showCandidateLongPressActions(
                        insertString = insertString,
                        candidate = candidate,
                        candidatePosition = i
                    )
                }
            }
        }
        mainView.suggestionRecyclerView.apply {
            itemAnimator = null
            isFocusable = false
        }

        mainView.candidatesRowView.apply {
            itemAnimator = null
            isFocusable = false
        }
        suggestionAdapter.apply {
            mainView.candidatesRowView.layoutManager = flexboxLayoutManagerRow
        }
        mainView.suggestionVisibility.setOnClickListener {
            _suggestionViewStatus.update { !it }
        }
    }

    private fun updateMainCandidateStripAfterListUpdated() {
        measureDebugSection("IMEService.updateMainCandidateStripAfterListUpdated") {
            candidateStripController.updateMainCandidateStripAfterListUpdated(mainLayoutBinding)
        }
    }

    private fun anchorActiveSuggestionStripStartForLeadingContent() {
        measureDebugSection("IMEService.anchorActiveSuggestionStripStartForLeadingContent") {
            candidateStripController.anchorActiveSuggestionStripStartForLeadingContent(mainLayoutBinding)
        }
    }

    private fun anchorActiveSuggestionStripStartIfLeadingContentExpected() {
        candidateStripController.anchorActiveSuggestionStripStartIfLeadingContentExpected(mainLayoutBinding)
    }

    private fun setMainSuggestionColumn(
        mainView: MainLayoutBinding
    ) {
        measureDebugSection("IMEService.setMainSuggestionColumn") {
            val isPortrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            candidateStripController.setMainSuggestionColumn(
                mainView = mainView,
                isPortrait = isPortrait,
                columnNum = currentSuggestionColumnNum(isPortrait),
            )
        }
    }

    private fun setSymbolKeyboard(
        mainView: MainLayoutBinding
    ) {
        mainView.keyboardSymbolView.apply {
            setLifecycleOwner(this@IMEService)
            setOnReturnToTenKeyButtonClickListener(object : ReturnToTenKeyButtonClickListener {
                override fun onClick() {
                    performKeyPressHapticFeedback()
                    _keyboardSymbolViewState.value = SymbolKeyboardState(
                        isShown = !_keyboardSymbolViewState.value.isShown
                    )
                    finishComposingText()
                    setComposingText("", 0)
                }
            })
            setOnDeleteButtonSymbolViewClickListener(object : DeleteButtonSymbolViewClickListener {
                override fun onClick() {
                    performKeyPressHapticFeedback()
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
            })
            /** ここで絵文字を追加 **/
            setOnSymbolRecyclerViewItemClickListener(object : SymbolRecyclerViewItemClickListener {
                override fun onClick(symbol: ClickedSymbol) {
                    performKeyPressHapticFeedback()
                    commitText(symbol.symbol, 1)
                    CoroutineScope(Dispatchers.IO).launch {
                        clickedSymbolRepository.insert(
                            mode = symbol.mode, symbol = symbol.symbol
                        )
                    }
                }
            })
            setOnSymbolRecyclerViewItemLongClickListener(object :
                SymbolRecyclerViewItemLongClickListener {
                override fun onLongClick(symbol: ClickedSymbol, position: Int) {
                    performKeyPressHapticFeedback()
                    CoroutineScope(Dispatchers.IO).launch {
                        clickedSymbolRepository.delete(
                            mode = symbol.mode, symbol = symbol.symbol
                        )
                    }
                }
            })
        }
    }

    private fun setNumberSymbolPanelListeners(
        mainView: MainLayoutBinding
    ) {
        mainView.numberSymbolPanel.apply {
            applyPalette(currentJasmineThemePalette())
            setListener(object : NumberSymbolPanelView.Listener {
                override fun onKeyDownFeedback() {
                    performKeyPressHapticFeedback()
                }

                override fun onCharacterInput(char: Char) {
                    val insertString = inputString.value
                    val inputForAppend = if (isHenkan.get()) {
                        commitCurrentHenkanForNewInput()
                        ""
                    } else {
                        insertString
                    }
                    if (dispatchDirectTextIfNeeded(char.toString())) {
                        isContinuousTapInputEnabled.set(true)
                        lastFlickConvertedNextHiragana.set(true)
                        return
                    }
                    handleTap(char, inputForAppend, StringBuilder(), mainView)
                    isContinuousTapInputEnabled.set(true)
                    lastFlickConvertedNextHiragana.set(true)
                }

                override fun onDelete() {
                    val insertString = inputString.value
                    val suggestionList = suggestionAdapter?.suggestions ?: emptyList()
                    handleDeleteKeyTap(insertString, suggestionList)
                }

                override fun onDeleteRepeat(isFirstTrigger: Boolean) {
                    handleDeleteKeyLongPressRepeat(isFirstTrigger)
                }

                override fun onDeleteRepeatEnd() {
                    finishDeleteKeyLongPressRepeat()
                }

                override fun onSpace() {
                    val insertString = inputString.value
                    val suggestionList = suggestionAdapter?.suggestions ?: emptyList()
                    handleSpaceKeyClick(
                        isFlick = false,
                        insertString = insertString,
                        suggestions = suggestionList,
                        mainView = mainView,
                    )
                }

                override fun onEnter() {
                    val insertString = inputString.value
                    val suggestionList = suggestionAdapter?.suggestions ?: emptyList()
                    if (insertString.isNotEmpty()) {
                        handleNonEmptyInputEnterKey(suggestionList, mainView, insertString)
                    } else {
                        handleEmptyInputEnterKey(mainView)
                    }
                }

                override fun onReturnToTenKey() {
                    returnToTenKeyFromNumberSymbolPanel()
                }
            })
        }
    }

    private suspend fun setSymbols(mainView: MainLayoutBinding) {
        coroutineScope {
            if (cachedEmoji == null || cachedEmoticons == null || cachedSymbols == null) {
                val emojiDeferred =
                    async(Dispatchers.Default) { kanaKanjiEngine.getSymbolEmojiCandidates() }
                val emoticonDeferred =
                    async(Dispatchers.Default) { kanaKanjiEngine.getSymbolEmoticonCandidates() }
                val symbolDeferred =
                    async(Dispatchers.Default) { kanaKanjiEngine.getSymbolCandidates() }
                cachedEmoji = emojiDeferred.await()
                cachedEmoticons = emoticonDeferred.await()
                cachedSymbols = symbolDeferred.await()
            }
            val historyDeferred = async(Dispatchers.Default) { clickedSymbolRepository.getAll() }
            cachedClickedSymbolHistory =
                historyDeferred.await().sortedByDescending { it.timestamp }.distinctBy { it.symbol }
        }
        Timber.d("setSymbols: ${cachedEmoji?.size}")
        mainView.keyboardSymbolView.setSymbolLists(
            emojiList = cachedEmoji ?: emptyList(),
            emoticons = cachedEmoticons ?: emptyList(),
            symbols = cachedSymbols ?: emptyList(),
            symbolsHistory = cachedClickedSymbolHistory ?: emptyList(),
            symbolMode = SymbolMode.EMOJI,
        )
    }

    private fun clearSymbols() {
        cachedEmoji = null
        cachedEmoticons = null
        cachedSymbols = null
        cachedClickedSymbolHistory = null
    }

    private fun setCandidateClick(
        candidate: Candidate,
        insertString: String,
        currentInputMode: InputMode,
        position: Int,
        topCandidate: Candidate? = null,
    ) {
        Timber.d("setCandidateClick: $candidate")
        if (insertString.isNotEmpty()) {
            isHenkan.set(false)
            processCandidate(
                candidate = candidate,
                insertString = insertString,
                currentInputMode = currentInputMode,
                position = position,
                topCandidate = topCandidate,
            )
            setCursorLeftAfterCommitPair(candidate.string)
        }
        resetFlagsSuggestionClick()
    }

    private fun handleExactLengthMatch(
        insertString: String,
        candidateString: String,
        candidate: Candidate,
        currentInputMode: InputMode,
        position: Int,
        topCandidate: Candidate? = null,
    ) {
        recordCandidateLearning(
            currentInputMode = currentInputMode,
            originalReading = insertString + stringInTail.get(),
            segmentReading = insertString,
            output = candidateString,
            candidate = candidate,
            candidateIndex = position,
            complete = stringInTail.get().isEmpty(),
            topCandidate = topCandidate,
        )
        commitLearnedCandidate(insertString, candidateString)
    }

    private fun commitAndClearInput(candidateString: String) {
        _inputString.update { "" }
        commitText(candidateString, 1)
    }

    private fun resolveCurrentHenkanCommitText(): String {
        val suggestions = suggestionAdapter?.suggestions.orEmpty()
        if (suggestions.isNotEmpty()) {
            val requestedIndex = if (suggestionClickNum <= 0) {
                0
            } else {
                (suggestionClickNum - 1).coerceAtMost(suggestions.lastIndex)
            }
            val selectedIndex = resolveNonLoadingCandidateIndex(
                suggestions = suggestions,
                insertString = inputString.value,
                requestedIndex = requestedIndex
            ) ?: return inputString.value + stringInTail.get()
            return getCandidateCommitString(suggestions[selectedIndex]) + stringInTail.get()
        }

        return inputString.value + stringInTail.get()
    }

    private fun commitCurrentHenkanForNewInput() {
        if (!isHenkan.get()) return

        val currentHenkanText = resolveCurrentHenkanCommitText()
        suppressedSelectionCleanupCount += 1

        beginBatchEdit()
        try {
            setComposingText("", 0)
            finishComposingText()
            if (currentHenkanText.isNotEmpty()) {
                commitText(currentHenkanText, 1)
            }
        } finally {
            endBatchEdit()
        }

        resetFlagsEnterKeyNotHenkan()
    }

    private fun handlePartialOrExcessLength(
        insertString: String,
        candidate: Candidate,
        currentInputMode: InputMode,
        position: Int,
        topCandidate: Candidate? = null,
    ) {
        val candidateLength = candidate.length.toInt()
        val candidateString = candidate.string
        if (insertString.length > candidateLength) {
            recordCandidateLearning(
                currentInputMode = currentInputMode,
                originalReading = insertString,
                segmentReading = insertString.substring(0, candidateLength),
                output = candidateString,
                candidate = candidate,
                candidateIndex = position,
                complete = false,
                topCandidate = topCandidate,
            )
            stringInTail.set(insertString.substring(candidateLength))
        }
        commitAndClearInput(candidateString)
    }

    private fun processCandidate(
        candidate: Candidate,
        insertString: String,
        currentInputMode: InputMode,
        position: Int,
        topCandidate: Candidate? = null,
    ) {
        Timber.d("processCandidate ${candidate.type.toInt()} ${insertString.length == candidate.length.toInt()}")
        when (candidate.type.toInt()) {
            15 -> {
                val readingCorrection = candidate.string.correctReading()
                commitAndClearInput(readingCorrection.first)
            }

            9,
            11,
            12,
            13,
            14,
            28,
            CANDIDATE_TYPE_ENGLISH.toInt(),
            30,
            CANDIDATE_TYPE_ENGLISH_TYPO.toInt(),
            CANDIDATE_TYPE_TIME.toInt(),
            CANDIDATE_TYPE_ERA.toInt(),
            -> {
                commitAndClearInput(candidate.string)
            }

            else -> {
                if (insertString.length == candidate.length.toInt()) {
                    handleExactLengthMatch(
                        insertString = insertString,
                        candidateString = candidate.string,
                        candidate = candidate,
                        currentInputMode = currentInputMode,
                        position = position,
                        topCandidate = topCandidate,
                    )
                } else {
                    handlePartialOrExcessLength(
                        insertString = insertString,
                        candidate = candidate,
                        currentInputMode = currentInputMode,
                        position = position,
                        topCandidate = topCandidate,
                    )
                }
            }
        }
    }

    private fun commitLearnedCandidate(insertString: String, candidateString: String) {
        _inputString.update { "" }
        commitText(candidateString, 1)
    }

    private fun isLearningWriteEnabled(): Boolean =
        isLearnDictionaryMode == true && !isPrivateMode

    private fun recordCandidateLearning(
        currentInputMode: InputMode,
        originalReading: String,
        segmentReading: String,
        output: String,
        candidate: Candidate,
        candidateIndex: Int,
        complete: Boolean,
        topCandidate: Candidate? = null,
    ) {
        if (currentInputMode != InputMode.ModeJapanese || !isLearningWriteEnabled()) {
            conversionLearningSession.cancel()
            return
        }
        val initialTop = topCandidate?.takeIf { it.length.toInt() == originalReading.length }
        val comparableTop = topCandidate?.takeIf { it.length.toInt() == segmentReading.length }
        conversionLearningSession.beginIfNeeded(
            reading = originalReading,
            initialTopSurface = initialTop?.string,
            initialTopSegments = initialTop?.conversionSegments.orEmpty(),
        )
        conversionLearningSession.record(
            LearningFragment(
                reading = segmentReading,
                output = output,
                candidateScore = candidate.score,
                candidateIndex = candidateIndex,
                leftId = candidate.leftId,
                rightId = candidate.rightId,
                conversionSegments = candidate.conversionSegments,
                topCandidateSurface = comparableTop?.string,
                topCandidateSegments = comparableTop?.conversionSegments.orEmpty(),
            )
        )
        if (complete) persistCompletedLearningSession()
    }

    private fun persistCompletedLearningSession() {
        val timestamp = System.currentTimeMillis()
        val result = conversionLearningSession.finish(
            learnFirstCandidate = learnFirstCandidateDictionaryPreference == true,
            timestamp = timestamp,
        )
        if (result.isEmpty) return
        val allowMixedSymbolsAndNumbers = learnDictionaryAllowMixedSymbolsNumbersPreference
        ioScope.launch {
            try {
                val rejectedTouchKeys = mutableListOf<Pair<String, String>>()
                if (result.upsertEntries.isNotEmpty()) {
                    val classifiedEntries = result.upsertEntries.map { entry ->
                        entry.copy(
                            isKnownWord = kanaKanjiEngine.isKnownDictionaryWord(
                                reading = entry.input,
                                surface = entry.out,
                            )
                        )
                    }
                    val (eligibleEntries, rejectedEntries) = classifiedEntries.partition { entry ->
                        LearningEligibilityPolicy.isEligible(
                            input = entry.input,
                            output = entry.out,
                            allowJapaneseWithSymbolsAndNumbers = allowMixedSymbolsAndNumbers,
                            isKnownWord = entry.isKnownWord,
                            hasPosIds = LearnedPosPairs.hasAny(
                                posPairs = entry.posPairs,
                                fallbackLeftId = entry.leftId,
                                fallbackRightId = entry.rightId,
                            ),
                        )
                    }
                    if (eligibleEntries.isNotEmpty()) {
                        learnRepository.upsertLearnedDataBatch(
                            learnDataList = eligibleEntries,
                            allowJapaneseWithSymbolsAndNumbers = allowMixedSymbolsAndNumbers,
                        )
                    }
                    rejectedEntries.forEach { entry ->
                        rejectedTouchKeys += entry.input to entry.out
                    }
                }
                val allTouchKeys = if (rejectedTouchKeys.isEmpty()) {
                    result.touchKeys
                } else {
                    (result.touchKeys + rejectedTouchKeys).distinct()
                }
                if (allTouchKeys.isNotEmpty()) {
                    learnRepository.touchExistingEntries(
                        keys = allTouchKeys,
                        lastUsedAt = timestamp,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Saving conversion learning session failed")
            }
        }
    }

    private fun resetAllFlags() {
        Timber.d("onUpdate resetAllFlags called")
        jasmineLeftContextCache.invalidate()
        clearFunctionKeyConversionSource()
        _inputString.update { "" }
        _isNumberSymbolPanelShown.value = false
        setSuggestionAdapterSuggestionsOnMain(emptyList())
        isPrivateMode = false
        candidateStripController.updateIncognitoState(visible = false, iconDrawable = null)
        stringInTail.set("")
        suggestionClickNum = 0
        filteredCandidateList = emptyList()
        isHenkan.set(false)
        isContinuousTapInputEnabled.set(false)
        _dakutenPressed.value = false
        englishSpaceKeyPressed.set(false)
        lastFlickConvertedNextHiragana.set(false)
        suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
        isFirstClickHasStringTail = false
        _keyboardSymbolViewState.update { SymbolKeyboardState() }
        conversionLearningSession.cancel()
        romajiConverter?.clear()
        hardKeyboardShiftPressd = false
        initialCursorDetectInFloatingCandidateView = false
        initialCursorXPosition = 0
        countToggleKatakana = 0
        currentEnterKeyIndex = 0
        currentSpaceKeyIndex = 0
        currentKatakanaKeyIndex = 0
        currentDakutenKeyIndex = 0
    }

    private fun clearDirectCommitCompositionState(reason: String) {
        jasmineLeftContextCache.invalidate()
        clearFunctionKeyConversionSource()
        _inputString.update { "" }
        stringInTail.set("")
        isHenkan.set(false)
        suggestionClickNum = 0
        filteredCandidateList = emptyList()
        currentHighlightIndex = RecyclerView.NO_POSITION
        setSuggestionAdaptersOnMain(emptyList())
        updateSuggestionsForFloatingCandidate(emptyList())
        suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
        suggestionAdapterFull?.updateHighlightPosition(RecyclerView.NO_POSITION)
        listAdapter.updateHighlightPosition(RecyclerView.NO_POSITION)
        requestCandidateRefresh(CandidateShowFlag.Idle)
    }

    private fun dispatchDirectTextIfNeeded(text: String): Boolean {
        val handled = keyInputBehaviorDispatcher.dispatchText(
            behavior = currentInputBehavior,
            inputConnection = currentInputConnection,
            text = text,
            composingPipeline = {}
        )
        if (handled) {
            clearDirectCommitCompositionState("direct commit text")
        }
        return handled
    }

    private fun dispatchDirectSpaceIfNeeded(): Boolean {
        return dispatchDirectTextIfNeeded(" ")
    }

    private fun dispatchDirectEnterIfNeeded(): Boolean {
        val handled = keyInputBehaviorDispatcher.dispatchEnter(
            behavior = currentInputBehavior,
            inputConnection = currentInputConnection,
            composingPipeline = {}
        )
        if (handled) {
            clearDirectCommitCompositionState("direct commit enter")
        }
        return handled
    }

    private fun dispatchDirectBackspaceIfNeeded(): Boolean {
        val handled = keyInputBehaviorDispatcher.dispatchBackspace(
            behavior = currentInputBehavior,
            inputConnection = currentInputConnection,
            composingPipeline = {}
        )
        if (handled) {
            clearDirectCommitCompositionState("direct commit backspace")
        }
        return handled
    }

    private fun actionInDestroy() {
        mainLayoutBinding?.suggestionRecyclerView?.apply {
            layoutManager = null
            adapter = null
        }
        candidateStripController.resetLayoutCache()
        mainLayoutBinding = null
        closeConnection()
        scope.cancel()
        ioScope.cancel()
        kanaKanjiConversionDispatcher.close()
    }

    private fun resetFlagsSuggestionClick() {
        isHenkan.set(false)
        suggestionClickNum = 0
        englishSpaceKeyPressed.set(false)
        _dakutenPressed.value = false
        lastFlickConvertedNextHiragana.set(true)
        isContinuousTapInputEnabled.set(true)
        restoreKeyboardFromFullSuggestionViewIfNeeded()
        suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
        suggestionAdapterFull?.updateHighlightPosition(RecyclerView.NO_POSITION)
        isFirstClickHasStringTail = false
        if (stringInTail.get().isEmpty()) {
            clearSuggestionStateAfterCommit()
        }
        _inputString.update { "" }
        refreshCandidateStripContent()
    }

    private fun restoreKeyboardFromFullSuggestionViewIfNeeded() {
        _suggestionViewStatus.update { true }
        mainLayoutBinding?.let { mainView ->
            mainView.root.post {
                updateSuggestionViewVisibility(mainView, true)
            }
        }
    }

    private fun resetFlagsEnterKey() {
        isHenkan.set(false)
        suggestionClickNum = 0
        englishSpaceKeyPressed.set(false)
        _dakutenPressed.value = false
        lastFlickConvertedNextHiragana.set(true)
        isContinuousTapInputEnabled.set(true)
        suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
        isFirstClickHasStringTail = false
        _inputString.update { "" }
        refreshCandidateStripContent()
    }

    private fun resetFlagsEnterKeyNotHenkan() {
        isHenkan.set(false)
        suggestionClickNum = 0
        englishSpaceKeyPressed.set(false)
        _dakutenPressed.value = false
        lastFlickConvertedNextHiragana.set(true)
        isContinuousTapInputEnabled.set(true)
        _inputString.update { "" }
        stringInTail.set("")
        suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
        isFirstClickHasStringTail = false
        conversionLearningSession.cancel()
        refreshCandidateStripContent()
    }

    private fun resetFlagsKeySpace() {
        _dakutenPressed.value = false
        isContinuousTapInputEnabled.set(false)
        lastFlickConvertedNextHiragana.set(false)
        englishSpaceKeyPressed.set(false)
    }

    private fun resetFlagsDeleteKey() {
        conversionLearningSession.cancel()
        suggestionClickNum = 0
        _dakutenPressed.value = false
        englishSpaceKeyPressed.set(false)
        isHenkan.set(false)
        lastFlickConvertedNextHiragana.set(true)
        isContinuousTapInputEnabled.set(true)
        suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
        isFirstClickHasStringTail = false
    }

    /** Down/Moveプレビューにも通常入力と同じPreEdit装飾を適用する。 */
    private fun createFlickPreviewComposingText(
        text: String,
        composingTail: String,
    ): CharSequence {
        return applyPreEditComposingSpans(
            spannableString = SpannableString(text + composingTail),
            inputLength = text.length,
            underlineEnd = text.length + composingTail.length,
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.char_in_edit_color),
            textColor = null,
        )
    }

    /**
     * 編集前（PreEdit）のテキスト装飾を設定する
     * * @param backgroundColor 背景色 (Color Int)
     * @param textColor テキスト色 (Color Int, nullの場合は適用しない)
     */
    private fun setComposingTextPreEdit(
        inputString: String,
        spannableString: SpannableString,
        @ColorInt backgroundColor: Int,
        @ColorInt textColor: Int? = null
    ) {
        val inputLength = inputString.length
        val tailLength = stringInTail.get().length
        applyPreEditComposingSpans(
            spannableString = spannableString,
            inputLength = inputLength,
            underlineEnd = inputLength + tailLength,
            backgroundColor = backgroundColor,
            textColor = textColor,
        )

        Timber.d("launchInputString: setComposingTextPreEdit $spannableString")
        setComposingText(spannableString, 1)
    }

    private fun applyPreEditComposingSpans(
        spannableString: SpannableString,
        inputLength: Int,
        underlineEnd: Int,
        @ColorInt backgroundColor: Int,
        @ColorInt textColor: Int? = null,
    ): SpannableString {
        val spanFlag = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE or Spannable.SPAN_COMPOSING
        return spannableString.apply {
            setSpan(
                BackgroundColorSpan(backgroundColor),
                0,
                inputLength,
                spanFlag,
            )
            textColor?.let { color ->
                setSpan(
                    ForegroundColorSpan(color),
                    0,
                    inputLength,
                    spanFlag,
                )
            }
            setSpan(
                UnderlineSpan(),
                0,
                underlineEnd,
                spanFlag,
            )
        }
    }

    /**
     * 編集後（AfterEdit）のテキスト装飾を設定する
     */
    private fun setComposingTextAfterEdit(
        inputString: String,
        spannableString: SpannableString,
        @ColorInt backgroundColor: Int,
        @ColorInt textColor: Int? = null
    ) {
        // stringInTail が空でなければ、下線の終了位置を延長する
        val underlineEnd = if (stringInTail.get().isNotEmpty()) {
            inputString.length + stringInTail.get().length
        } else {
            inputString.length
        }

        spannableString.apply {
            // 背景色は inputString の部分だけ
            setSpan(
                BackgroundColorSpan(backgroundColor),
                0,
                inputString.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE or Spannable.SPAN_COMPOSING
            )

            // テキスト色の設定
            textColor?.let { color ->
                setSpan(
                    ForegroundColorSpan(color),
                    0,
                    inputString.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE or Spannable.SPAN_COMPOSING
                )
            }

            // 下線は stringInTail があればそこまで含める
            setSpan(
                UnderlineSpan(),
                0,
                underlineEnd,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE or Spannable.SPAN_COMPOSING
            )
        }
        setComposingText(spannableString, 1)
    }

    private fun setEnterKeyAction(
        suggestions: List<Candidate>, currentInputMode: InputMode, insertString: String
    ) {
        Timber.d("setEnterKeyAction: $insertString ${stringInTail.get()}")
        val index = resolveNonLoadingCandidateIndex(
            suggestions = suggestions,
            insertString = insertString,
            requestedIndex = (suggestionClickNum - 1).coerceAtLeast(0)
        ) ?: return
        suggestionClickNum = index + 1
        val nextSuggestion = suggestions[index]
        processCandidate(
            candidate = nextSuggestion,
            insertString = insertString,
            currentInputMode = currentInputMode,
            position = index,
            topCandidate = suggestions.firstOrNull(),
        )
        clearSuggestionStateAfterCommit()
        resetFlagsEnterKey()
    }

    private fun setTenkeyIconsInHenkan(insertString: String, mainView: MainLayoutBinding) {
        mainView.keyboardView.apply {
            when (currentInputMode.value) {
                is InputMode.ModeJapanese -> {
                    setSideKeySpaceDrawable(
                        cachedSpaceDrawable
                    )
                    setSideKeyPreviousState(true)
                    setBackgroundSmallLetterKey()
                }

                is InputMode.ModeEnglish -> {
                    setSideKeySpaceDrawable(
                        cachedSpaceDrawable
                    )
                    setBackgroundSmallLetterKey()
                    setSideKeyPreviousState(false)
                }

                is InputMode.ModeNumber -> {
                    setSideKeyPreviousState(true)
                    setSideKeySpaceDrawable(
                        cachedSpaceDrawable
                    )
                    setBackgroundSmallLetterKey()
                }
            }
        }
    }

    private fun updateUIinHenkan(mainView: MainLayoutBinding, insertString: String) {
        mainView.keyboardView.apply {
            setSideKeyEnterDrawable(
                cachedReturnDrawable
            )
            when (currentInputMode.value) {
                InputMode.ModeJapanese -> {
                    setBackgroundSmallLetterKey()
                    setSideKeySpaceDrawable(
                        cachedSpaceDrawable
                    )
                }

                InputMode.ModeEnglish -> {
                    setBackgroundSmallLetterKey()
                    setSideKeySpaceDrawable(
                        cachedSpaceDrawable
                    )
                }

                InputMode.ModeNumber -> {
                    setNumberSmallKeyPresentation()
                    setSideKeySpaceDrawable(
                        cachedSpaceDrawable
                    )
                }
            }
        }
    }

    private suspend fun setSuggestionOnView(
        inputString: String, mainView: MainLayoutBinding
    ) {
        Timber.d("setSuggestionOnView: $inputString $suggestionClickNum")
        if (inputString.isEmpty() || suggestionClickNum > 0) return
        val mode = CandidateQueryMode.NO_TAB_DEFAULT
        val token = candidateRequestTracker.begin(
            input = inputString,
            mode = mode,
        )
        setCandidatesForMode(inputString, mode, token)
        Timber.d("setSuggestionOnView auto: $inputString $stringInTail ${isHenkan.get()}")
    }

    private suspend fun setCandidatesForMode(
        input: String,
        mode: CandidateQueryMode,
        token: CandidateRequestToken,
    ) {
        when (mode) {
            CandidateQueryMode.NO_TAB_DEFAULT -> setCandidatesOriginal(input, token)
            CandidateQueryMode.PREDICTION -> setCandidates(input, token)
            CandidateQueryMode.CONVERSION -> setCandidatesWithoutPrediction(input, token)
            CandidateQueryMode.EISUKANA -> setCandidatesEnglishKana(input, token)
        }
    }

    private suspend fun setCandidates(
        insertString: String,
        token: CandidateRequestToken,
    ) {
        val candidates = getSuggestionList(insertString)
        val filtered = if (stringInTail.get().isNotEmpty()) {
            candidates.filter { it.length.toInt() == insertString.length }
        } else {
            candidates
        }
        val displayedCandidates = filtered
        if (!shouldApplyCandidateResult(insertString, token)) {
            return
        }
        updateDisplayedCandidates(
            insertString = insertString,
            candidates = displayedCandidates,
            token = token,
        )
        Timber.d("setCandidates called: i:[$insertString] s:[$stringInTail]")
    }

    private suspend fun setCandidatesOriginal(
        insertString: String,
        token: CandidateRequestToken,
    ) {
        val candidates = getSuggestionListOriginal(insertString)
        val filtered = if (stringInTail.get().isNotEmpty()) {
            candidates.filter { it.length.toInt() == insertString.length }
        } else {
            candidates
        }
        val displayedCandidates = filtered
        if (!shouldApplyCandidateResult(insertString, token)) {
            return
        }
        updateDisplayedCandidates(
            insertString = insertString,
            candidates = displayedCandidates,
            token = token,
        )
        Timber.d("setCandidates called: i:[$insertString] s:[$stringInTail]")
    }

    private suspend fun setCandidatesWithoutPrediction(
        insertString: String,
        token: CandidateRequestToken,
    ) {
        val candidates = getSuggestionListWithoutPrediction(insertString)
        val filtered = if (stringInTail.get().isNotEmpty()) {
            candidates.filter { it.length.toInt() == insertString.length }
        } else {
            candidates
        }
        if (!shouldApplyCandidateResult(insertString, token)) {
            return
        }
        if (physicalKeyboardEnable.replayCache.isNotEmpty() && physicalKeyboardEnable.replayCache.first()) {
            if (!suppressSuggestions) {
                updateFloatingCandidatesOnMain(
                    candidates = filtered.map {
                        CandidateItem(
                            word = it.string, length = it.length
                        )
                    },
                    insertString = insertString
                )
            }
        } else {
            if (!suppressSuggestions) {
                updateSuggestionAdaptersOnMain(
                    candidates = filtered,
                    insertString = insertString,
                    token = token,
                )
            }

        }
        Timber.d("setCandidates called: i:[$insertString] s:[$stringInTail]")
    }

    private suspend fun setCandidatesEnglishKana(
        insertString: String,
        token: CandidateRequestToken,
    ) {
        val candidates = getSuggestionListEnglishKana(insertString)
        val filtered = if (stringInTail.get().isNotEmpty()) {
            candidates.filter { it.length.toInt() == insertString.length }
        } else {
            candidates
        }
        if (!shouldApplyCandidateResult(insertString, token)) {
            return
        }
        if (physicalKeyboardEnable.replayCache.isNotEmpty() && physicalKeyboardEnable.replayCache.first()) {
            if (!suppressSuggestions) {
                updateFloatingCandidatesOnMain(
                    candidates = filtered.map {
                        CandidateItem(
                            word = it.string, length = it.length
                        )
                    },
                    insertString = insertString
                )
            }
        } else {
            if (!suppressSuggestions) {
                updateSuggestionAdaptersOnMain(
                    candidates = filtered,
                    insertString = insertString,
                    token = token,
                )
            }

        }
    }

    private suspend fun getSuggestionListOriginal(
        insertString: String,
    ): List<Candidate> {
        val resultFromUserDictionary = getUserDictionaryExactCandidates(insertString)

        val suggestionLearnRepository = learnedRepositoryForSuggestion()
        val resultFromLearnDictionary =
            if (enablePredictionSearchLearnDictionaryPreference == true &&
                suggestionLearnRepository != null
            ) {
                withContext(Dispatchers.IO) {
                    val prefixMatchNumber = (learnPredictionPreference ?: 4) - 1
                    if (insertString.length <= prefixMatchNumber) return@withContext emptyList<Candidate>()
                    suggestionLearnRepository.predictiveSearchByInput(
                        prefix = insertString, limit = learnDictionaryPredictionCandidateLimit
                    ).map {
                        Candidate(
                            string = it.out,
                            type = CANDIDATE_TYPE_LEARNED_DICTIONARY,
                            length = (it.input.length).toUByte(),
                            score = it.score,
                            yomi = it.input,
                        )
                    }.sortedBy { it.score }
                }
            } else {
                emptyList()
            }

        val ngWords =
            if (isNgWordEnable == true) ngWordsList.value.map { it.tango } else emptyList()

        val enableFlickPref = (enableTypoCorrectionJapaneseFlickKeyboardPreference == true)
        val enableTypoCorrectionJapaneseFlick =
            enableFlickPref && !isNumberSymbolPanelShown.value

        val coreResult = withContext(kanaKanjiConversionDispatcher) {
            queryKanaKanjiCore(
                input = insertString,
                mode = CandidateQueryMode.NO_TAB_DEFAULT,
                learnRepository = suggestionLearnRepository,
                typoCorrectionJapaneseFlickEnabled = enableTypoCorrectionJapaneseFlick,
                typoCorrectionQwertyEnglishEnabled = false,
            )
        }
        val engineCandidates = coreResult.candidates

        val result = resultFromLearnDictionary + resultFromUserDictionary + engineCandidates

        val filteredCandidates = result.filter { candidate ->
            if (ngWords.isEmpty()) {
                true
            } else {
                ngPattern.value.let {
                    !it.containsMatchIn(candidate.string)
                }
            }
        }.withoutHentaiganaCandidatesIfNeeded().distinctBy { it.string }

        val orderedCandidates = applyMergedCandidateOrder(
            input = insertString,
            candidates = filteredCandidates,
        )

        return finalizeJasmineCandidates(
            orderedCandidates = orderedCandidates,
            jasminePrimaryCandidates = coreResult.jasminePrimaryCandidates,
            userDictionaryExactCandidates = resultFromUserDictionary,
        )
    }

    private suspend fun getSuggestionList(
        insertString: String,
    ): List<Candidate> = measureDebugStage("IMEService.getSuggestionList") { coroutineScope {
        // These lookups do not depend on one another. Starting them together moves Room and
        // template latency under the converter's CPU time instead of paying it serially first.
        val userDictionaryDeferred = async(Dispatchers.IO) {
            measureDebugStage("IMEService.getSuggestionList.userDictionary") {
                getUserDictionaryExactCandidates(insertString)
            }
        }

        val suggestionLearnRepository = learnedRepositoryForSuggestion()
        val learnDictionaryDeferred = async(Dispatchers.IO) {
            if (enablePredictionSearchLearnDictionaryPreference == true &&
                suggestionLearnRepository != null
            ) {
                measureDebugStage("IMEService.getSuggestionList.learnDictionary") {
                    val prefixMatchNumber = (learnPredictionPreference ?: 4) - 1
                    if (insertString.length <= prefixMatchNumber) {
                        emptyList()
                    } else {
                        suggestionLearnRepository.predictiveSearchByInput(
                            prefix = insertString,
                            limit = learnDictionaryPredictionCandidateLimit,
                        ).map {
                            Candidate(
                                string = it.out,
                                type = CANDIDATE_TYPE_LEARNED_DICTIONARY,
                                length = (it.input.length).toUByte(),
                                score = it.score,
                                yomi = it.input,
                            )
                        }.sortedBy { it.score }
                    }
                }
            } else {
                emptyList()
            }
        }

        val ngWords = measureDebugStage("IMEService.getSuggestionList.ngWordSnapshot") {
            if (isNgWordEnable == true) ngWordsList.value.map { it.tango } else emptyList()
        }

        val enableFlickPref = (enableTypoCorrectionJapaneseFlickKeyboardPreference == true)
        val enableTypoCorrectionJapaneseFlick =
            enableFlickPref && !isNumberSymbolPanelShown.value

        val coreResultDeferred = async(kanaKanjiConversionDispatcher) {
            measureDebugStage("IMEService.getSuggestionList.kanaKanjiEngine") {
                queryKanaKanjiCore(
                    input = insertString,
                    mode = CandidateQueryMode.PREDICTION,
                    learnRepository = suggestionLearnRepository,
                    typoCorrectionJapaneseFlickEnabled = enableTypoCorrectionJapaneseFlick,
                    typoCorrectionQwertyEnglishEnabled = false,
                )
            }
        }
        val coreResult = coreResultDeferred.await()
        val resultFromUserDictionary = userDictionaryDeferred.await()
        val resultFromLearnDictionary = learnDictionaryDeferred.await()
        val engineCandidates = coreResult.candidates
        val result = resultFromLearnDictionary + resultFromUserDictionary + engineCandidates
        val filteredCandidates = measureDebugStage("IMEService.getSuggestionList.ngWordFilterDistinct") {
            result.filter { candidate ->
                if (ngWords.isEmpty()) {
                    true
                } else {
                    ngPattern.value.let {
                        !it.containsMatchIn(candidate.string)
                    }
                }
            }.withoutHentaiganaCandidatesIfNeeded().distinctBy { it.string }
        }

        val orderedCandidates = applyMergedCandidateOrder(
            input = insertString,
            candidates = filteredCandidates,
        )

        finalizeJasmineCandidates(
            orderedCandidates = orderedCandidates,
            jasminePrimaryCandidates = coreResult.jasminePrimaryCandidates,
            userDictionaryExactCandidates = resultFromUserDictionary,
        )
    } }

    /**
     * Jasmine 変換の N-best が単一ラティス経路で生成済みの場合は再推論を行わず、
     * 1 位（および 2〜N 位）を NG ワード除外のうえ先頭に維持し、
     * ユーザー辞書の完全一致候補が 1 位に含まれていない場合は 1 位へ保証挿入する。
     */
    private fun finalizeJasmineCandidates(
        orderedCandidates: List<Candidate>,
        jasminePrimaryCandidates: List<Candidate>,
        userDictionaryExactCandidates: List<Candidate>,
    ): List<Candidate> {
        val ngActive = isNgWordEnable == true && ngWordsList.value.isNotEmpty()
        return JasmineCandidateFinalizer.finalize(
            orderedCandidates = orderedCandidates,
            jasminePrimaryCandidates = jasminePrimaryCandidates,
            userDictionaryExactCandidates = userDictionaryExactCandidates,
            isAllowed = { cand ->
                (!ngActive || !ngPattern.value.containsMatchIn(cand.string)) &&
                    (!suppressHentaiganaCandidates || !cand.string.containsHentaigana())
            },
        )
    }

    /** JasmineConversion の左文脈: カーソルの前の確定済みの文字列 (変換中の文字列を除き、改行より後ろ)。 */
    private suspend fun getJasmineConversionLeftContext(): String {
        if (currentInputType.isPassword()) {
            withContext(Dispatchers.Main.immediate) {
                jasmineLeftContextCache.invalidate()
            }
            return ""
        }
        return try {
            withContext(Dispatchers.Main.immediate) {
                if (currentInputType.isPassword()) {
                    jasmineLeftContextCache.invalidate()
                    return@withContext ""
                }
                val ic = currentInputConnection
                val composingLength = composingTextArbiter.displayedComposingLengthBeforeCursor()
                jasmineLeftContextCache.getOrFetch(
                    connectionKey = ic,
                    composingLength = composingLength,
                ) { length ->
                    try {
                        ic?.getTextBeforeCursor(length, 0)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.e(e, "getJasmineConversionLeftContext")
                        null
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "getJasmineConversionLeftContext")
            ""
        }
    }

    private suspend fun getLeftContext(
        inputConnection: InputConnection?,
        inputLength: Int,
    ): String = withContext(Dispatchers.IO) {
        val ic = inputConnection ?: return@withContext ""
        val lengthToGetTextBeforeCursor = (8 + inputLength).coerceAtMost(64)
        // カーソル前のテキストを取得
        val charSequence = ic.getTextBeforeCursor(lengthToGetTextBeforeCursor, 0)
        val text = charSequence?.toString() ?: ""

        Timber.d("getLeftContext: inputLength [$inputLength] text: [$text]")
        // 改行記号 '\n' があれば、それより後ろの部分だけを返す。
        // 改行がない場合は、テキスト全体が返されます。
        text.substringAfterLast('\n')
    }

    private suspend fun getRightContext(
        inputConnection: InputConnection?,
        inputLength: Int,
    ): String = withContext(Dispatchers.IO) {
        val ic = inputConnection ?: return@withContext ""
        val lengthToGetTextAfterCursor = (8 + inputLength).coerceAtMost(64)

        // カーソル後のテキストを取得
        val charSequence = ic.getTextAfterCursor(lengthToGetTextAfterCursor, 0)
        val text = charSequence?.toString() ?: ""

        Timber.d("getRightContext: inputLength [$inputLength] text: [$text]")

        text.substringBefore('\n')
    }

    private suspend fun getSuggestionListWithoutPrediction(
        insertString: String,
    ): List<Candidate> {
        val resultFromUserDictionary = getUserDictionaryExactCandidates(insertString)

        val suggestionLearnRepository = learnedRepositoryForSuggestion()
        val resultFromLearnDictionary =
            if (enablePredictionSearchLearnDictionaryPreference == true &&
                suggestionLearnRepository != null
            ) {
                withContext(Dispatchers.IO) {
                    val prefixMatchNumber = (learnPredictionPreference ?: 4) - 1
                    if (insertString.length <= prefixMatchNumber) return@withContext emptyList<Candidate>()
                    suggestionLearnRepository.predictiveSearchByInput(
                        prefix = insertString, limit = learnDictionaryPredictionCandidateLimit
                    ).map {
                        Candidate(
                            string = it.out,
                            type = CANDIDATE_TYPE_LEARNED_DICTIONARY,
                            length = (it.input.length).toUByte(),
                            score = it.score,
                            yomi = it.input,
                        )
                    }.sortedBy { it.score }
                }
            } else {
                emptyList()
            }

        val ngWords =
            if (isNgWordEnable == true) ngWordsList.value.map { it.tango } else emptyList()
        val coreResult = withContext(kanaKanjiConversionDispatcher) {
            queryKanaKanjiCore(
                input = insertString,
                mode = CandidateQueryMode.CONVERSION,
                learnRepository = suggestionLearnRepository,
            )
        }
        val engineCandidates = coreResult.candidates

        val result = resultFromLearnDictionary + resultFromUserDictionary + engineCandidates

        val filteredCandidates = result.filter { candidate ->
            if (ngWords.isEmpty()) {
                true
            } else {
                ngPattern.value.let {
                    !it.containsMatchIn(candidate.string)
                }
            }
        }.withoutHentaiganaCandidatesIfNeeded().distinctBy { it.string }

        val orderedCandidates = applyMergedCandidateOrder(
            input = insertString,
            candidates = filteredCandidates,
        )

        return finalizeJasmineCandidates(
            orderedCandidates = orderedCandidates,
            jasminePrimaryCandidates = coreResult.jasminePrimaryCandidates,
            userDictionaryExactCandidates = resultFromUserDictionary,
        )
    }

    private suspend fun applyMergedCandidateOrder(
        input: String,
        candidates: List<Candidate>,
    ): List<Candidate> {
        return measureDebugStage("IMEService.exactInputPromotion") {
            ExactInputCandidatePromotionPolicy.promote(
                input = input,
                candidates = candidates,
            )
        }
    }

    private suspend fun getSuggestionListEnglishKana(
        insertString: String,
    ): List<Candidate> {
        val engineCandidates = withContext(kanaKanjiConversionDispatcher) {
            queryKanaKanjiCore(
                input = insertString,
                mode = CandidateQueryMode.EISUKANA,
                learnRepository = null,
            ).candidates
        }
        return engineCandidates.withoutHentaiganaCandidatesIfNeeded().distinctBy { it.string }
    }

    private suspend fun queryKanaKanjiCore(
        input: String,
        mode: CandidateQueryMode,
        learnRepository: LearnRepository?,
        typoCorrectionJapaneseFlickEnabled: Boolean = false,
        typoCorrectionQwertyEnglishEnabled: Boolean = false,
    ): KanaKanjiQueryResult {
        val session = kanaKanjiConversionSession ?: KanaKanjiConversionSession(
            engine = kanaKanjiEngine,
        ).also {
            kanaKanjiConversionSession = it
        }
        val predictionGate = JasminePredictionGatePolicy.resolve(
            input = input,
            mode = mode,
            jasmineConversionEnabled = jasmineConversionEnabled,
            jasminePredictionEnabled = jasminePredictionEnabled,
            isPasswordInput = currentInputType.isPassword(),
            isNoSuggestionsInput = currentInputEditorInfo.hasNoSuggestionsFlag(),
            hasTailComposingText = stringInTail.get().isNotEmpty(),
            isModelAvailable = { jasmineConversionRuntime.isModelAvailable() },
        )
        val useUnifiedJasmineNBest = predictionGate.useUnifiedJasmineNBest
        val useJasminePrediction = predictionGate.useJasminePrediction
        val effectivePredictionConfig = predictionGate.applyTo(predictionConfig)
        var resolvedJasmineCandidates: List<Candidate> = emptyList()
        val fullSentenceResolver = if (useUnifiedJasmineNBest) {
            val leftContext = getJasmineConversionLeftContext()
            KanaKanjiEngine.FullSentenceCandidateResolver { words, connectionCostTable, nBestCount ->
                val candidates = if (useJasminePrediction) {
                    val completionHits = kanaKanjiEngine.getSystemCompletionHits(
                        input = input,
                        minInputLength = JasmineCompletionReranker.MIN_INPUT_LENGTH,
                        maxInputLength = JasmineCompletionReranker.MAX_INPUT_LENGTH,
                        maxLookahead = JasmineCompletionReranker.MAX_LOOKAHEAD,
                        limit = JasmineCompletionReranker.MAX_COMPLETION_HITS,
                    )
                    val ranked = jasmineConversionRuntime.convertNBestWithCompletionsFromLattice(
                        lattice = words,
                        connection = connectionCostTable::cost,
                        left = leftContext,
                        reading = input,
                        nBest = nBestCount,
                        completions = completionHits,
                    ) ?: return@FullSentenceCandidateResolver null
                    ranked.mapIndexedNotNull { rank, suggestion ->
                        val exactPath = suggestion.exactPath
                        if (exactPath != null) {
                            buildJasmineExactCandidate(input = input, rank = rank, path = exactPath)
                        } else {
                            val hit = suggestion.completionHit ?: return@mapIndexedNotNull null
                            Candidate(
                                string = hit.surface,
                                type = 9,
                                length = hit.reading.length.toUByte(),
                                score = rank,
                                yomi = hit.reading,
                                leftId = hit.leftId,
                                rightId = hit.rightId,
                            )
                        }
                    }
                } else {
                    val paths = jasmineConversionRuntime.convertNBestFromLattice(
                        lattice = words,
                        connection = connectionCostTable::cost,
                        left = leftContext,
                        reading = input,
                        nBest = nBestCount,
                    ) ?: return@FullSentenceCandidateResolver null
                    paths.mapIndexed { rank, path ->
                        buildJasmineExactCandidate(input = input, rank = rank, path = path)
                    }
                }
                if (candidates.isEmpty()) return@FullSentenceCandidateResolver null
                resolvedJasmineCandidates = candidates
                candidates
            }
        } else {
            null
        }
        val result = session.query(
            KanaKanjiQueryRequest(
                input = input,
                mode = mode,
                n = nBest ?: 4,
                userDictionaryRepository = userDictionaryRepositoryForConversion(),
                learnRepository = learnRepository,
                typoCorrectionJapaneseFlickEnabled = typoCorrectionJapaneseFlickEnabled,
                typoCorrectionQwertyEnglishEnabled = typoCorrectionQwertyEnglishEnabled,
                typoCorrectionOffsetScore =
                    enableTypoCorrectionJapaneseFlickKeyboardOffsetScorePreference ?: 3000,
                beamWidth = conversionBeamWidth,
                predictionConfig = effectivePredictionConfig,
                fullSentenceResolver = fullSentenceResolver,
            )
        )
        return result.copy(jasminePrimaryCandidates = resolvedJasmineCandidates)
    }

    private fun buildJasmineExactCandidate(
        input: String,
        rank: Int,
        path: JasmineConversionDraftConverter.ConversionPath,
    ): Candidate {
        val segments = path.words.mapNotNull { word ->
            val end = word.start + word.len
            if (word.start < 0 || word.len <= 0 || end > input.length) {
                null
            } else {
                CandidateConversionSegment(
                    reading = input.substring(word.start, end),
                    surface = word.surface,
                    start = word.start,
                    length = word.len,
                    leftId = word.lid.toShort(),
                    rightId = word.rid.toShort(),
                    wordCost = word.cost,
                )
            }
        }
        return Candidate(
            string = path.surface,
            type = 1,
            length = input.length.toUByte(),
            score = rank,
            leftId = path.words.firstOrNull()?.lid?.toShort(),
            rightId = path.words.lastOrNull()?.rid?.toShort(),
            conversionSegments = segments,
        )
    }

    private fun List<Candidate>.withoutHentaiganaCandidatesIfNeeded(): List<Candidate> {
        if (!suppressHentaiganaCandidates) return this
        return filterNot { it.string.containsHentaigana() }
    }

    private suspend fun getUserDictionaryExactCandidates(insertString: String): List<Candidate> {
        if (isUserDictionaryEnable != true || insertString.isEmpty()) return emptyList()
        return withContext(Dispatchers.IO) {
            userDictionaryRepository.searchByReadingExactMatchSuspend(
                prefix = insertString,
            ).map {
                Candidate(
                    string = it.word,
                    type = CANDIDATE_TYPE_USER_DICTIONARY,
                    length = it.reading.length.toUByte(),
                    score = it.posScore,
                )
            }.sortedBy { it.score }
        }
    }

    private fun enableContinuousTapInput() {
        isContinuousTapInputEnabled.set(true)
        lastFlickConvertedNextHiragana.set(true)
    }

    private fun setEnterKeyPress() {
        Timber.d("setEnterKeyPress: $currentInputType")
        when (currentInputType) {
            InputTypeForIME.TextMultiLine,
            InputTypeForIME.TextImeMultiLine,
            InputTypeForIME.TextShortMessage,
            InputTypeForIME.TextLongMessage,
                -> {
                commitText("\n", 1)
            }

            InputTypeForIME.None,
            InputTypeForIME.Text,
            InputTypeForIME.TextAutoComplete,
            InputTypeForIME.TextAutoCorrect,
            InputTypeForIME.TextCapCharacters,
            InputTypeForIME.TextCapSentences,
            InputTypeForIME.TextCapWords,
            InputTypeForIME.TextEmailSubject,
            InputTypeForIME.TextFilter,
            InputTypeForIME.TextNoSuggestion,
            InputTypeForIME.TextPersonName,
            InputTypeForIME.TextPhonetic,
            InputTypeForIME.TextWebEditText,
            InputTypeForIME.TextUri,
            InputTypeForIME.TextPostalAddress,
            InputTypeForIME.TextEmailAddress,
            InputTypeForIME.TextWebEmailAddress,
            InputTypeForIME.TextPassword,
            InputTypeForIME.TextVisiblePassword,
            InputTypeForIME.TextWebPassword,
            InputTypeForIME.TextNotCursorUpdate,
            InputTypeForIME.TextEditTextInWebView,
            InputTypeForIME.TypeNull,
            InputTypeForIME.TextSend
                -> {
                Timber.d("Enter key: called 3\n")
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            }

            InputTypeForIME.TextNextLine -> {
                performEditorAction(EditorInfo.IME_ACTION_NEXT)
            }

            InputTypeForIME.TextDone -> {
                performEditorAction(EditorInfo.IME_ACTION_DONE)
            }

            InputTypeForIME.Number,
            InputTypeForIME.NumberDecimal,
            InputTypeForIME.NumberPassword,
            InputTypeForIME.NumberSigned,
            InputTypeForIME.Phone,
            InputTypeForIME.Date,
            InputTypeForIME.Datetime,
            InputTypeForIME.Time,
                -> {
                performEditorAction(EditorInfo.IME_ACTION_DONE)
            }

            InputTypeForIME.TextWebSearchView, InputTypeForIME.TextWebSearchViewFireFox, InputTypeForIME.TextSearchView -> {
                Timber.d(
                    "enter key search: ${EditorInfo.IME_ACTION_SEARCH}" + "\n${currentInputEditorInfo.inputType}" + "\n${currentInputEditorInfo.imeOptions}" + "\n${currentInputEditorInfo.actionId}" + "\n${currentInputEditorInfo.privateImeOptions}"
                )
                performEditorAction(EditorInfo.IME_ACTION_SEARCH)
            }

        }
    }

    private fun handleTenKeyLongPressRepeat(
        key: Key,
        isFirstTrigger: Boolean,
        mainView: MainLayoutBinding,
    ) {
        val insertString = inputString.value
        val suggestions = suggestionAdapter?.suggestions ?: emptyList()
        when (key) {
            Key.SideKeyDelete -> {
                handleDeleteKeyLongPressRepeat(isFirstTrigger)
            }

            Key.SideKeyCursorLeft -> {
                when {
                    isHenkan.get() -> {
                        handleDeleteKeyInHenkan(suggestions, insertString)
                    }

                    insertString.isNotEmpty() -> {
                        handleLeftCursor(GestureType.Tap, insertString)
                    }

                    stringInTail.get().isEmpty() -> {
                        sendDpadLeftIfPossible()
                    }
                }
            }

            Key.SideKeyCursorRight -> {
                when {
                    isHenkan.get() -> {
                        handleJapaneseModeSpaceKey(mainView, suggestions, insertString)
                    }

                    insertString.isNotEmpty() || stringInTail.get().isNotEmpty() -> {
                        actionInRightKeyPressed(GestureType.Tap, insertString)
                    }

                    else -> {
                        sendDpadRightIfPossible()
                    }
                }
            }

            else -> Unit
        }
    }

    private fun handleDeleteKeyLongPressRepeat(isFirstTrigger: Boolean) {
        if (isFirstTrigger && deleteLongPressConversionGate.beginRepeat()) {
            candidateRequestTracker.invalidate()
            clearFunctionKeyConversionSource()
        }
        if (dispatchDirectBackspaceIfNeeded()) {
            return
        }
        val current = inputString.value
        val tailIsEmpty = stringInTail.get().isEmpty()
        if (current.isNotEmpty()) {
            if (isHenkan.get()) {
                cancelHenkanByLongPressDeleteKey()
            } else {
                val newString = current.dropLast(1)
                _inputString.update { newString }
                if (newString.isEmpty() && tailIsEmpty) {
                    setComposingText("", 0)
                }
            }
        } else if (tailIsEmpty) {
            deleteLastGraphemeOrSelection()
        }
    }

    private fun finishDeleteKeyLongPressRepeat() {
        val refreshFlag = deleteLongPressConversionGate.finishRepeat(inputString.value) ?: return
        resetFlagsDeleteKey()
        requestCandidateRefresh(refreshFlag)
    }

    private fun handleDeleteKeyTap(insertString: String, suggestions: List<Candidate>) {
        if (dispatchDirectBackspaceIfNeeded()) {
            return
        }
        when {
            insertString.isNotEmpty() -> {
                if (isHenkan.get()) {
                    if (deleteKeyHighLight == true) {
                        handleDeleteKeyInHenkan(suggestions, insertString)
                    } else {
                        cancelHenkanByLongPressDeleteKey()
                    }
                } else {
                    deleteStringCommon(insertString)
                    resetFlagsDeleteKey()
                }
            }

            else -> {
                if (stringInTail.get().isNotEmpty()) return
                deleteLastGraphemeOrSelection()
            }
        }
    }

    private fun handleSpaceKeyClick(
        isFlick: Boolean,
        insertString: String,
        suggestions: List<Candidate>,
        mainView: MainLayoutBinding
    ) {
        if (dispatchDirectSpaceIfNeeded()) {
            resetFlagsKeySpace()
            return
        }

        if (insertString.isNotBlank()) {
            mainView.apply {
                keyboardView.let { tenkey ->
                    when (tenkey.currentInputMode.value) {
                        InputMode.ModeJapanese -> if (suggestions.isNotEmpty()) {
                            handleJapaneseModeSpaceKey(
                                this, suggestions, insertString
                            )
                        }

                        else -> setSpaceKeyActionEnglishAndNumberNotEmpty(insertString)
                    }
                }
            
            }
        } else {
            if (stringInTail.get().isNotEmpty()) return
            setSpaceKeyActionEnglishAndNumberEmpty(
                isFlick = isFlick,
                currentInputMode = currentTenkeyInputMode(mainView)
            )
        }
        resetFlagsKeySpace()
    }

    private fun handleForceHalfWidthSpaceOrConvert(
        mainView: MainLayoutBinding
    ) {
        handleForceSpaceOrConvert(
            space = " ",
            mainView = mainView
        )
    }

    private fun handleForceFullWidthSpaceOrConvert(
        mainView: MainLayoutBinding
    ) {
        handleForceSpaceOrConvert(
            space = "　",
            mainView = mainView
        )
    }

    private fun handleForceSpaceOrConvert(
        space: String,
        mainView: MainLayoutBinding
    ) {
        if (dispatchDirectSpaceIfNeeded()) {
            resetFlagsKeySpace()
            return
        }
        val insertString = inputString.value
        val suggestions = suggestionAdapter?.suggestions ?: emptyList()

        if (insertString.isNotEmpty()) {
            mainView.keyboardView.let { tenkey ->
                when (tenkey.currentInputMode.value) {
                    InputMode.ModeJapanese -> {
                        if (suggestions.isNotEmpty()) {
                            handleJapaneseModeSpaceKey(mainView, suggestions, insertString)
                        }
                    }

                    else -> setSpaceKeyActionEnglishAndNumberNotEmpty(insertString)
                }
            }
        } else {
            if (stringInTail.get().isNotEmpty()) return
            commitText(space, 1)
            _inputString.update { "" }
            if (isHenkan.get()) {
                setSuggestionAdapterSuggestionsOnMain(emptyList())
                isHenkan.set(false)
                suggestionClickNum = 0
                suggestionAdapter?.updateHighlightPosition(-1)
            }
        }
        resetFlagsKeySpace()
    }


    private fun handleJapaneseModeSpaceKey(
        mainView: MainLayoutBinding, suggestions: List<Candidate>, insertString: String
    ) {
        isHenkan.set(true)
        suggestionClickNum += 1
        suggestionClickNum = suggestionClickNum.coerceAtMost(suggestions.size + 1)
        mainView.suggestionRecyclerView.apply {
            smoothScrollToPosition(
                (suggestionClickNum - 1 + 2).coerceAtLeast(0).coerceAtMost(suggestions.size - 1)
            )
            suggestionAdapter?.updateHighlightPosition((suggestionClickNum - 1).coerceAtLeast(0))
        }
        setConvertLetterInJapaneseFromButton(suggestions, true, mainView, insertString)
    }

    private fun handleNonEmptyInputEnterKey(
        suggestions: List<Candidate>, mainView: MainLayoutBinding, insertString: String
    ) {
        if (dispatchDirectEnterIfNeeded()) return
        mainView.keyboardView.apply {
            when (val inputMode = currentInputMode.value) {
                InputMode.ModeJapanese -> {
                    if (isHenkan.get()) {
                        handleHenkanModeEnterKey(suggestions, inputMode, insertString)
                    } else {
                        finishInputEnterKey()
                        setCursorLeftAfterCommitPair(insertString)
                    }
                }

                else -> {
                    finishInputEnterKey()
                    setCursorLeftAfterCommitPair(insertString)
                }
            }
        }
    }

    private fun setCursorLeftAfterCommitPair(insertString: String) {
        if (AppPreference.DEFAULT_CURSOR_MOVE_AFTER_COMMIT_TARGET_PAIRS.contains(insertString)) {
            moveCursorLeftBySelection()
        }
    }

    private fun moveCursorLeftBySelection() {
        val inputConnection = currentInputConnection ?: return
        scope.launch {
            val start = editorConnectionReadMutex.withLock {
                withContext(Dispatchers.IO) {
                    val req = ExtractedTextRequest().apply {
                        token = 0
                        flags = 0
                    }
                    runCatching {
                        inputConnection.getExtractedText(req, 0)?.selectionStart
                    }.getOrNull()
                }
            }
            if (currentInputConnection !== inputConnection) return@launch

            beginBatchEdit()
            try {
                if (start != null) {
                    if (start > 0) {
                        setSelection(start - 1, start - 1)
                    }
                } else {
                    sendDpadLeftIfPossible()
                }
            } catch (e: Exception) {
                Timber.e(e)
            } finally {
                endBatchEdit()
            }
        }
    }

    private fun handleLeftCursorMoveAction() {
        Timber.d("handleLeftCursorMoveAction: called")
        sendDpadLeftIfPossible()
    }

    private fun handleRightCursorMoveAction() {
        sendDpadRightIfPossible()
    }

    private fun handleDeleteKeyInHenkan(suggestions: List<Candidate>, insertString: String) {
        suggestionClickNum -= 1
        mainLayoutBinding?.let { mainView ->
            mainView.suggestionRecyclerView.apply {
                smoothScrollToPosition(
                    if (suggestionClickNum == 1) 1 else (suggestionClickNum - 1).coerceAtLeast(
                        0
                    )
                )
                suggestionAdapter?.updateHighlightPosition(
                    if (suggestionClickNum == 1) 1 else (suggestionClickNum - 1).coerceAtLeast(
                        0
                    )
                )
            }
            setConvertLetterInJapaneseFromButton(suggestions, false, mainView, insertString)
        }
    }

    private fun handleHenkanModeEnterKey(
        suggestions: List<Candidate>, currentInputMode: InputMode, insertString: String
    ) {
        if (suggestionClickNum !in suggestions.indices) {
            suggestionClickNum = 0
        }
        setEnterKeyAction(suggestions, currentInputMode, insertString)
    }

    private fun handleEmptyInputEnterKey(mainView: MainLayoutBinding) {
        if (dispatchDirectEnterIfNeeded()) {
            refreshCandidateStripContent(candidatesShown = false)
            setDrawableToEnterKeyCorrespondingToImeOptions(mainView)
            return
        }
        if (stringInTail.get().isNotEmpty()) {
            finishComposingText()
            setComposingText("", 0)
            stringInTail.set("")
        } else {
            setEnterKeyPress()
            isHenkan.set(false)
            suggestionClickNum = 0
            suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
            isFirstClickHasStringTail = false
        }
        refreshCandidateStripContent(candidatesShown = false)
        setDrawableToEnterKeyCorrespondingToImeOptions(mainView)
    }

    private fun forceNewLine(mainView: MainLayoutBinding) {
        if (dispatchDirectEnterIfNeeded()) {
            refreshCandidateStripContent(candidatesShown = false)
            setDrawableToEnterKeyCorrespondingToImeOptions(mainView)
            return
        }
        if (stringInTail.get().isNotEmpty()) {
            finishComposingText()
            setComposingText("", 0)
            stringInTail.set("")
        } else {
            commitText("\n", 1)
            isHenkan.set(false)
            suggestionClickNum = 0
            suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
            isFirstClickHasStringTail = false
        }
        refreshCandidateStripContent(candidatesShown = false)
        setDrawableToEnterKeyCorrespondingToImeOptions(mainView)
    }

    private fun setDrawableToEnterKeyCorrespondingToImeOptions(mainView: MainLayoutBinding) {
        val currentDrawable = when (currentInputType) {
            InputTypeForIME.TextWebSearchView, InputTypeForIME.TextWebSearchViewFireFox, InputTypeForIME.TextSearchView -> {
                cachedSearchDrawable
            }

            InputTypeForIME.TextMultiLine, InputTypeForIME.TextImeMultiLine, InputTypeForIME.TextShortMessage, InputTypeForIME.TextLongMessage -> {
                cachedReturnDrawable
            }

            InputTypeForIME.TextEmailAddress, InputTypeForIME.TextEmailSubject, InputTypeForIME.TextNextLine -> {
                cachedTabDrawable
            }

            InputTypeForIME.TextDone -> {
                cachedCheckDrawable
            }

            InputTypeForIME.TextSend -> {
                cachedArrowRightDrawable
            }

            else -> {
                cachedArrowRightDrawable
            }
        }
        mainView.keyboardView.setSideKeyEnterDrawable(currentDrawable)
        mainView.numberSymbolPanel.setEnterDrawable(currentDrawable)
    }

    private fun finishInputEnterKey() {
        _inputString.update { "" }
        finishComposingText()
        clearSuggestionStateAfterCommit()
        resetFlagsEnterKeyNotHenkan()
    }

    /**
     * Deletes the last grapheme cluster before the cursor or deletes the current selection.
     * This correctly handles complex emojis and user text selections.
     */
    private fun deleteLastGraphemeOrSelection() {
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun handleLeftKeyPress(gestureType: GestureType, insertString: String) {
        Timber.d("called handleLeftKeyPress $insertString ${stringInTail.get()} $gestureType")
        if (insertString.isEmpty() && stringInTail.get().isEmpty()) {
            when (gestureType) {
                GestureType.FlickRight -> {
                    sendDpadRightIfPossible()
                }

                GestureType.FlickTop -> {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
                }

                GestureType.FlickLeft -> {
                    sendDpadLeftIfPossible()
                }

                GestureType.FlickBottom -> {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
                }

                GestureType.Null -> {}
                GestureType.Down -> {}
                GestureType.Tap -> {
                    sendDpadLeftIfPossible()
                }
            }
        } else if (!isHenkan.get()) {
            lastFlickConvertedNextHiragana.set(true)
            isContinuousTapInputEnabled.set(true)
            englishSpaceKeyPressed.set(false)
            suggestionClickNum = 0
            if (insertString.isNotEmpty()) {
                val tail = stringInTail.get()
                val stringBuilder = StringBuilder(tail)
                if (insertString.length == 1) {
                    stringInTail.set(stringBuilder.insert(0, insertString.last()).toString())
                    _inputString.update { "" }
                    setSuggestionAdapterSuggestionsOnMain(emptyList())
                    mainLayoutBinding?.let { mainView ->
                        animateSuggestionImageViewVisibility(
                            mainView.suggestionVisibility, false
                        )
                    }
                } else {
                    stringInTail.set(stringBuilder.insert(0, insertString.last()).toString())
                    _inputString.update { it.dropLast(1) }
                }
            }
        }
    }

    private fun updateLeftInputString(insertString: String) {
        if (insertString.isNotEmpty()) {
            if (insertString.length == 1) {
                stringInTail.set(insertString + stringInTail.get())
                _inputString.update { "" }
                setSuggestionAdapterSuggestionsOnMain(emptyList())
                mainLayoutBinding?.let { mainView ->
                    animateSuggestionImageViewVisibility(
                        mainView.suggestionVisibility, false
                    )
                }
            } else {
                stringInTail.set(insertString.last() + stringInTail.get())
                _inputString.update { it.dropLast(1) }
            }
        }
    }

    private fun actionInRightKeyPressed(gestureType: GestureType, insertString: String) {
        when {
            insertString.isEmpty() -> handleEmptyInputString(gestureType)
            !isHenkan.get() -> handleNonHenkanTap(insertString)
        }
    }

    private fun actionInRightKeyPressed(insertString: String) {
        when {
            insertString.isEmpty() -> handleEmptyInputString()
            !isHenkan.get() -> handleNonHenkan(insertString)
        }
    }

    private fun handleEmptyInputString(gestureType: GestureType) {
        if (stringInTail.get().isEmpty()) {

            when (gestureType) {
                GestureType.FlickRight -> {
                    sendDpadRightIfPossible()
                }

                GestureType.FlickTop -> {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_UP)
                }

                GestureType.FlickLeft -> {
                    sendDpadRightIfPossible()
                }

                GestureType.FlickBottom -> {
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_DOWN)
                }

                GestureType.Null -> {}
                GestureType.Down -> {}
                GestureType.Tap -> {
                    sendDpadRightIfPossible()
                }
            }
        } else {
            val dropString = stringInTail.get().first()
            stringInTail.set(stringInTail.get().drop(1))
            _inputString.update { dropString.toString() }
        }
    }

    private suspend fun isCursorAtBeginning(): Boolean {
        val inputConnection = currentInputConnection ?: return true
        return editorConnectionReadMutex.withLock {
            withContext(Dispatchers.IO) {
                val extractedText = runCatching {
                    inputConnection.getExtractedText(ExtractedTextRequest(), 0)
                }.getOrNull()
                extractedText?.selectionStart?.let { return@withContext it <= 0 }
                val textBeforeCursor = runCatching {
                    inputConnection.getTextBeforeCursor(1, 0)
                }.getOrNull()
                textBeforeCursor.isNullOrEmpty()
            }
        }
    }

    private suspend fun isCursorAtEnd(): Boolean {
        val inputConnection = currentInputConnection ?: return true
        return editorConnectionReadMutex.withLock {
            withContext(Dispatchers.IO) {
                val extractedText = runCatching {
                    inputConnection.getExtractedText(ExtractedTextRequest(), 0)
                }.getOrNull()
                extractedText?.let {
                    val textLength = it.text?.length ?: 0
                    val cursorPosition = it.selectionEnd
                    return@withContext cursorPosition >= textLength
                }
                val textAfterCursor = runCatching {
                    inputConnection.getTextAfterCursor(1, 0)
                }.getOrNull()
                textAfterCursor.isNullOrEmpty()
            }
        }
    }

    private fun sendDpadLeftIfPossible() {
        val inputConnection = currentInputConnection ?: return
        scope.launch {
            if (!isCursorAtBeginning() && currentInputConnection === inputConnection) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_LEFT)
            }
        }
    }

    private fun sendDpadRightIfPossible() {
        val inputConnection = currentInputConnection ?: return
        scope.launch {
            if (!isCursorAtEnd() && currentInputConnection === inputConnection) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_DPAD_RIGHT)
            }
        }
    }

    private fun handleEmptyInputString() {
        if (stringInTail.get().isEmpty()) {
            handleRightCursorMoveAction()
        } else {
            val dropString = stringInTail.get().first()
            stringInTail.set(stringInTail.get().drop(1))
            _inputString.update { dropString.toString() }
        }
    }

    private fun handleNonHenkanTap(insertString: String) {
        englishSpaceKeyPressed.set(false)
        lastFlickConvertedNextHiragana.set(true)
        isContinuousTapInputEnabled.set(true)
        suggestionClickNum = 0
        if (stringInTail.get().isNotEmpty()) {
            _inputString.update { insertString + stringInTail.get().first() }
            stringInTail.set(stringInTail.get().drop(1))
        }
    }

    private fun handleNonHenkan(insertString: String) {
        Timber.d("handleNonHenkan: $insertString ${stringInTail.get()}")
        englishSpaceKeyPressed.set(false)
        lastFlickConvertedNextHiragana.set(true)
        isContinuousTapInputEnabled.set(true)
        suggestionClickNum = 0
        if (stringInTail.get().isNotEmpty()) {
            _inputString.update { insertString + stringInTail.get()[0] }
            stringInTail.set(stringInTail.get().substring(1))
        }
    }

    private fun appendCharToStringBuilder(
        char: Char, insertString: String, stringBuilder: StringBuilder
    ) {
        if (insertString.length == 1) {
            stringBuilder.append(char)
            _inputString.update { stringBuilder.toString() }
        } else {
            try {
                stringBuilder.append(insertString).deleteCharAt(insertString.lastIndex).append(char)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
            }
            _inputString.update {
                stringBuilder.toString()
            }
        }
    }

    private fun deleteStringCommon(insertString: String) {
        clearFunctionKeyConversionSource()
        val length = insertString.length
        when {
            length > 1 -> {
                _inputString.update {
                    it.dropLast(1)
                }
            }

            else -> {
                _inputString.update { "" }
                if (stringInTail.get().isEmpty()) setComposingText("", 0)
            }
        }
    }

    private fun setCurrentInputCharacterContinuous(
        char: Char, insertString: String, sb: StringBuilder
    ) {
        suggestionClickNum = 0
        _dakutenPressed.value = false
        englishSpaceKeyPressed.set(false)
        if (insertString.isNotEmpty()) {
            sb.append(insertString).append(char)
            _inputString.update {
                sb.toString()
            }
        } else {
            _inputString.update {
                char.toString()
            }
        }
    }

    private fun setCurrentInputCharacter(
        char: Char, inputForInsert: String, sb: StringBuilder,
    ) {

        if (inputForInsert.isNotEmpty()) {
            val hiraganaAtInsertPosition = inputForInsert.last()
            val nextChar = hiraganaAtInsertPosition.getNextInputChar(char)
            if (nextChar == null) {
                _inputString.update {
                    sb.append(inputForInsert).append(char).toString()
                }
            } else {
                appendCharToStringBuilder(nextChar, inputForInsert, sb)
            }
        } else {
            _inputString.update {
                char.toString()
            }
        }
    }

    private fun currentFlickPreviewContext(source: FlickPreviewSource): FlickPreviewContext {
        val surfaceEligible = when (source) {
            FlickPreviewSource.TENKEY -> !isNumberSymbolPanelShown.value
        }
        return FlickPreviewContext(
            source = source,
            editorSessionId = flickPreviewEditorSessionId,
            settingEnabled = flickEditorPreviewPreference,
            surfaceEligible = surfaceEligible,
            inputBehaviorUsesComposingText =
                currentInputBehavior == ResolvedInputBehavior.COMPOSING_TEXT,
            safeInputType = currentInputType !in passwordTypes &&
                    currentInputType !in numberTypes &&
                    currentInputType != InputTypeForIME.None,
            isHenkan = isHenkan.get(),
            composingTail = stringInTail.get(),
            hasInputConnection = currentInputConnection != null,
            baseInput = inputString.value,
            isFlickOnlyMode = isFlickOnlyMode == true,
            isContinuousTapInputEnabled = isContinuousTapInputEnabled.get(),
            lastFlickConvertedNextHiragana = lastFlickConvertedNextHiragana.get(),
        )
    }

    private fun applyPendingFlickTextMutation(text: String, isFlick: Boolean): Boolean {
        val mutation = flickInputPreviewCoordinator.consumePendingCommit(text, isFlick)
            ?: return false
        suggestionClickNum = 0
        _dakutenPressed.value = false
        englishSpaceKeyPressed.set(false)
        mutation.effects.continuousTapInputEnabled?.let(isContinuousTapInputEnabled::set)
        mutation.effects.lastFlickConvertedNextHiragana?.let(
            lastFlickConvertedNextHiragana::set
        )
        _inputString.update { mutation.resultInput }
        return true
    }

    private fun sendCharTap(
        charToSend: Char, insertString: String, sb: StringBuilder
    ) {
        if (dispatchDirectTextIfNeeded(charToSend.toString())) return
        if (applyPendingFlickTextMutation(charToSend.toString(), isFlick = false)) return
        when (currentInputType) {
            InputTypeForIME.None,
            InputTypeForIME.Number,
            InputTypeForIME.NumberDecimal,
            InputTypeForIME.NumberSigned,
            InputTypeForIME.Phone,
            InputTypeForIME.Date,
            InputTypeForIME.Datetime,
            InputTypeForIME.Time,
                -> {
                sendKeyChar(charToSend)
            }

            in passwordTypes -> {
                if (showCandidateInPasswordPreference == true) {
                    sendKeyChar(charToSend)
                } else {
                    setCurrentInputCharacterContinuous(
                        charToSend, insertString, sb
                    )
                }
            }

            else -> {
                if (isFlickOnlyMode == true) {
                    sendCharFlick(charToSend, insertString, sb)
                    isContinuousTapInputEnabled.set(true)
                    lastFlickConvertedNextHiragana.set(true)
                } else {
                    if (isContinuousTapInputEnabled.get() && lastFlickConvertedNextHiragana.get()) {
                        setCurrentInputCharacterContinuous(
                            charToSend, insertString, sb
                        )
                        lastFlickConvertedNextHiragana.set(false)
                    } else {
                        setKeyTouch(
                            charToSend, insertString, sb
                        )
                    }
                }
            }
        }
    }

    private fun sendCharFlick(
        charToSend: Char, insertString: String, sb: StringBuilder
    ) {
        if (dispatchDirectTextIfNeeded(charToSend.toString())) return
        if (applyPendingFlickTextMutation(charToSend.toString(), isFlick = true)) return
        when (currentInputType) {
            InputTypeForIME.None,
            InputTypeForIME.Number,
            InputTypeForIME.NumberDecimal,
            InputTypeForIME.NumberSigned,
            InputTypeForIME.Phone,
            InputTypeForIME.Date,
            InputTypeForIME.Datetime,
            InputTypeForIME.Time,
                -> {
                sendKeyChar(charToSend)
            }

            in passwordTypes -> {
                if (showCandidateInPasswordPreference == true) {
                    sendKeyChar(charToSend)
                } else {
                    setCurrentInputCharacterContinuous(
                        charToSend, insertString, sb
                    )
                }
            }

            else -> {
                setCurrentInputCharacterContinuous(
                    charToSend, insertString, sb
                )
            }
        }
    }

    private fun setStringBuilderForConvertStringInHiragana(
        inputChar: Char, sb: StringBuilder, insertString: String
    ) {
        if (insertString.length == 1) {
            sb.append(inputChar)
            _inputString.update {
                sb.toString()
            }
        } else {
            sb.append(insertString).deleteAt(insertString.length - 1).append(inputChar)
            _inputString.update {
                sb.toString()
            }
        }
    }

    private fun dakutenSmallLetter(
        sb: StringBuilder, insertString: String, gestureType: GestureType
    ) {
        _dakutenPressed.value = true
        englishSpaceKeyPressed.set(false)
        if (insertString.isNotEmpty()) {
            val insertPosition = insertString.last()
            insertPosition.let { c ->
                if (c.isHiragana()) {
                    when (gestureType) {
                        GestureType.Tap, GestureType.FlickBottom -> {
                            c.getDakutenSmallChar()?.let { dakutenChar ->
                                setStringBuilderForConvertStringInHiragana(
                                    dakutenChar, sb, insertString
                                )
                            }
                        }

                        GestureType.FlickLeft -> {
                            c.getDakutenFlickLeft()?.let { dakutenChar ->
                                setStringBuilderForConvertStringInHiragana(
                                    dakutenChar, sb, insertString
                                )
                            }
                        }

                        GestureType.FlickRight -> {
                            c.getDakutenFlickRight()?.let { dakutenChar ->
                                setStringBuilderForConvertStringInHiragana(
                                    dakutenChar, sb, insertString
                                )
                            }
                        }

                        GestureType.FlickTop -> {
                            c.getDakutenFlickTop()?.let { dakutenChar ->
                                setStringBuilderForConvertStringInHiragana(
                                    dakutenChar, sb, insertString
                                )
                            }
                        }

                        else -> {}
                    }
                }
            }
        }
    }

    fun switchNextKeyboard() {
        setCurrentInputModeForSession(InputMode.ModeJapanese)
        showTenKeyKeyboard()
        _isNumberSymbolPanelShown.value = false
        mainLayoutBinding?.let { mainView ->
            setKeyboardSizeSwitchKeyboard(mainView)
        }
    }

    private fun smallBigLetterConversionEnglish(
        sb: StringBuilder, insertString: String,
    ) {
        _dakutenPressed.value = true
        englishSpaceKeyPressed.set(false)

        if (insertString.isNotEmpty()) {
            val insertPosition = insertString.last()
            insertPosition.let { c ->
                if (!c.isHiragana()) {
                    c.getDakutenSmallChar()?.let { dakutenChar ->
                        setStringBuilderForConvertStringInHiragana(dakutenChar, sb, insertString)
                    }
                }
            }
        }
    }

    private fun handleDakutenSmallLetterKey(
        sb: StringBuilder,
        isFlick: Boolean,
        char: Char?,
        insertString: String,
        mainView: MainLayoutBinding,
        gestureType: GestureType
    ) {
        mainView.keyboardView.let {
            when (it.currentInputMode.value) {
                InputMode.ModeJapanese -> {
                    dakutenSmallLetter(
                        sb, insertString, gestureType
                    )
                }

                InputMode.ModeEnglish -> {
                    // Shift / caps lock is handled inside TenKey.
                }

                InputMode.ModeNumber -> {
                    if (char != null) {
                        if (isFlick) {
                            sendCharFlick(
                                charToSend = char, insertString = insertString, sb = sb
                            )
                            isContinuousTapInputEnabled.set(true)
                            lastFlickConvertedNextHiragana.set(true)
                        } else {
                            sendCharTap(
                                charToSend = char, insertString = insertString, sb = sb
                            )
                        }
                    }
                }
            }
        }
    }

    private fun setKeyTouch(
        key: Char, insertString: String, sb: StringBuilder,
    ) {
        suggestionClickNum = 0
        _dakutenPressed.value = false
        englishSpaceKeyPressed.set(false)
        lastFlickConvertedNextHiragana.set(false)
        isContinuousTapInputEnabled.set(false)
        if (isHenkan.get()) {
            finishComposingText()
            setComposingText("", 0)
            _inputString.update {
                key.toString()
            }
            isHenkan.set(false)
            suggestionAdapter?.updateHighlightPosition(RecyclerView.NO_POSITION)
            isFirstClickHasStringTail = false
        } else {
            setCurrentInputCharacter(
                key, insertString, sb
            )
        }
    }

    private fun setConvertLetterInJapaneseFromButton(
        suggestions: List<Candidate>,
        isSpaceKey: Boolean,
        mainView: MainLayoutBinding,
        insertString: String
    ) {
        if (suggestionClickNum > suggestions.size) suggestionClickNum = 0
        val listIterator = suggestions.listIterator((suggestionClickNum - 1).coerceAtLeast(0))
        Timber.d("setConvertLetterInJapaneseFromButton ${listIterator.hasPrevious()} ${listIterator.hasNext()} $isSpaceKey")
        when {
            !listIterator.hasPrevious() && isSpaceKey -> {
                setSuggestionComposingText(suggestions, insertString)
                val selectedIndex = (suggestionClickNum - 1).coerceAtLeast(0)
                mainView.suggestionRecyclerView.smoothScrollToPosition(selectedIndex)
                suggestionAdapter?.updateHighlightPosition(selectedIndex)
            }

            !listIterator.hasPrevious() && !isSpaceKey -> {
                setSuggestionComposingText(suggestions, insertString)
                val selectedIndex = (suggestionClickNum - 1).coerceAtLeast(0)
                mainView.suggestionRecyclerView.smoothScrollToPosition(selectedIndex)
                suggestionAdapter?.updateHighlightPosition(selectedIndex)
            }

            listIterator.hasNext() && isSpaceKey -> {
                if (suggestionClickNum > suggestions.size) suggestionClickNum = 0
                setSuggestionComposingText(suggestions, insertString)
            }

            listIterator.hasNext() && !isSpaceKey -> {
                if (suggestionClickNum > suggestions.size) suggestionClickNum = 0
                setSuggestionComposingText(suggestions, insertString)
            }
        }
    }

    private fun setSpaceKeyActionEnglishAndNumberNotEmpty(insertString: String) {
        Timber.d("setSpaceKeyActionEnglishAndNumberNotEmpty: $insertString ${stringInTail.get()}")
        if (stringInTail.get().isNotEmpty()) {
            val extractedText = getExtractedText(ExtractedTextRequest(), 0)
            val currentCursorPosition = extractedText?.selectionEnd ?: 0
            commitText("$insertString $stringInTail", 1)
            val newCursorPosition =
                (currentCursorPosition - stringInTail.get().length + 1).coerceAtLeast(0)
            stringInTail.set("")
            setSelection(newCursorPosition, newCursorPosition)
            Timber.d("setSpaceKeyActionEnglishAndNumberNotEmpty: $currentCursorPosition ${extractedText?.text}")
        } else {
            commitText("$insertString ", 1)
        }
        _inputString.update {
            ""
        }
        if (isHenkan.get()) {
            setSuggestionAdapterSuggestionsOnMain(emptyList())
            isHenkan.set(false)
            suggestionClickNum = 0
            suggestionAdapter?.updateHighlightPosition(-1)
        }
    }

    private fun setSpaceKeyActionEnglishAndNumberEmpty(
        isFlick: Boolean,
        currentInputMode: InputMode
    ) {
        Timber.d("setSpaceKeyActionEnglishAndNumberEmpty: $isFlick ${stringInTail.get()}")
        if (stringInTail.get().isNotEmpty()) {
            commitText(" $stringInTail", 1)
            stringInTail.set("")
        } else {
            commitText(
                resolveEmptySpaceForCurrentMode(
                    isFlick = isFlick,
                    currentInputMode = currentInputMode
                ),
                1
            )
        }
        _inputString.update { "" }
        if (isHenkan.get()) {
            setSuggestionAdapterSuggestionsOnMain(emptyList())
            isHenkan.set(false)
            suggestionClickNum = 0
            suggestionAdapter?.updateHighlightPosition(-1)
        }
    }

    private var isFirstClickHasStringTail = false

    private fun setSuggestionComposingText(suggestions: List<Candidate>, insertString: String) {
        if (suggestionClickNum == 1 && stringInTail.get().isNotEmpty()) {
            isFirstClickHasStringTail = true
        }

        Timber.d("setSuggestionComposingText: $isFirstClickHasStringTail $suggestionClickNum ${stringInTail.get()}")

        val index = resolveNonLoadingCandidateIndex(
            suggestions = suggestions,
            insertString = insertString,
            requestedIndex = (suggestionClickNum - 1).coerceAtLeast(0)
        ) ?: return
        if (suggestionClickNum <= 0) suggestionClickNum = 1
        suggestionClickNum = index + 1
        suggestionAdapter?.updateHighlightPosition(index)

        val nextSuggestion = suggestions[index]
        val candidateType = nextSuggestion.type.toInt()
        val suggestionText = nextSuggestion.string
        val suggestionLength = nextSuggestion.length.toInt()
        if (candidateType == 5 || candidateType == 7 || candidateType == 8) {
            val tail = insertString.substring(suggestionLength)
            if (!isFirstClickHasStringTail) stringInTail.set(tail)
        } else if (candidateType == 15) {
            val (correctedReading) = nextSuggestion.string.correctReading()
            val fullText = correctedReading + stringInTail
            applyComposingText(
                text = fullText,
                highlightLength = correctedReading.length,
                backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.orange),
                textColor = null
            )
            return
        }
        val fullText = suggestionText + stringInTail
        applyComposingText(
            text = fullText,
            highlightLength = suggestionText.length,
            backgroundColor = getColor(net.pakutoma.jasmine.core.R.color.orange),
            textColor = null
        )
    }

    /**
     * ComposingTextを適用する（ハイライト指定あり）
     */
    private fun applyComposingText(
        text: String,
        highlightLength: Int,
        @ColorInt backgroundColor: Int,
        @ColorInt textColor: Int? = null
    ) {
        applyComposingTextRange(
            text = text,
            highlightStart = 0,
            highlightEnd = highlightLength,
            backgroundColor = backgroundColor,
            textColor = textColor
        )
    }

    private fun applyComposingTextRange(
        text: String,
        highlightStart: Int,
        highlightEnd: Int,
        @ColorInt backgroundColor: Int,
        @ColorInt textColor: Int? = null
    ) {
        val spannableString = SpannableString(text)
        val safeStart = highlightStart.coerceIn(0, text.length)
        val safeEnd = highlightEnd.coerceIn(safeStart, text.length)
        val spanFlag = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE or Spannable.SPAN_COMPOSING

        spannableString.apply {
            // 背景色
            setSpan(
                BackgroundColorSpan(backgroundColor),
                safeStart,
                safeEnd,
                spanFlag
            )

            // テキスト色
            textColor?.let { color ->
                setSpan(
                    ForegroundColorSpan(color),
                    safeStart,
                    safeEnd,
                    spanFlag
                )
            }

            if (text.isNotEmpty()) {
                setSpan(
                    UnderlineSpan(),
                    0,
                    text.length,
                    spanFlag
                )
            }
        }

        setComposingText(spannableString, 1)
    }

    private fun setNextReturnInputCharacter(insertString: String) {
        _dakutenPressed.value = true
        englishSpaceKeyPressed.set(false)
        val sb = StringBuilder()
        if (insertString.isNotEmpty()) {
            val insertPosition = insertString.last()
            insertPosition.let { c ->
                c.getNextReturnInputChar()?.let { charForReturn ->
                    appendCharToStringBuilder(
                        charForReturn, insertString, sb
                    )
                }
            }
        }
    }

    private fun performKeyPressHapticFeedback() {
        mainLayoutBinding?.root?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private fun toggleEmojiKeyboard() {
        if (currentInputType in numberTypes && !_keyboardSymbolViewState.value.isShown) return
        _keyboardSymbolViewState.value = SymbolKeyboardState(
            isShown = !_keyboardSymbolViewState.value.isShown
        )
        stringInTail.set("")
        finishComposingText()
        setComposingText("", 0)
        _inputString.update { "" }
    }

    private fun isDevicePhysicalKeyboard(device: InputDevice?): Boolean {
        if (device == null) return false
        if (
            PhysicalKeyboardDevicePolicy.isKnownAvdHostKeyboard(
                isDebugBuild = BuildConfig.DEBUG,
                buildFingerprint = Build.FINGERPRINT,
                deviceName = device.name,
            )
        ) {
            return false
        }

        // Checks that it's not the software keyboard
        val isNotVirtual = !device.isVirtual

        // Checks that it has keyboard-like buttons
        val hasKeyboardSource = (device.sources and InputDevice.SOURCE_KEYBOARD) != 0

        // THIS IS THE CRITICAL FIX:
        // Checks that it's a full alphabetic keyboard, not just a few buttons.
        val isAlphabetic = device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC

        return isNotVirtual && hasKeyboardSource && isAlphabetic
    }

    /**
     * Handles moving to the next page and looping back to the start.
     */
    private fun goToNextPageForFloatingCandidate() {
        if (fullSuggestionsList.isEmpty()) return
        val maxPage = (fullSuggestionsList.size - 1) / PAGE_SIZE
        currentPage = if (currentPage >= maxPage) 0 else currentPage + 1
        currentHighlightIndex = 0
        displayCurrentPage()
    }

    private fun goToPreviousPageForFloatingCandidate() {
        // Only proceed if we are not on the first page
        if (currentPage > 0) {
            currentPage--
            currentHighlightIndex = 0
            displayCurrentPage()
        }
    }

    private fun checkForPhysicalKeyboard(
        hasPhysicalKeyboard: Boolean
    ) {
        if (hasPhysicalKeyboard) {
            Timber.d("A physical keyboard is connected.")
            hasHardwareKeyboardConnected = true
            physicalKeyboardOverlayController.dismissAll()
            scope.launch {
                delay(32)
                _physicalKeyboardEnable.emit(true)
            }
        } else {
            Timber.d("No physical keyboard is connected.")
            physicalKeyboardOverlayController.dismissAll()
            scope.launch {
                _physicalKeyboardEnable.emit(false)
            }
        }
    }

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override fun getTextBeforeCursor(p0: Int, p1: Int): CharSequence? {
        return currentInputConnection?.getTextBeforeCursor(p0, p1)
    }

    override fun getTextAfterCursor(p0: Int, p1: Int): CharSequence? {
        return currentInputConnection?.getTextAfterCursor(p0, p1)
    }

    override fun getSelectedText(p0: Int): CharSequence? {
        return currentInputConnection?.getSelectedText(p0)
    }

    override fun getCursorCapsMode(p0: Int): Int {
        if (currentInputConnection == null) return 0
        return currentInputConnection.getCursorCapsMode(p0)
    }

    override fun getExtractedText(p0: ExtractedTextRequest?, p1: Int): ExtractedText? {
        return currentInputConnection.getExtractedText(p0, p1)
    }

    override fun sendDownUpKeyEvents(keyEventCode: Int) {
        jasmineLeftContextCache.invalidate()
        super.sendDownUpKeyEvents(keyEventCode)
    }

    override fun sendKeyChar(charCode: Char) {
        jasmineLeftContextCache.invalidate()
        super.sendKeyChar(charCode)
    }

    override fun deleteSurroundingText(p0: Int, p1: Int): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        flickInputPreviewCoordinator.cancel(restore = true)
        return currentInputConnection.deleteSurroundingText(p0, p1)
    }

    override fun deleteSurroundingTextInCodePoints(p0: Int, p1: Int): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        flickInputPreviewCoordinator.cancel(restore = true)
        return currentInputConnection.deleteSurroundingTextInCodePoints(p0, p1)
    }

    override fun setComposingText(p0: CharSequence?, p1: Int): Boolean {
        if (currentInputConnection == null) return false
        return composingTextArbiter.setCanonical(p0, p1)
    }

    override fun setComposingRegion(p0: Int, p1: Int): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        flickInputPreviewCoordinator.cancel(restore = true)
        return currentInputConnection.setComposingRegion(p0, p1)
    }

    override fun finishComposingText(): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        flickInputPreviewCoordinator.cancel(restore = true)
        clearFunctionKeyConversionSource()
        return composingTextArbiter.finishCanonical()
    }

    override fun commitText(p0: CharSequence?, p1: Int): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        flickInputPreviewCoordinator.cancel(restore = true)
        clearFunctionKeyConversionSource()
        val committed = currentInputConnection.commitText(p0, p1)
        if (committed) composingTextArbiter.markCanonicalFinished()
        return committed
    }

    override fun commitCompletion(p0: CompletionInfo?): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        flickInputPreviewCoordinator.cancel(restore = true)
        return currentInputConnection.commitCompletion(p0)
    }

    override fun commitCorrection(p0: CorrectionInfo?): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        flickInputPreviewCoordinator.cancel(restore = true)
        return currentInputConnection.commitCorrection(p0)
    }

    override fun setSelection(p0: Int, p1: Int): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        flickInputPreviewCoordinator.cancel(restore = true)
        return currentInputConnection.setSelection(p0, p1)
    }

    override fun performEditorAction(p0: Int): Boolean {
        if (currentInputConnection == null) return false
        return currentInputConnection.performEditorAction(p0)
    }

    override fun performContextMenuAction(p0: Int): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        return currentInputConnection.performContextMenuAction(p0)
    }

    override fun beginBatchEdit(): Boolean {
        if (currentInputConnection == null) return false
        return currentInputConnection.beginBatchEdit()
    }

    override fun endBatchEdit(): Boolean {
        if (currentInputConnection == null) return false
        return currentInputConnection.endBatchEdit()
    }

    override fun sendKeyEvent(p0: KeyEvent?): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        return currentInputConnection.sendKeyEvent(p0)
    }

    override fun clearMetaKeyStates(p0: Int): Boolean {
        if (currentInputConnection == null) return false
        return currentInputConnection.clearMetaKeyStates(p0)
    }

    override fun reportFullscreenMode(p0: Boolean): Boolean {
        if (currentInputConnection == null) return false
        return currentInputConnection.reportFullscreenMode(p0)
    }

    override fun performPrivateCommand(p0: String?, p1: Bundle?): Boolean {
        if (currentInputConnection == null) return false
        return currentInputConnection.performPrivateCommand(p0, p1)
    }

    override fun requestCursorUpdates(p0: Int): Boolean {
        if (currentInputConnection == null) return false
        return currentInputConnection.requestCursorUpdates(p0)
    }

    override fun getHandler(): Handler? {
        return currentInputConnection?.handler
    }

    override fun closeConnection() {
        jasmineLeftContextCache.invalidate()
        if (currentInputConnection == null) return
        return currentInputConnection.closeConnection()
    }

    override fun commitContent(
        inputContent: InputContentInfo, flags: Int, opts: Bundle?
    ): Boolean {
        if (currentInputConnection == null) return false
        jasmineLeftContextCache.invalidate()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            currentInputConnection.commitContent(inputContent, flags, opts)
        } else {
            false
        }
    }

    override fun onInputDeviceAdded(p0: Int) {
        val device = inputManager.getInputDevice(p0)
        if (isDevicePhysicalKeyboard(device)) {
            Timber.d("Physical keyboard connected: ${device?.name}")
            hasHardwareKeyboardConnected = true
            scope.launch {
                _physicalKeyboardEnable.emit(true)
            }
        }
    }

    override fun onInputDeviceChanged(p0: Int) {
        Timber.d("Input device removed: ID $p0")
        val hasPhysicalKeyboard = inputManager.inputDeviceIds.any { deviceId ->
            isDevicePhysicalKeyboard(inputManager.getInputDevice(deviceId))
        }
        checkForPhysicalKeyboard(hasPhysicalKeyboard)
    }

    override fun onInputDeviceRemoved(p0: Int) {
        val device = inputManager.getInputDevice(p0)
        Timber.d("Input device changed: ${device?.name}")
        hasHardwareKeyboardConnected = false
        scope.launch {
            _physicalKeyboardEnable.emit(false)
        }
    }
}
