package net.pakutoma.jasmine.ime_service

import android.content.Context
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.FlexboxLayoutManager

/**
 * 公式 [FlexboxLayoutManager] に対し、RecyclerView のレイアウト途中更新等に伴う
 * スクロール時の一時的な例外から IME プロセスを保護する薄いラッパー。
 */
internal class SafeFlexboxLayoutManager(context: Context) : FlexboxLayoutManager(context) {
    override fun scrollHorizontallyBy(
        dx: Int,
        recycler: RecyclerView.Recycler,
        state: RecyclerView.State,
    ): Int = try {
        super.scrollHorizontallyBy(dx, recycler, state)
    } catch (_: Exception) {
        0
    }

    override fun scrollVerticallyBy(
        dy: Int,
        recycler: RecyclerView.Recycler,
        state: RecyclerView.State,
    ): Int = try {
        super.scrollVerticallyBy(dy, recycler, state)
    } catch (_: Exception) {
        0
    }
}
