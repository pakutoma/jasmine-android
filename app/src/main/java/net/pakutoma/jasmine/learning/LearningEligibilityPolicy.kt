package net.pakutoma.jasmine.learning

import net.pakutoma.jasmine.ime_service.extensions.containsSymbolNumberOrEmoji

object LearningEligibilityPolicy {
    fun isEligible(
        input: String,
        output: String,
        allowJapaneseWithSymbolsAndNumbers: Boolean,
        isKnownWord: Boolean = false,
        hasPosIds: Boolean = false,
    ): Boolean {
        if (input.isBlank() || output.isBlank()) return false
        if (input == output && (!isKnownWord || !hasPosIds)) return false
        if (allowJapaneseWithSymbolsAndNumbers) return true
        return !output.containsSymbolNumberOrEmoji()
    }
}
