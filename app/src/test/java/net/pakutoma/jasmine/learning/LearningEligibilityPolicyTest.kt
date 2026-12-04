package net.pakutoma.jasmine.learning

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningEligibilityPolicyTest {

    @Test
    fun allowsAllNonBlankCandidatesIncludingSymbolsNumbersEmojiAndKaomojiWhenEnabled() {
        assertTrue(LearningEligibilityPolicy.isEligible("れいわはちねん", "令和8年", true))
        assertTrue(LearningEligibilityPolicy.isEligible("しーぷらぷら", "C++入門", true))

        // Symbols including U+2600..U+27BF range (★, ☆, ♪, ♡, ♥, ✓)
        assertTrue(LearningEligibilityPolicy.isEligible("ー", "～", true))
        assertTrue(LearningEligibilityPolicy.isEligible("ー", "〜", true))
        assertTrue(LearningEligibilityPolicy.isEligible("やじるし", "→", true))
        assertTrue(LearningEligibilityPolicy.isEligible("てん", "…", true))
        assertTrue(LearningEligibilityPolicy.isEligible("まる", "○", true))
        assertTrue(LearningEligibilityPolicy.isEligible("かっこ", "「」", true))
        assertTrue(LearningEligibilityPolicy.isEligible("ほし", "★", true))
        assertTrue(LearningEligibilityPolicy.isEligible("ほし", "☆", true))
        assertTrue(LearningEligibilityPolicy.isEligible("おんぷ", "♪", true))
        assertTrue(LearningEligibilityPolicy.isEligible("はーと", "♡", true))
        assertTrue(LearningEligibilityPolicy.isEligible("はーと", "♥", true))
        assertTrue(LearningEligibilityPolicy.isEligible("ちぇっく", "✓", true))

        // Numbers and formatted numeric strings
        assertTrue(LearningEligibilityPolicy.isEligible("いちにさん", "123", true))
        assertTrue(LearningEligibilityPolicy.isEligible("でんわ", "090-1234-5678", true))
        assertTrue(LearningEligibilityPolicy.isEligible("ひづけ", "2026/11/29", true))
        assertTrue(LearningEligibilityPolicy.isEligible("じこく", "12:30", true))

        // Emoji and kaomoji
        assertTrue(LearningEligibilityPolicy.isEligible("えがお", "😀", true))
        assertTrue(LearningEligibilityPolicy.isEligible("はーと", "❤️", true))
        assertTrue(LearningEligibilityPolicy.isEligible("かお", "(^^)", true))

        // Blank input or output remains excluded
        assertFalse(LearningEligibilityPolicy.isEligible("", "～", true))
        assertFalse(LearningEligibilityPolicy.isEligible("ー", "   ", true))

        // Respects explicit opt-out flag for symbols/numbers/emoji
        assertFalse(LearningEligibilityPolicy.isEligible("れいわはちねん", "令和8年", false))
        assertFalse(LearningEligibilityPolicy.isEligible("ー", "～", false))
        assertTrue(LearningEligibilityPolicy.isEligible("とうきょう", "東京", false))
    }

    @Test
    fun identityHiraganaPairsAreEligibleOnlyWhenKnownDictionaryWordWithPosIds() {
        // Default flags (isKnownWord = false, hasPosIds = false) reject identity pairs safely
        assertFalse(LearningEligibilityPolicy.isEligible("ありがとう", "ありがとう", true))
        assertFalse(
            LearningEligibilityPolicy.isEligible(
                input = "ありがとう",
                output = "ありがとう",
                allowJapaneseWithSymbolsAndNumbers = true,
                isKnownWord = true,
                hasPosIds = false,
            )
        )
        assertTrue(
            LearningEligibilityPolicy.isEligible(
                input = "ありがとう",
                output = "ありがとう",
                allowJapaneseWithSymbolsAndNumbers = false,
                isKnownWord = true,
                hasPosIds = true,
            )
        )
        assertTrue(
            LearningEligibilityPolicy.isEligible(
                input = "い",
                output = "い",
                allowJapaneseWithSymbolsAndNumbers = false,
                isKnownWord = true,
                hasPosIds = true,
            )
        )
        assertFalse(
            LearningEligibilityPolicy.isEligible(
                input = "きょうはありがとう",
                output = "きょうはありがとう",
                allowJapaneseWithSymbolsAndNumbers = true,
                isKnownWord = false,
                hasPosIds = true,
            )
        )
        // Non-identity unknown words (proper nouns, compounds) remain eligible
        assertTrue(
            LearningEligibilityPolicy.isEligible(
                input = "しうんすみか",
                output = "紫雲清夏",
                allowJapaneseWithSymbolsAndNumbers = false,
                isKnownWord = false,
                hasPosIds = false,
            )
        )
    }
}
