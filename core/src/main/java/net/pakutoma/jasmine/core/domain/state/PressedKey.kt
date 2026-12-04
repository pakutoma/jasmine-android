package net.pakutoma.jasmine.core.domain.state

import net.pakutoma.jasmine.core.domain.key.Key

data class PressedKey(
    var key: Key,
    var pointer: Int,
    var initialX: Float,
    var initialY: Float,
)
