package net.pakutoma.jasmine.ime_service.surface

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.core.domain.extensions.dpToPx
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalette
import net.pakutoma.jasmine.databinding.MainLayoutBinding
import net.pakutoma.jasmine.ime_service.adapters.GridSpacingItemDecoration
import net.pakutoma.jasmine.ime_service.adapters.SuggestionAdapter
import net.pakutoma.jasmine.ime_service.candidate.CandidateStripContent
import net.pakutoma.jasmine.ime_service.candidate.CandidateStripContentResolver
import net.pakutoma.jasmine.ime_service.candidate.CandidateStripInputState
import net.pakutoma.jasmine.ime_service.isCandidateStripActive

/**
 * 1 行候補ストリップおよび全画面候補展開リストの表示状態・レイアウト管理を担当するコントローラ。
 */
internal class CandidateStripController(
    private val context: Context,
    private val assertMainThread: (String) -> Unit,
) {
    private data class SuggestionLayoutKey(
        val isPortrait: Boolean,
        val columnNum: String,
    )

    var suggestionAdapter: SuggestionAdapter? = null
        private set
    var suggestionAdapterFull: SuggestionAdapter? = null
        private set

    var currentCandidates: List<Candidate> = emptyList()
    var currentFullCandidates: List<Candidate> = emptyList()
    var currentContent: CandidateStripContent = CandidateStripContent.Empty
        private set
    var incognitoVisible: Boolean = false
        private set
    private var incognitoIconDrawable: Drawable? = null
    private var lastSuggestionLayoutKey: SuggestionLayoutKey? = null
    private var mainSuggestionGridSpacingDecoration: RecyclerView.ItemDecoration? = null

    fun initializeAdapters(
        onMainListUpdated: () -> Unit,
        onMainStartAnchoredContentCommitted: () -> Unit,
    ) {
        suggestionAdapter = SuggestionAdapter().apply {
            onListUpdated = onMainListUpdated
            onStartAnchoredContentCommitted = onMainStartAnchoredContentCommitted
        }
        suggestionAdapterFull = SuggestionAdapter().apply {
            setExpandedGridMode(true)
        }
    }

    fun release() {
        suggestionAdapter?.release()
        suggestionAdapter = null
        suggestionAdapterFull = null
        lastSuggestionLayoutKey = null
        mainSuggestionGridSpacingDecoration = null
        currentCandidates = emptyList()
        currentFullCandidates = emptyList()
        currentContent = CandidateStripContent.Empty
        incognitoIconDrawable = null
        incognitoVisible = false
    }

    fun resetLayoutCache() {
        lastSuggestionLayoutKey = null
        mainSuggestionGridSpacingDecoration = null
    }

    fun setCandidateTextSize(sizeSp: Float) {
        suggestionAdapter?.setCandidateTextSize(sizeSp)
        suggestionAdapterFull?.setCandidateTextSize(sizeSp)
    }

    fun setShowDictionaryCandidateLabels(show: Boolean) {
        listOfNotNull(suggestionAdapter, suggestionAdapterFull).forEach { adapter ->
            adapter.setShowDictionaryCandidateLabels(show)
        }
    }

    fun applyPalette(palette: JasmineThemePalette) {
        listOfNotNull(suggestionAdapter, suggestionAdapterFull).forEach { adapter ->
            adapter.setCandidateTextColor(palette.candidateTextColor)
            adapter.setCandidateItemColors(
                palette.candidateItemBackgroundColor,
                palette.candidateItemPressedBackgroundColor,
            )
        }
    }

    fun updateIncognitoState(visible: Boolean, iconDrawable: Drawable?) {
        incognitoVisible = visible
        incognitoIconDrawable = iconDrawable
        suggestionAdapter?.setIncognitoIcon(iconDrawable)
        suggestionAdapterFull?.setIncognitoIcon(iconDrawable)
    }

    fun resolveContent(
        candidates: List<Candidate>,
        candidatesShown: Boolean,
        inputStringEmpty: Boolean,
        tailEmpty: Boolean,
        symbolKeyboardShown: Boolean,
    ): CandidateStripContent {
        val state = CandidateStripInputState(
            candidates = candidates,
            inputStringEmpty = inputStringEmpty,
            tailEmpty = tailEmpty,
            candidatesShown = candidatesShown,
            symbolKeyboardShown = symbolKeyboardShown,
            incognitoVisible = incognitoVisible,
        )
        return CandidateStripContentResolver.resolve(state)
    }

    fun submitCurrentContent(
        mainView: MainLayoutBinding?,
        candidatesShown: Boolean,
        inputStringEmpty: Boolean,
        tailEmpty: Boolean,
        symbolKeyboardShown: Boolean,
        isPortrait: Boolean,
        columnNum: String,
    ) {
        val effectiveCandidatesShown = isCandidateStripActive(
            candidatesShown = candidatesShown,
            inputStringEmpty = inputStringEmpty,
        )
        val content = resolveContent(
            candidates = currentCandidates,
            candidatesShown = effectiveCandidatesShown,
            inputStringEmpty = inputStringEmpty,
            tailEmpty = tailEmpty,
            symbolKeyboardShown = symbolKeyboardShown,
        )
        val fullContent = resolveContent(
            candidates = currentFullCandidates,
            candidatesShown = effectiveCandidatesShown,
            inputStringEmpty = inputStringEmpty,
            tailEmpty = tailEmpty,
            symbolKeyboardShown = symbolKeyboardShown,
        )
        currentContent = content
        mainView?.let { binding ->
            setMainSuggestionColumn(
                mainView = binding,
                isPortrait = isPortrait,
                columnNum = columnNum,
            )
        }
        suggestionAdapter?.submitContent(content)
        if (mainView?.candidatesRowView?.isVisible == true) {
            suggestionAdapterFull?.submitContent(fullContent)
        }
    }

    fun resolveExpandedCandidateList(): List<Candidate> {
        val fromAdapter = suggestionAdapter?.suggestions.orEmpty()
        if (fromAdapter.isNotEmpty()) return fromAdapter
        if (currentFullCandidates.isNotEmpty()) {
            return currentFullCandidates
        }
        return currentCandidates
    }

    fun submitExpandedCandidateList(
        mainView: MainLayoutBinding?,
        isPortrait: Boolean,
        columnNum: String,
    ): Boolean {
        val candidates = resolveExpandedCandidateList()
        if (candidates.isEmpty()) return false
        currentCandidates = candidates
        currentFullCandidates = candidates
        suggestionAdapterFull?.submitContent(CandidateStripContent.Candidates(candidates = candidates))
        mainView?.let {
            setMainSuggestionColumn(
                mainView = it,
                isPortrait = isPortrait,
                columnNum = columnNum,
            )
        }
        return true
    }

    fun updateMainCandidateStripAfterListUpdated(mainView: MainLayoutBinding?) {
        assertMainThread("updateMainCandidateStripAfterListUpdated")
        mainView?.suggestionRecyclerView?.scrollToPosition(0)
    }

    fun anchorActiveSuggestionStripStartForLeadingContent(mainView: MainLayoutBinding?) {
        assertMainThread("anchorActiveSuggestionStripStartForLeadingContent")
        mainView?.suggestionRecyclerView?.scrollToPosition(0)
    }

    fun anchorActiveSuggestionStripStartIfLeadingContentExpected(mainView: MainLayoutBinding?) {
        assertMainThread("anchorActiveSuggestionStripStartIfLeadingContentExpected")
        if (suggestionAdapter?.isStartAnchoredContentExpected() != true) return
        anchorActiveSuggestionStripStartForLeadingContent(mainView)
    }

    fun setMainSuggestionColumn(
        mainView: MainLayoutBinding,
        isPortrait: Boolean,
        columnNum: String,
    ) {
        assertMainThread("setMainSuggestionColumn")
        val recyclerView = mainView.suggestionRecyclerView
        val adapter = recyclerView.adapter ?: run {
            lastSuggestionLayoutKey = null
            return
        }

        val key = SuggestionLayoutKey(
            isPortrait = isPortrait,
            columnNum = columnNum,
        )
        if (lastSuggestionLayoutKey == key && recyclerView.layoutManager != null) {
            return
        }

        lastSuggestionLayoutKey = key

        mainSuggestionGridSpacingDecoration?.let { decoration ->
            recyclerView.removeItemDecoration(decoration)
            mainSuggestionGridSpacingDecoration = null
        }

        when (columnNum) {
            "1" -> {
                recyclerView.layoutManager =
                    LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            }

            "2", "3" -> {
                val spanCount = columnNum.toInt()
                val gridLayoutManager = GridLayoutManager(
                    context, spanCount, GridLayoutManager.HORIZONTAL, false
                )
                gridLayoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int {
                        return when (adapter.getItemViewType(position)) {
                            SuggestionAdapter.VIEW_TYPE_EMPTY -> spanCount
                            else -> 1
                        }
                    }
                }
                val spacingInPixels =
                    context.resources.getDimensionPixelSize(net.pakutoma.jasmine.core.R.dimen.grid_spacing)
                val decoration = GridSpacingItemDecoration(
                    spanCount, spacingInPixels, true
                )
                recyclerView.layoutManager = gridLayoutManager
                recyclerView.addItemDecoration(decoration)
                mainSuggestionGridSpacingDecoration = decoration
            }

            else -> {
                recyclerView.layoutManager =
                    LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            }
        }
    }

    fun applyCandidateListExpansionChrome(
        mainView: MainLayoutBinding,
        palette: JasmineThemePalette,
        expanded: Boolean,
        collapsedIcon: Boolean,
        arrowDropDownDrawable: Drawable?,
        arrowDropUpDrawable: Drawable?,
        onHideCollapseOverlay: () -> Unit,
    ) {
        val stripBg = palette.candidateStripBackgroundColor
        if (expanded) {
            mainView.suggestionViewParent.isVisible = false
            mainView.suggestionRecyclerView.isVisible = false
            mainView.suggestionVisibility.isVisible = false
            mainView.candidatesRowView.setPaddingRelative(0, 0, 0, 0)
            mainView.candidatesRowView.setBackgroundColor(stripBg)
            mainView.candidatesRowView.translationY = 0f
        } else {
            mainView.suggestionViewParent.isVisible = true
            mainView.suggestionViewParent.setBackgroundColor(stripBg)
            mainView.suggestionRecyclerView.isVisible = true
            mainView.suggestionRecyclerView.setBackgroundColor(stripBg)
            mainView.suggestionVisibility.isVisible = true
            mainView.candidatesRowView.setPaddingRelative(0, 0, 0, 0)
            mainView.candidatesRowView.translationY = 0f
            onHideCollapseOverlay()
        }
        (mainView.suggestionVisibility as? ImageView)?.apply {
            setImageDrawable(
                if (collapsedIcon) arrowDropDownDrawable else arrowDropUpDrawable
            )
            setBackgroundColor(stripBg)
            setColorFilter(palette.normalKeyTextColor)
        }
        configureCandidatesRowScrollBars(mainView.candidatesRowView, palette)
    }

    fun configureCandidatesRowScrollBars(
        candidatesRowView: RecyclerView,
        palette: JasmineThemePalette,
    ) {
        candidatesRowView.isVerticalScrollBarEnabled = true
        candidatesRowView.isHorizontalScrollBarEnabled = false
        candidatesRowView.scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
        candidatesRowView.isScrollbarFadingEnabled = false
        candidatesRowView.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val thumbColor = ColorUtils.setAlphaComponent(
                palette.normalKeyTextColor,
                0x66,
            )
            candidatesRowView.verticalScrollbarThumbDrawable =
                (ContextCompat.getDrawable(
                    context,
                    R.drawable.candidate_list_scrollbar_thumb,
                )?.mutate()?.apply {
                    setTint(thumbColor)
                }) ?: ColorDrawable(thumbColor)
            candidatesRowView.scrollBarSize = context.dpToPx(3)
        }
    }
}
