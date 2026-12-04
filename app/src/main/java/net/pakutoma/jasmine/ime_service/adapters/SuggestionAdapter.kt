package net.pakutoma.jasmine.ime_service.adapters

import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatImageButton
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.AsyncDifferConfig
import androidx.recyclerview.widget.AsyncListDiffer
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.DynamicColors
import com.google.android.material.textview.MaterialTextView
import net.pakutoma.jasmine.core.domain.extensions.isAllFullWidthNumericSymbol
import net.pakutoma.jasmine.core.domain.extensions.isAllHalfWidthNumericSymbol
import net.pakutoma.jasmine.core.domain.extensions.isDarkThemeOn
import net.pakutoma.jasmine.core.domain.extensions.setDrawableSolidColor
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_ERA
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_LEARNED_DICTIONARY
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_TIME
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_USER_DICTIONARY
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.ime_service.candidate.CandidateStripContent
import net.pakutoma.jasmine.ime_service.extensions.correctReading
import net.pakutoma.jasmine.ime_service.extensions.debugPrintCodePoints
import net.pakutoma.jasmine.ime_service.measureDebugSection
import net.pakutoma.jasmine.ime_service.traceDebugSection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import timber.log.Timber
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal class CandidateItemColorState {
    var backgroundColor: Int? = null
        private set
    var pressedBackgroundColor: Int? = null
        private set

    fun setBackgroundColor(color: Int): Boolean {
        if (backgroundColor == color) return false
        backgroundColor = color
        return true
    }

    fun setPressedBackgroundColor(color: Int): Boolean {
        if (pressedBackgroundColor == color) return false
        pressedBackgroundColor = color
        return true
    }

    fun setColors(backgroundColor: Int, pressedBackgroundColor: Int): Boolean {
        if (
            this.backgroundColor == backgroundColor &&
            this.pressedBackgroundColor == pressedBackgroundColor
        ) {
            return false
        }
        this.backgroundColor = backgroundColor
        this.pressedBackgroundColor = pressedBackgroundColor
        return true
    }
}

class SuggestionAdapter internal constructor(
    private val backgroundDiffExecutor: Executor = diffExecutor
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        const val VIEW_TYPE_EMPTY = 0
        const val VIEW_TYPE_SUGGESTION = 1

        private val diffThreadIndex = AtomicInteger(0)
        private val diffExecutor: Executor = Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "SuggestionAdapterDiff-${diffThreadIndex.incrementAndGet()}").apply {
                isDaemon = true
            }
        }
    }

    internal enum class SuggestionDisplayItemKind {
        CandidateItem,
        QuickActionsItem,
    }

    internal enum class StartAnchorRole {
        QuickActions,
    }

    internal data class QuickActionsVisibilitySignature(
        val incognitoVisible: Boolean,
    )

    internal data class StartAnchorSignature(
        val role: StartAnchorRole,
        val quickActions: QuickActionsVisibilitySignature? = null
    )

    private sealed class SuggestionDisplayItem {
        data class CandidateItem(
            val candidate: Candidate,
            val candidateIndex: Int,
        ) : SuggestionDisplayItem()

        data class QuickActionsItem(
            val state: QuickActionsState,
        ) : SuggestionDisplayItem()
    }

    private data class QuickActionsState(
        val incognitoIconDrawable: android.graphics.drawable.Drawable?,
    ) {
        val hasVisibleAction: Boolean
            get() = incognitoIconDrawable != null
    }

    // Listeners for clicks
    private var onItemClickListener: ((Candidate, Int) -> Unit)? = null
    private var onItemLongClickListener: ((Candidate, Int) -> Unit)? = null
    private var onShowSoftKeyboardClick: (() -> Unit)? = null

    private val adapterScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    var onListUpdated: (() -> Unit)? = null
    var onStartAnchoredContentCommitted: (() -> Unit)? = null

    private var showCustomTab: Boolean = true

    private var incognitoIconDrawable: android.graphics.drawable.Drawable? = null

    private var candidateTextSize: Float = 14f
    private var candidateTextColor: Int? = null
    private var showDictionaryCandidateLabels: Boolean = false
    private var isExpandedGridMode: Boolean = false
    private val candidateItemColorState = CandidateItemColorState()

    fun setExpandedGridMode(enabled: Boolean) {
        if (isExpandedGridMode == enabled) return
        isExpandedGridMode = enabled
        notifyItemRangeChanged(0, itemCount)
    }

    private var candidateEmptyDrawableColor: Int? = null
    private var candidateEmptyDrawableTextColor: Int? = null
    private var released: Boolean = false
    private var displayGeneration: Int = 0
    private var committedStartAnchorSignature: StartAnchorSignature? = null
    private var currentContent: CandidateStripContent = CandidateStripContent.Empty
    private var lastSubmittedDisplayItems: List<SuggestionDisplayItem> = emptyList()

    fun setOnItemClickListener(onItemClick: (Candidate, Int) -> Unit) {
        this.onItemClickListener = onItemClick
    }

    fun setOnItemLongClickListener(onItemLongClick: (Candidate, Int) -> Unit) {
        this.onItemLongClickListener = onItemLongClick
    }

    fun setOnPhysicalKeyboardListener(listener: () -> Unit) {
        this.onShowSoftKeyboardClick = listener
    }

    fun release() {
        released = true
        onItemClickListener = null
        onItemLongClickListener = null
        onShowSoftKeyboardClick = null
        onListUpdated = null
        onStartAnchoredContentCommitted = null
        incognitoIconDrawable = null
        adapterScope.cancel()
    }

    /**
     * ★新しい関数: シークレットモードのアイコンを設定します。
     * Drawableがnullでなければアイコンを表示し、nullなら非表示にします。
     */
    fun setIncognitoIcon(drawable: android.graphics.drawable.Drawable?) {
        if (incognitoIconDrawable === drawable) return
        this.incognitoIconDrawable = drawable
        rebuildDisplayItems()
    }

    fun updateCustomTabVisibility(visibility: Boolean) {
        if (showCustomTab == visibility) return
        showCustomTab = visibility
        rebuildDisplayItems()
    }

    private var candidateSuggestions: List<Candidate> = emptyList()
    private val displayItemCallback = object : DiffUtil.ItemCallback<SuggestionDisplayItem>() {
        override fun areItemsTheSame(
            oldItem: SuggestionDisplayItem,
            newItem: SuggestionDisplayItem
        ): Boolean {
            return when {
                oldItem is SuggestionDisplayItem.CandidateItem &&
                        newItem is SuggestionDisplayItem.CandidateItem ->
                    // Candidate rows are positional slots. The RecyclerView has no move
                    // animation, and onBindViewHolder installs the current candidate click
                    // listener, so a changed candidate at the same slot is a content change.
                    // Treating its text/type as identity made every keystroke look like a set
                    // of removals and insertions to DiffUtil.
                    oldItem.candidateIndex == newItem.candidateIndex

                oldItem is SuggestionDisplayItem.QuickActionsItem &&
                        newItem is SuggestionDisplayItem.QuickActionsItem -> true

                else -> false
            }
        }

        override fun areContentsTheSame(
            oldItem: SuggestionDisplayItem,
            newItem: SuggestionDisplayItem
        ): Boolean = oldItem == newItem
    }

    private val displayListUpdateCallback = object : ListUpdateCallback {
        override fun onInserted(position: Int, count: Int) {
            if (!released) notifyItemRangeInserted(position, count)
        }

        override fun onRemoved(position: Int, count: Int) {
            if (!released) notifyItemRangeRemoved(position, count)
        }

        override fun onMoved(fromPosition: Int, toPosition: Int) {
            if (!released) notifyItemMoved(fromPosition, toPosition)
        }

        override fun onChanged(position: Int, count: Int, payload: Any?) {
            if (!released) notifyItemRangeChanged(position, count, payload)
        }
    }

    private val differ = AsyncListDiffer(
        displayListUpdateCallback,
        AsyncDifferConfig.Builder(displayItemCallback)
            .setBackgroundThreadExecutor { command ->
                backgroundDiffExecutor.execute {
                    measureDebugSection("SuggestionAdapter.DiffUtil.calculateDiff") {
                        command.run()
                    }
                }
            }
            .build()
    )

    private val displayItems: List<SuggestionDisplayItem>
        get() = differ.currentList

    var suggestions: List<Candidate>
        get() = candidateSuggestions
        set(value) {
            traceDebugSection("SuggestionAdapter.suggestions.set") {
                if (candidateSuggestions == value) return

                submitContent(
                    if (value.isEmpty()) {
                        CandidateStripContent.Empty
                    } else {
                        CandidateStripContent.Candidates(
                            candidates = value
                        )
                    },
                    onCommitted = {
                        onListUpdated?.invoke()
                    }
                )
            }
        }

    private var highlightedPosition: Int = RecyclerView.NO_POSITION

    init {
        val initialItems = buildDisplayItems()
        lastSubmittedDisplayItems = initialItems
        differ.submitList(initialItems)
    }

    fun submitContent(content: CandidateStripContent) {
        val nextCandidates = content.candidatesForClicks()
        submitContent(
            content = content,
            onCommitted = if (candidateSuggestions != nextCandidates) {
                { onListUpdated?.invoke() }
            } else {
                null
            }
        )
    }

    private fun submitContent(
        content: CandidateStripContent,
        onCommitted: (() -> Unit)?,
    ) {
        traceDebugSection("SuggestionAdapter.submitContent") {
            if (currentContent == content) return
            currentContent = content
            candidateSuggestions = content.candidatesForClicks()
            rebuildDisplayItems(onCommitted)
        }
    }

    private fun rebuildDisplayItems(onCommitted: (() -> Unit)? = null) {
        if (released) return

        measureDebugSection("SuggestionAdapter.rebuildDisplayItems") {
            val newItems = buildDisplayItems()
            // differ.currentList is the last committed list, not necessarily the latest submitted
            // list. Comparing against it can drop A in a rapid A -> B -> A transition while the
            // diff for B is still pending, allowing the stale B result to become visible.
            if (lastSubmittedDisplayItems == newItems) return@measureDebugSection
            lastSubmittedDisplayItems = newItems

            val newStartAnchorSignature = startAnchorSignatureFor(newItems)
            val generation = ++displayGeneration
            differ.submitList(newItems) {
                if (released || generation != displayGeneration) return@submitList
                val previousStartAnchorSignature = committedStartAnchorSignature
                committedStartAnchorSignature = newStartAnchorSignature
                onCommitted?.invoke()
                if (released || generation != displayGeneration) return@submitList
                if (
                    newStartAnchorSignature != null &&
                    previousStartAnchorSignature != newStartAnchorSignature
                ) {
                    onStartAnchoredContentCommitted?.invoke()
                }
            }
        }
    }

    private fun buildDisplayItems(): List<SuggestionDisplayItem> {
        return when (val content = currentContent) {
            is CandidateStripContent.Candidates -> buildCandidateItems(content)
            is CandidateStripContent.EmptyState -> buildEmptyStateItems(content)
            CandidateStripContent.Empty -> emptyList()
        }
    }

    private fun buildCandidateItems(
        content: CandidateStripContent.Candidates
    ): List<SuggestionDisplayItem> =
        buildList {
            content.candidates.forEachIndexed { index, candidate ->
                add(SuggestionDisplayItem.CandidateItem(candidate, index))
            }
        }

    private fun buildEmptyStateItems(
        content: CandidateStripContent.EmptyState
    ): List<SuggestionDisplayItem> =
        buildList {
            val quickActionsState = QuickActionsState(
                incognitoIconDrawable = incognitoIconDrawable.takeIf {
                    content.quickActions.incognitoVisible
                }
            )
            if (content.quickActions.hasAnyAction) {
                add(SuggestionDisplayItem.QuickActionsItem(quickActionsState))
            }
        }

    private fun CandidateStripContent.candidatesForClicks(): List<Candidate> {
        return when (this) {
            is CandidateStripContent.Candidates -> candidates
            else -> emptyList()
        }
    }

    internal fun buildDisplayItemKindsForTesting(): List<SuggestionDisplayItemKind> {
        return buildDisplayItems().map { it.kind() }
    }

    internal fun buildClickCandidatesForTesting(): List<Candidate> {
        return currentContent.candidatesForClicks()
    }

    internal fun buildStartAnchorSignatureForTesting(): StartAnchorSignature? {
        return startAnchorSignatureFor(buildDisplayItems())
    }

    internal fun isStartAnchoredContentExpected(): Boolean {
        return startAnchorSignatureFor(buildDisplayItems()) != null
    }

    private fun SuggestionDisplayItem.kind(): SuggestionDisplayItemKind =
        when (this) {
            is SuggestionDisplayItem.CandidateItem ->
                SuggestionDisplayItemKind.CandidateItem

            is SuggestionDisplayItem.QuickActionsItem ->
                SuggestionDisplayItemKind.QuickActionsItem
        }

    private fun startAnchorSignatureFor(items: List<SuggestionDisplayItem>): StartAnchorSignature? {
        return when (val first = items.firstOrNull()) {
            is SuggestionDisplayItem.QuickActionsItem ->
                StartAnchorSignature(
                    role = StartAnchorRole.QuickActions,
                    quickActions = QuickActionsVisibilitySignature(
                        incognitoVisible = first.state.incognitoIconDrawable != null,
                    )
                )

            else -> null
        }
    }

    inner class SuggestionViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val text: MaterialTextView = itemView.findViewById(R.id.suggestion_item_text_view)
        val typeText: MaterialTextView = itemView.findViewById(R.id.suggestion_item_type_text_view)
    }

    inner class QuickActionsViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val incognitoIcon: AppCompatImageButton? = itemView.findViewById(R.id.incognito_icon)
    }

    override fun getItemViewType(position: Int): Int {
        return viewTypeFor(displayItems[position])
    }

    private fun viewTypeFor(item: SuggestionDisplayItem): Int {
        return when (item) {
            is SuggestionDisplayItem.CandidateItem -> VIEW_TYPE_SUGGESTION
            is SuggestionDisplayItem.QuickActionsItem -> VIEW_TYPE_EMPTY
        }
    }

    override fun getItemCount(): Int {
        return displayItems.size
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val isDynamicColorEnable = DynamicColors.isDynamicColorAvailable()
        return when (viewType) {
            VIEW_TYPE_EMPTY -> {
                val emptyView = LayoutInflater.from(parent.context)
                    .inflate(R.layout.suggestion_quick_actions_item, parent, false)
                QuickActionsViewHolder(emptyView)
            }

            VIEW_TYPE_SUGGESTION -> {
                val itemView = LayoutInflater.from(parent.context)
                    .inflate(R.layout.suggestion_item, parent, false)
                itemView.setBackgroundResource(
                    if (isDynamicColorEnable) net.pakutoma.jasmine.core.R.drawable.recyclerview_item_bg_material else net.pakutoma.jasmine.core.R.drawable.recyclerview_item_bg
                )
                SuggestionViewHolder(itemView)
            }

            else -> throw IllegalArgumentException("Unknown view type: $viewType")
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = displayItems.getOrNull(position) ?: return
        when (getItemViewType(position)) {
            VIEW_TYPE_EMPTY -> onBindQuickActionsViewHolder(
                holder as QuickActionsViewHolder,
                (item as SuggestionDisplayItem.QuickActionsItem).state,
            )

            VIEW_TYPE_SUGGESTION -> {
                val suggestionHolder = holder as SuggestionViewHolder
                when (item) {
                    is SuggestionDisplayItem.CandidateItem -> onBindSuggestionViewHolder(
                        suggestionHolder,
                        item,
                    )

                    else -> Unit
                }
            }
        }
    }

    private fun onBindQuickActionsViewHolder(
        holder: QuickActionsViewHolder,
        state: QuickActionsState
    ) {
        holder.apply {
            incognitoIcon?.apply {
                if (state.incognitoIconDrawable != null) {
                    visibility = View.VISIBLE
                    setImageDrawable(state.incognitoIconDrawable)
                } else {
                    visibility = View.GONE
                }
            }
        }
    }

    fun setCandidateTextSize(size: Float) {
        if (candidateTextSize == size) return
        candidateTextSize = size
        notifyItemRangeChanged(0, itemCount)
    }

    fun setShowDictionaryCandidateLabels(enabled: Boolean) {
        if (showDictionaryCandidateLabels == enabled) return
        showDictionaryCandidateLabels = enabled
        notifyItemRangeChanged(0, itemCount)
    }

    fun setCandidateTextColor(color: Int) {
        if (candidateTextColor == color) return
        candidateTextColor = color
        // 全アイテムを更新して色を反映させる
        notifyItemRangeChanged(0, itemCount)
    }

    fun setCandidateItemBackgroundColor(color: Int) {
        if (!candidateItemColorState.setBackgroundColor(color)) return
        notifyItemRangeChanged(0, itemCount)
    }

    fun setCandidateItemPressedBackgroundColor(color: Int) {
        if (!candidateItemColorState.setPressedBackgroundColor(color)) return
        notifyItemRangeChanged(0, itemCount)
    }

    fun setCandidateItemColors(backgroundColor: Int, pressedColor: Int) {
        if (!candidateItemColorState.setColors(backgroundColor, pressedColor)) return
        notifyItemRangeChanged(0, itemCount)
    }

    fun setCandidateEmptyDrawableColor(color: Int) {
        if (candidateEmptyDrawableColor == color) return
        candidateEmptyDrawableColor = color
        // 全アイテムを更新して色を反映させる
        notifyItemRangeChanged(0, itemCount)
    }

    fun setCandidateEmptyDrawableTextColor(color: Int) {
        if (candidateEmptyDrawableTextColor == color) return
        candidateEmptyDrawableTextColor = color
        // 全アイテムを更新して色を反映させる
        notifyItemRangeChanged(0, itemCount)
    }

    fun setCandidateEmptyPopupColors(backgroundColor: Int, textColor: Int) {
        if (
            candidateEmptyDrawableColor == backgroundColor &&
            candidateEmptyDrawableTextColor == textColor
        ) {
            return
        }
        candidateEmptyDrawableColor = backgroundColor
        candidateEmptyDrawableTextColor = textColor
        notifyItemRangeChanged(0, itemCount)
    }

    fun clearCandidateEmptyPopupColors() {
        if (candidateEmptyDrawableColor == null && candidateEmptyDrawableTextColor == null) return
        candidateEmptyDrawableColor = null
        candidateEmptyDrawableTextColor = null
        notifyItemRangeChanged(0, itemCount)
    }

    private fun onBindSuggestionViewHolder(
        holder: SuggestionViewHolder,
        item: SuggestionDisplayItem.CandidateItem,
    ) {
        applyCandidateItemBackground(holder.itemView)
        val suggestion = item.candidate
        val position = item.candidateIndex
        val paddingLength = when {
            position == 0 -> 2
            suggestion.string.length == 1 -> 2
            suggestion.string.length == 2 -> 2
            else -> 2
        }
        val readingCorrectionString =
            if (suggestion.type == (15).toByte()) suggestion.string.correctReading() else Pair(
                "", ""
            )
        holder.text.text = if (suggestion.type == (15).toByte()) {
            readingCorrectionString.first.padStart(readingCorrectionString.first.length + paddingLength)
                .plus(" ".repeat(paddingLength))
        } else {
            suggestion.string.padStart(suggestion.string.length + paddingLength)
                .plus(" ".repeat(paddingLength))
        }

        holder.text.textSize = candidateTextSize

        candidateTextColor?.let { color ->
            holder.text.setTextColor(color)
            // 必要であれば typeText（[半]などの補足テキスト）にも同じ色、またはその色の薄い版などを適用
            holder.typeText.setTextColor(color)
        }

        val resolvedTypeText: CharSequence = when (suggestion.type) {
            (1).toByte() -> ""
            /** 予測 **/
            (9).toByte() -> ""
            (5).toByte() -> "[部]"
            (7).toByte() -> ""
            /** 最長 **/
            (10).toByte() -> ""
            /** 絵文字 **/
            (11).toByte() -> ""
            /** 顔文字 **/
            (12).toByte() -> ""
            /** 記号 **/
            (13).toByte() -> {
                when {
                    suggestion.string.isAllHalfWidthNumericSymbol() -> "[半]"
                    suggestion.string.isAllFullWidthNumericSymbol() -> "[全]"
                    else -> ""
                }
            }
            /** 日付 **/
            (14).toByte() -> "[日付]"
            /** 修正 **/
            (15).toByte() -> {
                val spannable = SpannableString("[読] ${readingCorrectionString.second}")
                spannable.setSpan(
                    RelativeSizeSpan(1.25f), 4, spannable.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                spannable
            }
            /** ことわざ **/
            (16).toByte() -> ""
            /** 数 漢字混じり **/
            (17).toByte() -> ""
            /** 数 カンマあり**/
            (18).toByte() -> ""
            /** 数 **/
            (19).toByte() -> ""
            /** 学習 **/
            (20).toByte() -> ""
            /** 記号 **/
            (21).toByte() -> when {
                suggestion.string.isAllHalfWidthNumericSymbol() -> "[半]"
                suggestion.string.isAllFullWidthNumericSymbol() -> "[全]"
                else -> ""
            }
            /** 全角数字 **/
            (22).toByte() -> "[全]"
            /** Sudachi **/
            (25).toByte() -> ""
            /** NEologd **/
            (26).toByte() -> ""
            CANDIDATE_TYPE_USER_DICTIONARY ->
                if (showDictionaryCandidateLabels) "[ユーザー]" else ""
            /** 英語 **/
            (29).toByte() -> ""
            /** 全角 **/
            (30).toByte() -> "[全]"
            CANDIDATE_TYPE_TIME -> ""
            CANDIDATE_TYPE_ERA -> ""
            /** 半角 **/
            (31).toByte() -> "[半]"
            /** 漢数字 **/
            (32).toByte() -> ""
            CANDIDATE_TYPE_LEARNED_DICTIONARY ->
                if (showDictionaryCandidateLabels) "[学習]" else ""
            /** Typo Correction QWERTY **/
            (35).toByte() -> "[修正]"

            (36).toByte() -> ""
            (38).toByte() -> ""
            (39).toByte() -> ""
            else -> ""
        }
        holder.typeText.text = resolvedTypeText
        holder.typeText.isVisible = resolvedTypeText.isNotBlank()

        val density = holder.itemView.resources.displayMetrics.density
        if (isExpandedGridMode) {
            val hPad = (12 * density).toInt()
            holder.itemView.setPadding(hPad, 0, hPad, 0)
            holder.itemView.minimumWidth = (68 * density).toInt()
            (holder.itemView.layoutParams as? com.google.android.flexbox.FlexboxLayoutManager.LayoutParams)?.let { lp ->
                if (lp.flexGrow != 1f) {
                    lp.flexGrow = 1f
                    holder.itemView.layoutParams = lp
                }
            }
        } else {
            val hPad = (5 * density).toInt()
            holder.itemView.setPadding(hPad, 0, hPad, 0)
            holder.itemView.minimumWidth = 0
            (holder.itemView.layoutParams as? com.google.android.flexbox.FlexboxLayoutManager.LayoutParams)?.let { lp ->
                if (lp.flexGrow != 0f) {
                    lp.flexGrow = 0f
                    holder.itemView.layoutParams = lp
                }
            }
        }
        holder.itemView.isPressed = position == highlightedPosition
        holder.itemView.setOnClickListener {
            onItemClickListener?.invoke(suggestion, position)
        }
        holder.itemView.setOnLongClickListener {
            onItemLongClickListener?.invoke(suggestion, position)
            true
        }
    }

    private fun applyCandidateItemBackground(itemView: View) {
        val backgroundColor = candidateItemColorState.backgroundColor
        val pressedColor = candidateItemColorState.pressedBackgroundColor
        if (backgroundColor == null && pressedColor == null) {
            itemView.setBackgroundResource(defaultCandidateItemBackgroundRes())
            return
        }

        itemView.background = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                createCandidateItemDrawable(
                    pressedColor ?: ContextCompat.getColor(
                        itemView.context,
                        net.pakutoma.jasmine.core.R.color.qwety_key_bg_color
                    )
                )
            )
            addState(
                intArrayOf(),
                createCandidateItemDrawable(backgroundColor ?: Color.TRANSPARENT)
            )
        }
    }

    private fun defaultCandidateItemBackgroundRes(): Int {
        return if (DynamicColors.isDynamicColorAvailable()) {
            net.pakutoma.jasmine.core.R.drawable.recyclerview_item_bg_material
        } else {
            net.pakutoma.jasmine.core.R.drawable.recyclerview_item_bg
        }
    }

    private fun createCandidateItemDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = 0f
        }
    }

    fun updateHighlightPosition(newPosition: Int) {
        val previous = highlightedPosition
        highlightedPosition = newPosition
        if (previous != RecyclerView.NO_POSITION) {
            notifyCandidateDisplayItemChanged(previous)
        }
        if (highlightedPosition != RecyclerView.NO_POSITION) {
            notifyCandidateDisplayItemChanged(highlightedPosition)
        }
    }

    private fun notifyCandidateDisplayItemChanged(candidateIndex: Int) {
        val displayIndex = displayItems.indexOfFirst { item ->
            when (item) {
                is SuggestionDisplayItem.CandidateItem -> item.candidateIndex == candidateIndex
                else -> false
            }
        }
        if (displayIndex != -1) {
            notifyItemChanged(displayIndex)
        }
    }


}
