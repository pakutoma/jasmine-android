package net.pakutoma.jasmine.ime_service

import android.view.inputmethod.EditorInfo

internal object FullscreenModePolicy {

    fun shouldUseFullscreenMode(
        frameworkRequestsFullscreen: Boolean,
        imeOptions: Int,
    ): Boolean =
        frameworkRequestsFullscreen &&
            imeOptions and EditorInfo.IME_FLAG_NO_EXTRACT_UI == 0 &&
            imeOptions and EditorInfo.IME_FLAG_NO_FULLSCREEN == 0
}
