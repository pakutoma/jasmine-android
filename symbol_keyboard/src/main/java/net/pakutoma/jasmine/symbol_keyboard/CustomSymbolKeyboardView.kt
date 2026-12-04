package net.pakutoma.jasmine.symbol_keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.tabs.TabLayout
import net.pakutoma.jasmine.core.data.clicked_symbol.SymbolMode
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalette
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.core.domain.touch.KeyRepeatController
import net.pakutoma.jasmine.symbol_keyboard.data.clicked_symbol.ClickedSymbol
import net.pakutoma.jasmine.symbol_keyboard.data.emoji.Emoji
import net.pakutoma.jasmine.symbol_keyboard.data.emoji.EmojiCategory
import net.pakutoma.jasmine.symbol_keyboard.data.emoticon.Emoticon
import net.pakutoma.jasmine.symbol_keyboard.data.emoticon.EmoticonCategory
import net.pakutoma.jasmine.symbol_keyboard.data.symbol.Symbol
import net.pakutoma.jasmine.symbol_keyboard.data.symbol.SymbolCategory
import net.pakutoma.jasmine.symbol_keyboard.domain.EmojiSkinToneSupport
import net.pakutoma.jasmine.symbol_keyboard.listeners.DeleteButtonSymbolViewClickListener
import net.pakutoma.jasmine.symbol_keyboard.listeners.ReturnToTenKeyButtonClickListener
import net.pakutoma.jasmine.symbol_keyboard.listeners.SymbolRecyclerViewItemClickListener
import net.pakutoma.jasmine.symbol_keyboard.listeners.SymbolRecyclerViewItemLongClickListener
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@SuppressLint("ClickableViewAccessibility")
class CustomSymbolKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ConstraintLayout(context, attrs, defStyleAttr) {

    private val categoryTab: TabLayout
    private val modeTab: TabLayout
    private val recycler: RecyclerView
    private val symbolAdapter = SymbolAdapter()
    private val gridLM = GridLayoutManager(context, 3, RecyclerView.HORIZONTAL, false)

    // View References for functional keys
    private val returnButton: TextView
    private val deleteButton: ShapeableImageView
    private val deleteKeyRepeatController = KeyRepeatController(
        defaultInitialDelayMs = ViewConfiguration.getLongPressTimeout().toLong(),
    )

    // Theme Colors (Default values)
    private var themePalette: JasmineThemePalette = JasmineThemePalettePolicy.DARK
    private var themeBackgroundColor: Int = JasmineThemePalettePolicy.DARK.keyboardBackgroundColor
    private var themeStripBackgroundColor: Int = JasmineThemePalettePolicy.DARK.candidateStripBackgroundColor
    private var themeIconColor: Int = JasmineThemePalettePolicy.DARK.symbolSelectedIconColor
    private var themeSelectedIconColor: Int = JasmineThemePalettePolicy.DARK.normalKeyTextColor
    private var themeKeyBackgroundColor: Int = JasmineThemePalettePolicy.DARK.normalKeyColor
    private var themeSpecialKeyBackgroundColor: Int = JasmineThemePalettePolicy.DARK.specialKeyColor
    private var themeSpecialKeyPressedColor: Int = JasmineThemePalettePolicy.DARK.specialKeyPressedColor
    private var themeBorderColor: Int = JasmineThemePalettePolicy.DARK.borderColor

    // Flag to check if palette has been applied
    private var isPaletteApplied = false

    private var emojiMap: Map<EmojiCategory, List<Emoji>> = emptyMap()
    private var emoticonMap: Map<EmoticonCategory, List<String>> = emptyMap()
    private var symbolMap: Map<SymbolCategory, List<String>> = emptyMap()

    private var historyEmojiList: MutableList<String> = mutableListOf()
    private var historyEmoticonList: MutableList<String> = mutableListOf()
    private var historySymbolList: MutableList<String> = mutableListOf()

    private var symbolsHistory: List<ClickedSymbol> = emptyList()
    private var currentMode: SymbolMode = SymbolMode.EMOJI

    private var pagingJob: Job? = null
    private var lifecycleOwner: LifecycleOwner? = null
    private var skinTonePopup: PopupWindow? = null

    private var returnListener: ReturnToTenKeyButtonClickListener? = null
    private var deleteClickListener: DeleteButtonSymbolViewClickListener? = null
    private var itemClickListener: SymbolRecyclerViewItemClickListener? = null
    private var itemLongClickListener: SymbolRecyclerViewItemLongClickListener? = null

    init {
        inflate(context, R.layout.symbol_keyboard_main_layout, this)

        categoryTab = findViewById(R.id.category_tab_layout)
        modeTab = findViewById(R.id.mode_tab_layout)
        recycler = findViewById(R.id.symbol_candidate_recycler_view)
        returnButton = findViewById(R.id.return_jp_keyboard_button)
        deleteButton = findViewById(R.id.symbol_keyboard_delete_key)

        // Initialize default colors
        themeIconColor =
            ContextCompat.getColor(context, net.pakutoma.jasmine.core.R.color.keyboard_icon_color)
        themeSelectedIconColor =
            ContextCompat.getColor(context, net.pakutoma.jasmine.core.R.color.enter_key_bg)
        themeKeyBackgroundColor =
            ContextCompat.getColor(context, net.pakutoma.jasmine.core.R.color.keyboard_bg)

        recycler.apply {
            layoutManager = gridLM
            adapter = symbolAdapter
            itemAnimator = null
        }

        symbolAdapter.setOnItemClickListener { str ->
            itemClickListener?.onClick(ClickedSymbol(mode = currentMode, symbol = str))
        }

        symbolAdapter.setOnItemLongClickListener { str, pos, anchor ->
            if (
                currentMode == SymbolMode.EMOJI &&
                !isHistoryCategorySelected() &&
                EmojiSkinToneSupport.hasSkinToneVariants(str)
            ) {
                showSkinTonePopup(str, anchor)
                return@setOnItemLongClickListener
            }

            val historyList = when (currentMode) {
                SymbolMode.EMOJI -> historyEmojiList
                SymbolMode.EMOTICON -> historyEmoticonList
                SymbolMode.SYMBOL -> historySymbolList
                else -> emptyList()
            }
            if (historyList.isNotEmpty()
                && categoryTab.selectedTabPosition == 0
                && pos in historyList.indices
            ) {
                itemLongClickListener?.onLongClick(
                    ClickedSymbol(mode = currentMode, symbol = str),
                    position = pos
                )
                when (currentMode) {
                    SymbolMode.EMOJI -> historyEmojiList =
                        historyEmojiList.toMutableList().apply { removeAt(pos) }

                    SymbolMode.EMOTICON -> historyEmoticonList =
                        historyEmoticonList.toMutableList().apply { removeAt(pos) }

                    SymbolMode.SYMBOL -> historySymbolList =
                        historySymbolList.toMutableList().apply { removeAt(pos) }

                    else -> {}
                }
                updateSymbolsForCategory(0)
            }
        }

        returnButton.setOnClickListener {
            returnListener?.onClick()
        }

        deleteButton.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    deleteKeyRepeatController.start(
                        onFirstLongPress = { deleteClickListener?.onClick() },
                        onRepeat = { deleteClickListener?.onClick() },
                    )
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
                    val outside = event.x < -slop || event.x > v.width + slop ||
                        event.y < -slop || event.y > v.height + slop
                    if (outside) {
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
                        deleteClickListener?.onClick()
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

        modeTab.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                currentMode = SymbolMode.entries[tab?.position ?: 0]
                buildCategoryTabs()
                categoryTab.getTabAt(0)?.select()
                updateSymbolsForCategory(0)
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        categoryTab.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                updateSymbolsForCategory(tab?.position ?: 0)
            }

            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })
    }

    /**
     * 統一テーマパレットを用いてフラット（角丸なし・影なし）テーマを適用する。
     */
    fun applyPalette(palette: JasmineThemePalette) {
        this.themePalette = palette
        this.themeBackgroundColor = palette.keyboardBackgroundColor
        this.themeStripBackgroundColor = palette.candidateStripBackgroundColor
        this.themeIconColor = palette.symbolSelectedIconColor
        this.themeSelectedIconColor = palette.normalKeyTextColor
        this.themeKeyBackgroundColor = palette.normalKeyColor
        this.themeSpecialKeyBackgroundColor = palette.specialKeyColor
        this.themeSpecialKeyPressedColor = palette.specialKeyPressedColor
        this.themeBorderColor = palette.borderColor
        this.isPaletteApplied = true

        applyFlatThemeChrome()
    }

    private fun applyFlatThemeChrome() {
        // 1. 全体の背景色とグリッド領域
        this.setBackgroundColor(themeBackgroundColor)
        recycler.setBackgroundColor(themeKeyBackgroundColor)

        // 2. タブのアイコン・テキスト色（選択中をくっきり、非選択を控えめに）
        val states = arrayOf(
            intArrayOf(android.R.attr.state_selected),
            intArrayOf(-android.R.attr.state_selected)
        )
        val colors = intArrayOf(
            themeSelectedIconColor,
            themeIconColor
        )
        val tabColorStateList = ColorStateList(states, colors)

        // 3. Category Tab（上部バー：フラット＋上下1dp罫線＋下線インジケータ）
        categoryTab.backgroundTintList = null
        categoryTab.background = createFlatBarDrawable(
            fillColor = themeStripBackgroundColor,
            borderColor = themeBorderColor,
            topBorder = true,
            bottomBorder = true
        )
        categoryTab.tabIconTint = tabColorStateList
        categoryTab.setTabTextColors(themeIconColor, themeSelectedIconColor)
        categoryTab.setSelectedTabIndicatorColor(themeSelectedIconColor)
        categoryTab.tabRippleColor = null
        enableStandardClipping(categoryTab)
        applyFlatThemeToTabs(
            tabLayout = categoryTab,
            selectedColor = Color.TRANSPARENT,
            pressedColor = themeSpecialKeyPressedColor
        )

        // 4. Mode Tab（下部中央バー：通常キーボード機能キーと同色＋上端1dp罫線）
        modeTab.backgroundTintList = null
        modeTab.background = createFlatBarDrawable(
            fillColor = themeSpecialKeyBackgroundColor,
            borderColor = themeBorderColor,
            topBorder = true,
            bottomBorder = false
        )
        modeTab.tabIconTint = tabColorStateList
        modeTab.setSelectedTabIndicatorColor(themeSelectedIconColor)
        modeTab.tabRippleColor = null
        enableStandardClipping(modeTab)
        applyFlatThemeToTabs(
            tabLayout = modeTab,
            selectedColor = themeSpecialKeyPressedColor,
            pressedColor = themeSpecialKeyPressedColor
        )

        // 5. 機能キー (Return/Delete) — 通常キーボードの特殊キーと完全に同一のフラット表現
        val borderWidthPx = dpToPx(1).coerceAtLeast(1)
        returnButton.background = createFlatKeyDrawable(
            normalColor = themeSpecialKeyBackgroundColor,
            pressedColor = themeSpecialKeyPressedColor,
            borderColor = themeBorderColor,
            borderWidthPx = borderWidthPx
        )
        deleteButton.background = createFlatKeyDrawable(
            normalColor = themeSpecialKeyBackgroundColor,
            pressedColor = themeSpecialKeyPressedColor,
            borderColor = themeBorderColor,
            borderWidthPx = borderWidthPx
        )

        returnButton.setPadding(0, 0, 0, 0)
        deleteButton.setPadding(0, 0, 0, 0)

        returnButton.setTextColor(themePalette.specialKeyTextColor)
        deleteButton.setColorFilter(themePalette.specialKeyTextColor, PorterDuff.Mode.SRC_IN)
        updateModeTabCustomViewColors(tabColorStateList)

        symbolAdapter.setThemeColors(
            textColor = themePalette.normalKeyTextColor,
            highlightColor = themePalette.normalKeyPressedColor
        )
    }

    private fun enableStandardClipping(tabLayout: TabLayout) {
        tabLayout.clipChildren = true
        tabLayout.clipToPadding = true
        val slidingTabStrip = tabLayout.getChildAt(0) as? ViewGroup
        slidingTabStrip?.clipChildren = true
        slidingTabStrip?.clipToPadding = true
    }

    private fun applyFlatThemeToTabs(
        tabLayout: TabLayout,
        @ColorInt selectedColor: Int,
        @ColorInt pressedColor: Int,
    ) {
        val slidingTabStrip = tabLayout.getChildAt(0) as? ViewGroup ?: return

        for (i in 0 until slidingTabStrip.childCount) {
            val tabView = slidingTabStrip.getChildAt(i)
            (tabView.layoutParams as? ViewGroup.MarginLayoutParams)?.let { params ->
                params.setMargins(0, 0, 0, 0)
                tabView.layoutParams = params
            }
            tabView.background = createFlatTabItemDrawable(
                selectedColor = selectedColor,
                pressedColor = pressedColor
            )
            val horizontalPadding = dpToPx(8)
            tabView.setPadding(horizontalPadding, 0, horizontalPadding, 0)
            tabView.invalidate()
        }
        tabLayout.requestLayout()
    }

    private fun createFlatKeyDrawable(
        @ColorInt normalColor: Int,
        @ColorInt pressedColor: Int,
        @ColorInt borderColor: Int,
        borderWidthPx: Int,
    ): Drawable {
        fun shape(@ColorInt color: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(color)
            setStroke(borderWidthPx, borderColor)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(pressedColor))
            addState(intArrayOf(), shape(normalColor))
        }
    }

    private fun createFlatTabItemDrawable(
        @ColorInt selectedColor: Int,
        @ColorInt pressedColor: Int,
    ): Drawable {
        fun shape(@ColorInt color: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(color)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(pressedColor))
            addState(intArrayOf(android.R.attr.state_selected), shape(selectedColor))
            addState(intArrayOf(), shape(Color.TRANSPARENT))
        }
    }

    private fun createFlatBarDrawable(
        @ColorInt fillColor: Int,
        @ColorInt borderColor: Int,
        topBorder: Boolean,
        bottomBorder: Boolean,
    ): Drawable {
        val borderPx = dpToPx(1).coerceAtLeast(1)
        val borderBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(borderColor)
        }
        val fill = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 0f
            setColor(fillColor)
        }
        return LayerDrawable(arrayOf(borderBg, fill)).apply {
            setLayerInset(
                1,
                0,
                if (topBorder) borderPx else 0,
                0,
                if (bottomBorder) borderPx else 0
            )
        }
    }

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true

            private val SWIPE_DISTANCE_THRESHOLD = 30f
            private val SWIPE_VELOCITY_THRESHOLD = 100

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y

                if (kotlin.math.abs(dx) > SWIPE_DISTANCE_THRESHOLD
                    && kotlin.math.abs(vx) > SWIPE_VELOCITY_THRESHOLD
                    && kotlin.math.abs(dx) > kotlin.math.abs(dy)
                ) {
                    if (dx > 0) selectPreviousCategory()
                    else selectNextCategory()
                    return true
                }
                return false
            }
        }
    )

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val loc = IntArray(2).also { recycler.getLocationOnScreen(it) }
        val y = ev.rawY
        if (y >= loc[1] && y <= loc[1] + recycler.height) {
            gestureDetector.onTouchEvent(ev)
        }
        return super.dispatchTouchEvent(ev)
    }

    fun setLifecycleOwner(owner: LifecycleOwner) {
        lifecycleOwner = owner
    }

    fun setOnReturnToTenKeyButtonClickListener(l: ReturnToTenKeyButtonClickListener) {
        returnListener = l
    }

    fun setOnDeleteButtonSymbolViewClickListener(l: DeleteButtonSymbolViewClickListener) {
        deleteClickListener = l
    }

    fun setOnSymbolRecyclerViewItemClickListener(l: SymbolRecyclerViewItemClickListener) {
        itemClickListener = l
    }

    fun setOnSymbolRecyclerViewItemLongClickListener(l: SymbolRecyclerViewItemLongClickListener) {
        itemLongClickListener = l
    }

    fun setSymbolLists(
        emojiList: List<Emoji>,
        emoticons: List<Emoticon>,
        symbols: List<Symbol>,
        symbolsHistory: List<ClickedSymbol>,
        symbolMode: SymbolMode = SymbolMode.EMOJI,
    ) {
        this.symbolsHistory = symbolsHistory

        historyEmojiList = symbolsHistory
            .filter { it.mode == SymbolMode.EMOJI }
            .map { it.symbol }
            .toMutableList()
        historyEmoticonList = symbolsHistory
            .filter { it.mode == SymbolMode.EMOTICON }
            .map { it.symbol }
            .toMutableList()
        historySymbolList = symbolsHistory
            .filter { it.mode == SymbolMode.SYMBOL }
            .map { it.symbol }
            .toMutableList()

        this.emoticonMap = emoticons
            .groupBy { it.category }
            .mapValues { entry -> entry.value.map { it.symbol } }
        this.symbolMap = symbols
            .groupBy { it.category }
            .mapValues { entry -> entry.value.map { it.symbol } }
        this.emojiMap = emojiList
            .groupBy { it.category }
            .toSortedMap(categoryOrder)

        currentMode = symbolMode
        buildModeTabs()
        buildCategoryTabs()
        modeTab.getTabAt(symbolMode.ordinal)?.select()
        categoryTab.getTabAt(0)?.select()
        updateSymbolsForCategory(0)
    }

    private fun buildModeTabs() {
        modeTab.removeAllTabs()
        val tabColorStateList = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_selected),
                intArrayOf(-android.R.attr.state_selected)
            ),
            intArrayOf(themeSelectedIconColor, themeIconColor)
        )
        modeTab.addTab(modeTab.newTab().setIcon(net.pakutoma.jasmine.core.R.drawable.mood_24px))
        modeTab.addTab(
            modeTab.newTab().setCustomView(createEmoticonModeTabView(tabColorStateList))
        )
        modeTab.addTab(modeTab.newTab().setIcon(net.pakutoma.jasmine.core.R.drawable.star_24px))

        // テーマ適用フラグが立っている場合、タブ再構築後にフラットスタイルを適用
        if (isPaletteApplied) {
            applyFlatThemeToTabs(
                tabLayout = modeTab,
                selectedColor = themeSpecialKeyPressedColor,
                pressedColor = themeSpecialKeyPressedColor
            )
            updateModeTabCustomViewColors(tabColorStateList)
        }
    }

    private fun createEmoticonModeTabView(colorStateList: ColorStateList): TextView {
        return androidx.appcompat.widget.AppCompatTextView(context).apply {
            text = "^_^"
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            textLocale = java.util.Locale.JAPAN
            includeFontPadding = false
            isAllCaps = false
            textSize = 15f
            gravity = android.view.Gravity.CENTER
            isDuplicateParentStateEnabled = true
            setTextColor(colorStateList)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun updateModeTabCustomViewColors(colorStateList: ColorStateList) {
        for (i in 0 until modeTab.tabCount) {
            (modeTab.getTabAt(i)?.customView as? TextView)?.setTextColor(colorStateList)
        }
    }

    private fun buildCategoryTabs() {
        categoryTab.removeAllTabs()
        val historyIcon = net.pakutoma.jasmine.core.R.drawable.history_24dp

        val normalColor = themeIconColor
        val selectedColor = themeSelectedIconColor

        categoryTab.setTabTextColors(normalColor, selectedColor)
        categoryTab.setSelectedTabIndicatorColor(selectedColor)

        val states = arrayOf(
            intArrayOf(android.R.attr.state_selected),
            intArrayOf(-android.R.attr.state_selected)
        )
        val colors = intArrayOf(
            selectedColor,
            normalColor
        )
        val tabColorStateList = ColorStateList(states, colors)
        categoryTab.tabIconTint = tabColorStateList

        when (currentMode) {
            SymbolMode.EMOJI -> {
                if (historyEmojiList.isNotEmpty()) {
                    categoryTab.addTab(categoryTab.newTab().setIcon(historyIcon))
                }
                emojiMap.keys.forEach { cat ->
                    categoryTab.addTab(
                        categoryTab.newTab().setIcon(
                            categoryIconRes[cat] ?: net.pakutoma.jasmine.core.R.drawable.logo_key
                        ).setContentDescription(emojiCategoryLabelRes.getValue(cat))
                    )
                }
            }

            SymbolMode.EMOTICON -> {
                if (historyEmoticonList.isNotEmpty()) {
                    categoryTab.addTab(categoryTab.newTab().setIcon(historyIcon))
                }
                val orderedKeys = EmoticonCategory.entries
                orderedKeys.forEach { category ->
                    if (emoticonMap.containsKey(category)) {
                        val tabText = when (category) {
                            EmoticonCategory.SMILE -> "笑顔"
                            EmoticonCategory.SWEAT -> "焦っている顔"
                            EmoticonCategory.SURPRISE -> "驚いている顔"
                            EmoticonCategory.SADNESS -> "泣いている顔"
                            EmoticonCategory.DISPLEASURE -> "不満げな顔"
                            EmoticonCategory.UNKNOWN -> "その他"
                        }
                        categoryTab.addTab(categoryTab.newTab().setText(tabText))
                    }
                }
            }

            SymbolMode.SYMBOL -> {
                if (historySymbolList.isNotEmpty()) {
                    categoryTab.addTab(categoryTab.newTab().setIcon(historyIcon))
                }
                val orderedKeys = SymbolCategory.entries
                orderedKeys.forEach { category ->
                    if (symbolMap.containsKey(category)) {
                        val tabText = when (category) {
                            SymbolCategory.BRACKETS_AND_QUOTES -> "括弧と引用符"
                            SymbolCategory.PUNCTUATION_AND_DIACRITICS -> "区切り文字と発音区別符号"
                            SymbolCategory.Hankaku -> "半角"
                            SymbolCategory.GENERAL -> "全般"
                            SymbolCategory.ARROWS -> "矢印"
                            SymbolCategory.MATH_AND_UNITS -> "数学と単位"
                            SymbolCategory.GEOMETRIC_SHAPES -> "図形"
                            SymbolCategory.ALPHABET_LATIN -> "ラテン文字"
                            SymbolCategory.ALPHABET_GREEK -> "ギリシャ文字"
                            SymbolCategory.ALPHABET_CYRILLIC -> "キリル文字"
                            SymbolCategory.BOX_DRAWING -> "罫線"
                            SymbolCategory.PICTOGRAPHS_AND_ICONS -> "アイコン"
                            SymbolCategory.ROMAN_NUMERALS -> "ローマ数字"
                            SymbolCategory.ENCLOSED_CHARACTERS -> "囲み文字"
                            SymbolCategory.PHONETIC_SYMBOLS -> "発音記号"
                            SymbolCategory.JAPANESE_KANA_AND_VARIANTS -> "日本語仮名・特殊文字"
                            SymbolCategory.CJK_AND_RADICALS -> "CJK・部首"
                            SymbolCategory.CONTROL_CHARACTERS -> "制御文字"
                        }
                        categoryTab.addTab(categoryTab.newTab().setText(tabText))
                    }
                }
            }
        }

        // テーマ適用フラグが立っている場合、タブ再構築後にフラットスタイルを適用
        if (isPaletteApplied) {
            applyFlatThemeToTabs(
                tabLayout = categoryTab,
                selectedColor = Color.TRANSPARENT,
                pressedColor = themeSpecialKeyPressedColor
            )
        }
    }

    private fun updateSymbolsForCategory(index: Int) {
        skinTonePopup?.dismiss()
        pagingJob?.cancel()
        lifecycleOwner?.let { owner ->
            pagingJob = owner.lifecycleScope.launch {
                symbolAdapter.submitData(PagingData.empty())
                recycler.scrollToPosition(0)

                recycler.adapter = symbolAdapter
                gridLM.spanSizeLookup = GridLayoutManager.DefaultSpanSizeLookup()
                val listForPaging = when (currentMode) {
                    SymbolMode.EMOJI -> {
                        val hasHistory = historyEmojiList.isNotEmpty()
                        if (hasHistory && index == 0) historyEmojiList
                        else {
                            val adj = index - if (hasHistory) 1 else 0
                            emojiMap.keys.elementAtOrNull(adj)
                                ?.let {
                                    emojiMap[it]?.map { e ->
                                        EmojiSkinToneSupport.withSkinTone(
                                            e.symbol,
                                            EmojiSkinToneSupport.DEFAULT_SKIN_TONE
                                        )
                                    }
                                } ?: emptyList()
                        }
                    }

                    SymbolMode.EMOTICON -> {
                        val hasHistory = historyEmoticonList.isNotEmpty()
                        if (hasHistory && index == 0) historyEmoticonList
                        else {
                            val adj = index - if (hasHistory) 1 else 0
                            val orderedKeys = EmoticonCategory.entries
                                .filter { emoticonMap.containsKey(it) }
                            orderedKeys.elementAtOrNull(adj)?.let { emoticonMap[it] }
                                ?: emptyList()
                        }
                    }

                    SymbolMode.SYMBOL -> {
                        val hasHistory = historySymbolList.isNotEmpty()
                        if (hasHistory && index == 0) historySymbolList
                        else {
                            val adj = index - if (hasHistory) 1 else 0
                            val orderedKeys = SymbolCategory.entries
                                .filter { symbolMap.containsKey(it) }
                            orderedKeys.elementAtOrNull(adj)?.let { symbolMap[it] }
                                ?: emptyList()
                        }
                    }
                }

                when (currentMode) {
                    SymbolMode.EMOTICON -> symbolAdapter.setItemMargins(10, 8, context)
                    SymbolMode.SYMBOL -> symbolAdapter.setItemMargins(14, 8, context)
                    else -> symbolAdapter.setItemMargins(4, 3, context)
                }

                symbolAdapter.showSkinToneIndicators =
                    currentMode == SymbolMode.EMOJI && !isHistoryCategorySelected()

                symbolAdapter.symbolTextSize = when (currentMode) {
                    SymbolMode.EMOJI -> {
                        if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) 36f else 30f
                    }

                    SymbolMode.EMOTICON -> 14f
                    SymbolMode.SYMBOL -> 13f
                }

                gridLM.spanCount = when (currentMode) {
                    SymbolMode.EMOJI -> 7
                    SymbolMode.EMOTICON -> 3
                    SymbolMode.SYMBOL -> 5
                }
                gridLM.orientation = RecyclerView.VERTICAL

                Pager(
                    config = PagingConfig(pageSize = 100, enablePlaceholders = false),
                    pagingSourceFactory = { SymbolPagingSource(listForPaging) }
                ).flow.collectLatest { symbolAdapter.submitData(it) }
            }
        }
    }

    private fun showSkinTonePopup(symbol: String, anchor: View) {
        val variants = EmojiSkinToneSupport.skinToneVariants(symbol)
        if (variants.isEmpty() || !anchor.isAttachedToWindow) return

        skinTonePopup?.dismiss()

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dpToPx(6), dpToPx(5), dpToPx(6), dpToPx(5))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 0f
                setColor(themeKeyBackgroundColor)
                setStroke(dpToPx(1).coerceAtLeast(1), themeBorderColor)
            }
        }

        variants.forEach { variant ->
            content.addView(
                TextView(context).apply {
                    text = variant
                    textSize =
                        if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) 30f else 26f
                    gravity = android.view.Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(themePalette.normalKeyTextColor)
                    layoutParams = LinearLayout.LayoutParams(dpToPx(44), dpToPx(44))
                    setOnClickListener {
                        skinTonePopup?.dismiss()
                        itemClickListener?.onClick(
                            ClickedSymbol(mode = SymbolMode.EMOJI, symbol = variant)
                        )
                    }
                }
            )
        }

        content.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )

        skinTonePopup = PopupWindow(
            content,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            false
        ).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dpToPx(8).toFloat()
            showAsDropDown(
                anchor,
                (anchor.width - content.measuredWidth) / 2,
                -anchor.height - content.measuredHeight
            )
        }
    }

    private fun isHistoryCategorySelected(): Boolean {
        return when (currentMode) {
            SymbolMode.EMOJI -> historyEmojiList.isNotEmpty() && categoryTab.selectedTabPosition == 0
            SymbolMode.EMOTICON -> historyEmoticonList.isNotEmpty() && categoryTab.selectedTabPosition == 0
            SymbolMode.SYMBOL -> historySymbolList.isNotEmpty() && categoryTab.selectedTabPosition == 0
        }
    }

    private fun selectPreviousCategory() {
        val i = categoryTab.selectedTabPosition
        if (i > 0) categoryTab.getTabAt(i - 1)?.select()
    }

    private fun selectNextCategory() {
        val i = categoryTab.selectedTabPosition
        val last = categoryTab.tabCount - 1
        if (i < last) categoryTab.getTabAt(i + 1)?.select()
    }

    /**
     * TenKeyと同じ色計算ロジック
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

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (changedView == this && visibility != View.VISIBLE) {
            deleteKeyRepeatController.cancel()
            deleteButton.isPressed = false
        }
    }

    override fun onDetachedFromWindow() {
        deleteKeyRepeatController.cancel()
        deleteButton.isPressed = false
        super.onDetachedFromWindow()
    }

    fun release() {
        deleteKeyRepeatController.cancel()
        deleteButton.isPressed = false
        skinTonePopup?.dismiss()
        skinTonePopup = null
        pagingJob?.cancel()
        pagingJob = null
        lifecycleOwner = null
        returnListener = null
        deleteClickListener = null
        itemClickListener = null
        itemLongClickListener = null
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private val emojiCategoryLabelRes = mapOf(
        EmojiCategory.SMILEYS_EMOTION to R.string.emoji_category_smileys_emotion,
        EmojiCategory.PEOPLE_BODY to R.string.emoji_category_people_body,
        EmojiCategory.ANIMALS_NATURE to R.string.emoji_category_animals_nature,
        EmojiCategory.FOOD_DRINK to R.string.emoji_category_food_drink,
        EmojiCategory.TRAVEL_PLACES to R.string.emoji_category_travel_places,
        EmojiCategory.ACTIVITIES to R.string.emoji_category_activities,
        EmojiCategory.OBJECTS to R.string.emoji_category_objects,
        EmojiCategory.SYMBOLS to R.string.emoji_category_symbols,
        EmojiCategory.FLAGS to R.string.emoji_category_flags,
        EmojiCategory.UNKNOWN to R.string.emoji_category_unknown,
    )

    private val categoryIconRes = mapOf(
        EmojiCategory.SMILEYS_EMOTION to net.pakutoma.jasmine.core.R.drawable.mood_24px,
        EmojiCategory.PEOPLE_BODY to net.pakutoma.jasmine.core.R.drawable.person_24dp,
        EmojiCategory.ANIMALS_NATURE to net.pakutoma.jasmine.core.R.drawable.pets_24dp,
        EmojiCategory.FOOD_DRINK to net.pakutoma.jasmine.core.R.drawable.fastfood_24dp,
        EmojiCategory.TRAVEL_PLACES to net.pakutoma.jasmine.core.R.drawable.travel_explore_24dp,
        EmojiCategory.ACTIVITIES to net.pakutoma.jasmine.core.R.drawable.celebration_24dp,
        EmojiCategory.OBJECTS to net.pakutoma.jasmine.core.R.drawable.lightbulb_24dp,
        EmojiCategory.SYMBOLS to net.pakutoma.jasmine.core.R.drawable.emoji_symbols,
        EmojiCategory.FLAGS to net.pakutoma.jasmine.core.R.drawable.flag_24dp,
        EmojiCategory.UNKNOWN to net.pakutoma.jasmine.core.R.drawable.question_mark_24dp
    )

    private val categoryOrder = compareBy<EmojiCategory> { it.ordinal }

    fun switchToSymbolMode(mode: SymbolMode, selectCategoryIndex: Int = 0) {
        currentMode = mode
        buildModeTabs()
        buildCategoryTabs()
        modeTab.getTabAt(mode.ordinal)?.select()
        categoryTab.getTabAt(selectCategoryIndex.coerceIn(0, categoryTab.tabCount - 1))?.select()
        updateSymbolsForCategory(categoryTab.selectedTabPosition)
    }

}
