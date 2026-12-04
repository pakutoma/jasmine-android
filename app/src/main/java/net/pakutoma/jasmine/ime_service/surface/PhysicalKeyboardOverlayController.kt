package net.pakutoma.jasmine.ime_service.surface

import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.PopupWindow
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.ime_service.adapters.FloatingCandidateListAdapter
import net.pakutoma.jasmine.ime_service.floating_view.BubbleTextView
import net.pakutoma.jasmine.ime_service.floating_view.FloatingDockListener
import net.pakutoma.jasmine.ime_service.floating_view.FloatingDockView
import timber.log.Timber

/**
 * 物理キーボード接続時のフローティング候補・ドック・モード切替バブルのライフサイクルを管理するコントローラ。
 */
internal class PhysicalKeyboardOverlayController(
    pageSize: Int,
) {
    val listAdapter: FloatingCandidateListAdapter = FloatingCandidateListAdapter(
        pageSize = pageSize,
    )

    private var floatingCandidateWindow: PopupWindow? = null
    private var floatingDockWindow: PopupWindow? = null
    private var floatingModeSwitchWindow: PopupWindow? = null

    private var floatingDockView: FloatingDockView? = null
    private var floatingModeSwitchView: BubbleTextView? = null

    fun initViews(
        themedContext: Context,
        onDockClick: () -> Unit,
        onIconClick: () -> Unit,
    ) {
        floatingDockView = FloatingDockView(themedContext).apply {
            setText("あ")
            setOnFloatingDockListener(object : FloatingDockListener {
                override fun onDockClick() {
                    onDockClick()
                }

                override fun onIconClick() {
                    onIconClick()
                }
            })
        }
        floatingModeSwitchView = BubbleTextView(themedContext).apply {
            text = "あ"
        }
    }

    fun setDockText(text: String) {
        floatingDockView?.setText(text)
    }

    fun isCandidateWindowCreated(): Boolean = floatingCandidateWindow != null

    fun ensurePopupWindows(
        layoutInflater: LayoutInflater,
        context: Context,
    ) {
        if (floatingCandidateWindow == null) {
            val popupContentView = layoutInflater.inflate(R.layout.floating_candidate_layout, null)
            val recyclerView =
                popupContentView.findViewById<RecyclerView>(R.id.floating_candidate_recycler_view)
            recyclerView.adapter = listAdapter
            recyclerView.layoutManager = LinearLayoutManager(context)
            floatingCandidateWindow = PopupWindow(
                popupContentView,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
            ).apply {
                isOutsideTouchable = false
            }
        }

        if (floatingDockWindow == null) {
            floatingDockView?.let { dockView ->
                floatingDockWindow = PopupWindow(
                    dockView,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                )
            }
        }

        if (floatingModeSwitchWindow == null) {
            floatingModeSwitchView?.let { switchView ->
                floatingModeSwitchWindow = PopupWindow(
                    switchView,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                ).apply {
                    isTouchable = false
                }
            }
        }
    }

    fun showDockIfNeeded(
        anchorView: View?,
        isInputViewActive: Boolean,
    ): Boolean {
        val dockWindow = floatingDockWindow ?: return false
        if (dockWindow.isShowing) return true
        return showPopupWindowSafely(
            popupWindow = dockWindow,
            anchorView = anchorView,
            gravity = Gravity.BOTTOM,
            x = 0,
            y = 0,
            isInputViewActive = isInputViewActive,
            source = "physicalKeyboardEnable.collect",
        )
    }

    fun showOrUpdateCandidateWindow(
        anchorView: View?,
        x: Int,
        y: Int,
        isInputViewActive: Boolean,
    ): Boolean {
        val candidateWindow = floatingCandidateWindow ?: return false
        return if (candidateWindow.isShowing) {
            updatePopupWindowPositionSafely(candidateWindow, x, y)
            true
        } else {
            showPopupWindowSafely(
                popupWindow = candidateWindow,
                anchorView = anchorView,
                gravity = Gravity.NO_GRAVITY,
                x = x,
                y = y,
                isInputViewActive = isInputViewActive,
                source = "onUpdateCursorAnchorInfo",
            )
        }
    }

    fun showModeSwitchBubble(
        anchorView: View?,
        text: String,
        x: Int,
        y: Int,
        isInputViewActive: Boolean,
    ): Boolean {
        floatingModeSwitchView?.text = text
        floatingModeSwitchWindow?.dismiss()
        val switchWindow = floatingModeSwitchWindow ?: return false
        switchWindow.isTouchable = false
        return if (switchWindow.isShowing) {
            updatePopupWindowPositionSafely(switchWindow, x, y)
            true
        } else {
            showPopupWindowSafely(
                popupWindow = switchWindow,
                anchorView = anchorView,
                gravity = Gravity.NO_GRAVITY,
                x = x,
                y = y,
                isInputViewActive = isInputViewActive,
                source = "showFloatingModeSwitchView",
            )
        }
    }

    fun dismissFloatingCandidate() {
        floatingCandidateWindow?.dismiss()
    }

    fun dismissFloatingDock(clearReference: Boolean = false) {
        if (floatingDockWindow?.isShowing == true) {
            floatingDockWindow?.dismiss()
        }
        if (clearReference) {
            floatingDockWindow = null
        }
    }

    fun dismissModeSwitchBubble() {
        floatingModeSwitchWindow?.dismiss()
    }

    fun dismissDockAndModeSwitch() {
        floatingDockWindow?.dismiss()
        floatingModeSwitchWindow?.dismiss()
    }

    fun dismissCandidateAndDock() {
        floatingCandidateWindow?.dismiss()
        floatingDockWindow?.dismiss()
    }

    fun dismissAll(clearReferences: Boolean = false) {
        floatingCandidateWindow?.dismiss()
        floatingDockWindow?.dismiss()
        floatingModeSwitchWindow?.dismiss()
        if (clearReferences) {
            floatingCandidateWindow = null
            floatingDockWindow = null
            floatingModeSwitchWindow = null
        }
    }

    fun release() {
        dismissAll(clearReferences = true)
        floatingDockView = null
        floatingModeSwitchView = null
    }

    internal fun canShowPopupWindow(
        anchorView: View?,
        isInputViewActive: Boolean,
    ): Boolean {
        if (!isInputViewActive) return false
        if (anchorView == null) return false
        if (!anchorView.isAttachedToWindow) return false
        if (anchorView.windowToken == null) return false
        return true
    }

    internal fun showPopupWindowSafely(
        popupWindow: PopupWindow,
        anchorView: View?,
        gravity: Int,
        x: Int,
        y: Int,
        isInputViewActive: Boolean,
        source: String,
    ): Boolean {
        if (!canShowPopupWindow(anchorView, isInputViewActive)) {
            Timber.w("$source: Skip showAtLocation because anchor is not attached.")
            return false
        }
        return runCatching {
            popupWindow.showAtLocation(anchorView, gravity, x, y)
            true
        }.onFailure { throwable ->
            Timber.w(throwable, "$source: showAtLocation failed")
        }.getOrDefault(false)
    }

    private fun canUpdatePopupWindow(popupWindow: PopupWindow?): Boolean {
        if (popupWindow == null) return false
        if (!popupWindow.isShowing) return false
        if (popupWindow.contentView?.isAttachedToWindow != true) return false
        return true
    }

    private fun updatePopupWindowPositionSafely(
        popupWindow: PopupWindow?,
        x: Int,
        y: Int,
    ) {
        if (!canUpdatePopupWindow(popupWindow)) return
        runCatching {
            popupWindow?.update(x, y, -1, -1)
        }.onFailure { throwable ->
            Timber.w(throwable, "PopupWindow position update failed")
        }
    }
}
