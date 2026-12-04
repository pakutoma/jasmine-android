package net.pakutoma.jasmine.ime_service.surface

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import net.pakutoma.jasmine.core.domain.extensions.dpToPx
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalette
import net.pakutoma.jasmine.databinding.MainLayoutBinding
import net.pakutoma.jasmine.ime_service.resolveCandidateStripHeightDp
import net.pakutoma.jasmine.ime_service.resolveKeyboardWindowHeightPx

/**
 * キーボード表示領域の面切替・固定高さレイアウト・統一テーマ適用を担当するコントローラ。
 */
internal class KeyboardSurfaceController(
    private val context: Context,
    private val onCollapseExpandedCandidates: () -> Unit,
) {
    private var lastLayoutRootView: View? = null
    private var lastLayoutOrientation: Int? = null
    private var expandedCollapseOverlayButton: ImageView? = null

    fun invalidateLayoutCache() {
        lastLayoutRootView = null
        lastLayoutOrientation = null
    }

    fun resetForNewView() {
        expandedCollapseOverlayButton = null
        invalidateLayoutCache()
    }

    fun release() {
        expandedCollapseOverlayButton = null
        invalidateLayoutCache()
    }

    fun hideAllKeyboards(mainView: MainLayoutBinding) {
        mainView.keyboardView.isVisible = false
        mainView.numberSymbolPanel.isVisible = false
        mainView.keyboardSymbolView.isVisible = false
        mainView.candidatesRowView.isVisible = false
    }

    fun applyContainerBackgrounds(
        mainView: MainLayoutBinding,
        palette: JasmineThemePalette,
    ) {
        val stripBg = palette.candidateStripBackgroundColor
        mainView.root.setBackgroundColor(stripBg)
        mainView.suggestionViewParent.setBackgroundColor(stripBg)
        mainView.suggestionRecyclerView.setBackgroundColor(stripBg)
        mainView.candidatesRowView.setBackgroundColor(stripBg)
        mainView.suggestionVisibility.setBackgroundColor(stripBg)
        mainView.suggestionVisibility.setColorFilter(palette.normalKeyTextColor)
    }

    fun applyPalette(
        mainView: MainLayoutBinding,
        palette: JasmineThemePalette,
    ) {
        applyContainerBackgrounds(mainView, palette)
        mainView.keyboardView.applyPalette(palette)
        mainView.numberSymbolPanel.applyPalette(palette)
        mainView.keyboardSymbolView.applyPalette(palette)
    }

    fun applySymbolPalette(
        mainView: MainLayoutBinding,
        palette: JasmineThemePalette,
    ) {
        mainView.keyboardSymbolView.applyPalette(palette)
    }

    fun applyNormalKeyboardChrome(
        mainView: MainLayoutBinding,
        palette: JasmineThemePalette,
    ) {
        applyContainerBackgrounds(mainView, palette)
        mainView.root.outlineProvider = ViewOutlineProvider.BACKGROUND
        mainView.root.clipToOutline = false
    }

    fun prepareNormalRootForPhysicalKeyboard(mainView: MainLayoutBinding) {
        mainView.root.background = null
        mainView.suggestionViewParent.background = null
        mainView.suggestionRecyclerView.background = null
        mainView.candidatesRowView.background = null
        mainView.suggestionVisibility.background = null
        mainView.root.outlineProvider = ViewOutlineProvider.BACKGROUND
        mainView.root.clipToOutline = false
        mainView.root.isVisible = true
        mainView.root.alpha = 0f
    }

    fun hideExpandedCollapseOverlay() {
        expandedCollapseOverlayButton?.isVisible = false
    }

    /**
     * 本体 220dp + 候補バー固定高さで IME ウィンドウ高さを一定に保ちながらレイアウトを更新する。
     */
    fun updateKeyboardLayout(
        mainView: MainLayoutBinding,
        palette: JasmineThemePalette,
        isSymbol: Boolean,
        candidateListExpanded: Boolean,
        candidateHeightDp: Int,
        systemBottomInsetPx: Int,
        orientation: Int,
        arrowDropUpDrawable: Drawable?,
    ) {
        val density = context.resources.displayMetrics.density
        val forceFullLayout =
            lastLayoutRootView !== mainView.root ||
                lastLayoutOrientation != orientation

        val heightPx = (KEYBOARD_BODY_HEIGHT_DP * density).toInt()
        val candidateStripHeightDp = resolveCandidateStripHeightDp(
            candidateHeightDp = candidateHeightDp,
        )
        val candidateStripAreaHeightPx = context.dpToPx(candidateStripHeightDp)
        val hideOneLineStrip = candidateListExpanded || isSymbol

        val suggestionParentHeightPx =
            if (hideOneLineStrip) 0 else candidateStripAreaHeightPx
        (mainView.suggestionViewParent.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
            if (params.height != suggestionParentHeightPx) {
                params.height = suggestionParentHeightPx
                mainView.suggestionViewParent.layoutParams = params
            }
        }
        mainView.suggestionViewParent.isVisible = !hideOneLineStrip && suggestionParentHeightPx > 0
        val targetRecyclerHeight = if (!hideOneLineStrip && candidateStripAreaHeightPx > 0) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            0
        }
        if (mainView.suggestionRecyclerView.layoutParams.height != targetRecyclerHeight) {
            mainView.suggestionRecyclerView.layoutParams =
                mainView.suggestionRecyclerView.layoutParams.apply {
                    height = targetRecyclerHeight
                }
        }
        if (!hideOneLineStrip) {
            val stripBg = palette.candidateStripBackgroundColor
            mainView.suggestionViewParent.setBackgroundColor(stripBg)
            mainView.suggestionRecyclerView.setBackgroundColor(stripBg)
        }

        val contentKeyboardHeight = heightPx + candidateStripAreaHeightPx
        val finalKeyboardHeight = resolveKeyboardWindowHeightPx(
            contentHeightPx = contentKeyboardHeight,
            systemBottomInsetPx = systemBottomInsetPx,
        )
        val gravity = Gravity.BOTTOM or Gravity.END

        applyKeyboardLayoutParameters(
            mainView = mainView,
            palette = palette,
            heightPx = heightPx,
            candidateStripHeightPx = candidateStripAreaHeightPx,
            candidateListExpanded = candidateListExpanded,
            finalKeyboardHeight = finalKeyboardHeight,
            gravity = gravity,
            systemBottomInsetPx = systemBottomInsetPx,
            forceLayout = forceFullLayout,
            arrowDropUpDrawable = arrowDropUpDrawable,
        )

        (mainView.suggestionVisibility.layoutParams as? ConstraintLayout.LayoutParams)?.let { params ->
            if (params.bottomToBottom != ConstraintLayout.LayoutParams.PARENT_ID || params.topMargin != 0) {
                params.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                params.topMargin = 0
                mainView.suggestionVisibility.layoutParams = params
            }
        }

        lastLayoutRootView = mainView.root
        lastLayoutOrientation = orientation
    }

    private fun applyKeyboardLayoutParameters(
        mainView: MainLayoutBinding,
        palette: JasmineThemePalette,
        heightPx: Int,
        candidateStripHeightPx: Int,
        candidateListExpanded: Boolean,
        finalKeyboardHeight: Int,
        gravity: Int,
        systemBottomInsetPx: Int,
        forceLayout: Boolean,
        arrowDropUpDrawable: Drawable?,
    ) {
        val fullSurfaceHeightPx = heightPx + candidateStripHeightPx

        listOf(
            mainView.suggestionViewParent,
            mainView.keyboardView,
            mainView.numberSymbolPanel,
            mainView.keyboardSymbolView,
            mainView.candidatesRowView,
        ).forEach { view ->
            (view.layoutParams as? FrameLayout.LayoutParams)?.let { params ->
                var changed = false
                when (view) {
                    mainView.suggestionViewParent -> {
                        if (forceLayout || params.bottomMargin != heightPx) {
                            params.bottomMargin = heightPx
                            changed = true
                        }
                    }

                    mainView.candidatesRowView,
                    mainView.keyboardSymbolView -> {
                        if (forceLayout || params.height != fullSurfaceHeightPx) {
                            params.height = fullSurfaceHeightPx
                            changed = true
                        }
                    }

                    else -> {
                        if (forceLayout || params.height != heightPx) {
                            params.height = heightPx
                            changed = true
                        }
                    }
                }
                if (forceLayout || params.gravity != gravity) {
                    params.gravity = gravity
                    changed = true
                }
                if (changed) {
                    view.layoutParams = params
                }
            }
        }

        updateExpandedCollapseOverlay(
            mainView = mainView,
            palette = palette,
            expanded = candidateListExpanded,
            expandedListHeightPx = fullSurfaceHeightPx,
            candidateStripHeightPx = candidateStripHeightPx,
            arrowDropUpDrawable = arrowDropUpDrawable,
        )

        val rootParams = (mainView.root.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, finalKeyboardHeight)
        var rootChanged = mainView.root.layoutParams !== rootParams
        if (forceLayout || rootParams.height != finalKeyboardHeight) {
            rootParams.height = finalKeyboardHeight
            rootChanged = true
        }
        if (forceLayout || rootParams.width != ViewGroup.LayoutParams.MATCH_PARENT) {
            rootParams.width = ViewGroup.LayoutParams.MATCH_PARENT
            rootChanged = true
        }
        if (forceLayout || rootParams.bottomMargin != 0) {
            rootParams.bottomMargin = 0
            rootChanged = true
        }
        if (forceLayout || rootParams.leftMargin != 0) {
            rootParams.leftMargin = 0
            rootChanged = true
        }
        if (forceLayout || rootParams.rightMargin != 0) {
            rootParams.rightMargin = 0
            rootChanged = true
        }
        if (forceLayout || rootParams.gravity != gravity) {
            rootParams.gravity = gravity
            rootChanged = true
        }
        if (rootChanged) {
            mainView.root.layoutParams = rootParams
        }

        if (
            mainView.root.paddingLeft != 0 ||
            mainView.root.paddingTop != 0 ||
            mainView.root.paddingRight != 0 ||
            mainView.root.paddingBottom != systemBottomInsetPx
        ) {
            mainView.root.setPadding(0, 0, 0, systemBottomInsetPx)
        }
    }

    private fun updateExpandedCollapseOverlay(
        mainView: MainLayoutBinding,
        palette: JasmineThemePalette,
        expanded: Boolean,
        expandedListHeightPx: Int,
        candidateStripHeightPx: Int,
        arrowDropUpDrawable: Drawable?,
    ) {
        val buttonWidthPx = context.dpToPx(EXPANDED_COLLAPSE_BUTTON_WIDTH_DP)
        val buttonHeightPx = if (candidateStripHeightPx > 0) candidateStripHeightPx else buttonWidthPx
        val button = expandedCollapseOverlayButton ?: ImageView(mainView.root.context).also { created ->
            created.setImageDrawable(arrowDropUpDrawable)
            created.scaleType = ImageView.ScaleType.CENTER
            created.setOnClickListener {
                onCollapseExpandedCandidates()
            }
            mainView.root.addView(
                created,
                FrameLayout.LayoutParams(buttonWidthPx, buttonHeightPx),
            )
            expandedCollapseOverlayButton = created
        }
        button.setBackgroundColor(Color.TRANSPARENT)
        button.setColorFilter(palette.normalKeyTextColor)
        if (!expanded || expandedListHeightPx <= 0) {
            button.isVisible = false
            return
        }
        val params = (button.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(buttonWidthPx, buttonHeightPx)
        params.width = buttonWidthPx
        params.height = buttonHeightPx
        params.gravity = Gravity.BOTTOM or Gravity.END
        params.bottomMargin = (expandedListHeightPx - buttonHeightPx).coerceAtLeast(0)
        params.marginEnd = 0
        button.layoutParams = params
        button.setImageDrawable(arrowDropUpDrawable)
        button.isVisible = true
        button.bringToFront()
    }

    companion object {
        const val KEYBOARD_BODY_HEIGHT_DP = 220
        private const val EXPANDED_COLLAPSE_BUTTON_WIDTH_DP = 42
    }
}
