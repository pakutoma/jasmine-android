package net.pakutoma.jasmine.core.domain.listener

import net.pakutoma.jasmine.core.domain.key.Key

enum class KeyTouchCancelReason {
    ActionCancel,
    DetachedFromWindow,
    PointerInterrupted,
    ViewHidden
}

interface KeyTouchCancelListener {
    fun onKeyTouchCanceled(
        key: Key,
        reason: KeyTouchCancelReason
    )
}
