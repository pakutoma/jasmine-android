package net.pakutoma.jasmine.setting_activity.ui.external_dictionary

import net.pakutoma.jasmine.dictionary_override.DictionaryCategory
import net.pakutoma.jasmine.dictionary_override.DictionaryFileKey
import net.pakutoma.jasmine.dictionary_override.DictionaryFileSpec
import net.pakutoma.jasmine.dictionary_override.DictionaryFileSpecs
import net.pakutoma.jasmine.dictionary_override.DictionaryOverrideStore
import net.pakutoma.jasmine.dictionary_override.ValidationStatus
import net.pakutoma.jasmine.dictionary_override.isDisableableBundledDictionary

internal val CORE_REPLACEMENT_CATEGORIES = listOf(
    DictionaryCategory.SYSTEM,
    DictionaryCategory.SINGLE_KANJI,
    DictionaryCategory.EMOJI,
    DictionaryCategory.EMOTICON,
    DictionaryCategory.SYMBOL,
    DictionaryCategory.ENGLISH,
    DictionaryCategory.SUDACHI,
    DictionaryCategory.NEOLOGD,
)

internal val COMMON_REPLACEMENT_KEYS = listOf(
    DictionaryFileKey.CONNECTION_ID,
    DictionaryFileKey.POS_TABLE,
    DictionaryFileKey.ID_DEF,
)

internal enum class ExternalDictionaryDisplayState {
    BundledInUseNoOverride,
    BundledInUseWithValidOverride,
    ExternalInUse,
    Disabled,
    InvalidOverrideBundledFallback,
    PartialOverrideBundledFallback,
}

internal data class ExternalDictionarySwitchState(
    val displayState: ExternalDictionaryDisplayState,
    val switchEnabled: Boolean,
    val switchChecked: Boolean,
)

internal class ExternalDictionaryDisplayStateResolver(
    private val store: DictionaryOverrideStore,
) {
    fun resolveFileDisplayState(key: DictionaryFileKey): ExternalDictionarySwitchState {
        val metadata = store.getOverrideMetadata(key)
        val hasInvalidOverride =
            store.hasOverride(key) && metadata?.validationStatus == ValidationStatus.INVALID
        val hasValidOverride = store.isValidOverride(key)
        val displayState = when {
            hasInvalidOverride -> ExternalDictionaryDisplayState.InvalidOverrideBundledFallback
            hasValidOverride && store.isExternalEnabledForKey(key) ->
                ExternalDictionaryDisplayState.ExternalInUse
            hasValidOverride -> ExternalDictionaryDisplayState.BundledInUseWithValidOverride
            else -> ExternalDictionaryDisplayState.BundledInUseNoOverride
        }
        return ExternalDictionarySwitchState(
            displayState = displayState,
            switchEnabled = hasValidOverride,
            switchChecked = displayState == ExternalDictionaryDisplayState.ExternalInUse,
        )
    }

    fun resolveFileDisplayState(spec: DictionaryFileSpec): ExternalDictionaryDisplayState {
        val fileState = resolveFileDisplayState(spec.key).displayState
        if (!spec.partOfTripleDictionary) return fileState
        val categoryState = resolveCategoryDisplayState(spec.category).displayState
        return if (
            categoryState == ExternalDictionaryDisplayState.ExternalInUse &&
            store.isValidOverride(spec.key)
        ) {
            ExternalDictionaryDisplayState.ExternalInUse
        } else {
            fileState
        }
    }

    fun resolveCategoryDisplayState(category: DictionaryCategory): ExternalDictionarySwitchState {
        val specs = DictionaryFileSpecs.forCategory(category)
        val hasAnyOverride = specs.any { store.hasOverride(it.key) }
        val hasInvalidOverride = specs.any { spec ->
            store.hasOverride(spec.key) &&
                store.getOverrideMetadata(spec.key)?.validationStatus == ValidationStatus.INVALID
        }
        val hasAllValidOverrides = specs.all { store.isValidOverride(it.key) }
        val displayState = when {
            hasInvalidOverride -> ExternalDictionaryDisplayState.InvalidOverrideBundledFallback
            hasAllValidOverrides && store.isExternalEnabledForCategory(category) ->
                ExternalDictionaryDisplayState.ExternalInUse
            hasAllValidOverrides -> ExternalDictionaryDisplayState.BundledInUseWithValidOverride
            hasAnyOverride -> ExternalDictionaryDisplayState.PartialOverrideBundledFallback
            else -> ExternalDictionaryDisplayState.BundledInUseNoOverride
        }
        return ExternalDictionarySwitchState(
            displayState = displayState,
            switchEnabled = hasAllValidOverrides,
            switchChecked = displayState == ExternalDictionaryDisplayState.ExternalInUse,
        )
    }

    fun resolveDisableableCategoryDisplayState(category: DictionaryCategory): ExternalDictionarySwitchState {
        require(category.isDisableableBundledDictionary())
        val specs = DictionaryFileSpecs.forCategory(category)
        val hasAnyOverride = specs.any { store.hasOverride(it.key) }
        val hasInvalidOverride = specs.any { spec ->
            store.hasOverride(spec.key) &&
                store.getOverrideMetadata(spec.key)?.validationStatus == ValidationStatus.INVALID
        }
        val hasAllValidOverrides = specs.all { store.isValidOverride(it.key) }
        val bundledEnabled = store.isOptionalBundledEnabled(category)
        val displayState = when {
            !bundledEnabled -> ExternalDictionaryDisplayState.Disabled
            hasInvalidOverride -> ExternalDictionaryDisplayState.InvalidOverrideBundledFallback
            hasAllValidOverrides && store.isExternalEnabledForCategory(category) ->
                ExternalDictionaryDisplayState.ExternalInUse
            hasAllValidOverrides -> ExternalDictionaryDisplayState.BundledInUseWithValidOverride
            hasAnyOverride -> ExternalDictionaryDisplayState.PartialOverrideBundledFallback
            else -> ExternalDictionaryDisplayState.BundledInUseNoOverride
        }
        return ExternalDictionarySwitchState(
            displayState = displayState,
            switchEnabled = true,
            switchChecked = bundledEnabled,
        )
    }
}
