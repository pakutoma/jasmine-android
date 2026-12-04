package net.pakutoma.jasmine.core.domain.listener

import net.pakutoma.jasmine.core.domain.key.Key
import net.pakutoma.jasmine.core.domain.state.GestureType

interface FlickListener {
    fun onFlick(
        gestureType: GestureType,
        key: Key,
        char: Char?
    )
}