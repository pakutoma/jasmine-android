package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.view.View
import android.widget.Toast
import androidx.annotation.XmlRes
import androidx.core.net.toUri
import androidx.core.os.bundleOf
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import androidx.preference.SeekBarPreference
import androidx.preference.SwitchPreferenceCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelStorage
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelVariant
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.setting_activity.ui.model_download.ModelDownloadFragment
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
open class CommonPreferenceFragment : PreferenceFragmentCompat() {

    companion object {
        const val ARG_HIGHLIGHT_PREFERENCE_KEY = "highlightPreferenceKey"
        const val PRIVACY_POLICY_URL = "https://pakutoma.github.io/jasmine-privacy/"
    }

    @get:XmlRes
    protected open val preferencesXmlRes: Int = R.xml.pref_display

    @Inject
    lateinit var appPreference: AppPreference

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(preferencesXmlRes, rootKey)

        setupAppearancePreferences()
        setupInputPreferences()
        setupConversionPreferences()
        setupAboutPreferences()
        setupRoutePreferences()
        onCommonPreferencesCreated()
        preferenceScreen?.let(::clearPreferenceIconSpaceReservation)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        scrollToHighlightedPreferenceAfterLayout(view)
    }

    override fun onResume() {
        super.onResume()
        updateJasmineModelStatusSummary()
    }

    override fun onDestroyView() {
        try {
            listView.adapter = null
        } catch (_: Exception) {
        }
        super.onDestroyView()
    }

    protected open fun onCommonPreferencesCreated() = Unit

    private fun setupAppearancePreferences() {
        findPreference<ListPreference>("keyboard_theme_mode_preference")?.apply {
            val normalized = JasmineThemePalettePolicy.normalizeMode(appPreference.theme_mode)
            if (value != normalized) {
                value = normalized
            }
            setOnPreferenceChangeListener { _, newValue ->
                appPreference.theme_mode =
                    JasmineThemePalettePolicy.normalizeMode(newValue as? String)
                true
            }
        }
        findPreference<ListPreference>("keyboard_color_scheme_preference")?.apply {
            val normalized =
                JasmineThemePalettePolicy.normalizeColorScheme(appPreference.theme_color_scheme)
            if (value != normalized) {
                value = normalized
            }
            setOnPreferenceChangeListener { _, newValue ->
                appPreference.theme_color_scheme =
                    JasmineThemePalettePolicy.normalizeColorScheme(newValue as? String)
                true
            }
        }
    }

    private fun setupInputPreferences() {
        findPreference<SeekBarPreference>("flick_sensitivity_preference")?.apply {
            summary = sensitivityLabel(value)
            setOnPreferenceChangeListener { pref, newValue ->
                val sbp = pref as SeekBarPreference
                val raw = newValue as Int
                val inc = sbp.seekBarIncrement
                val rounded = (raw + inc / 2) / inc * inc
                summary = sensitivityLabel(rounded)
                if (rounded != raw) {
                    sbp.value = rounded
                    false
                } else {
                    true
                }
            }
        }
    }

    private fun setupConversionPreferences() {
        findPreference<SwitchPreferenceCompat>(AppPreference.JASMINE_CONVERSION_ENABLE_KEY)?.apply {
            setOnPreferenceChangeListener { _, newValue ->
                val wantsEnabled = newValue == true
                val isModelReady = JasmineModelStorage.isModelReady(
                    JasmineModelStorage.modelDir(requireContext())
                )
                if (wantsEnabled && !isModelReady) {
                    appPreference.jasmine_conversion_enable_preference = false
                    isChecked = false
                    updateJasminePredictionPreference(isModelReady = false, conversionEnabled = false)
                    navigateSafely(
                        R.id.modelDownloadFragment,
                        bundleOf(ModelDownloadFragment.ARG_ENABLE_CONVERSION_ON_COMPLETE to true),
                    )
                    return@setOnPreferenceChangeListener false
                }
                updateJasminePredictionPreference(
                    isModelReady = isModelReady,
                    conversionEnabled = wantsEnabled && isModelReady,
                )
                true
            }
        }
        updateJasmineModelStatusSummary()
    }

    private fun updateJasminePredictionPreference(
        isModelReady: Boolean,
        conversionEnabled: Boolean,
    ) {
        val predictionPref =
            findPreference<SwitchPreferenceCompat>(AppPreference.JASMINE_PREDICTION_ENABLE_KEY)
                ?: return
        val available = isModelReady && conversionEnabled
        predictionPref.isEnabled = available
        predictionPref.summary = when {
            available -> getString(R.string.jasmine_prediction_enable_summary)
            isModelReady -> getString(R.string.jasmine_prediction_enable_summary_requires_conversion)
            else -> getString(R.string.jasmine_prediction_enable_summary_requires_model)
        }
    }

    private fun setupAboutPreferences() {
        findPreference<Preference>("preference_privacy_policy")?.setOnPreferenceClickListener {
            openPrivacyPolicy()
            true
        }

        findPreference<Preference>("app_version_preference")?.apply {
            val versionDetails = AppVersionDetails.from(requireContext())
            summary = versionDetails.summaryText
            setOnPreferenceClickListener {
                showAppVersionDetailsDialog(versionDetails)
                true
            }
        }

        updateJasmineModelStatusSummary()
    }

    private fun openPrivacyPolicy() {
        val intent = Intent(Intent.ACTION_VIEW, PRIVACY_POLICY_URL.toUri())
        runCatching {
            startActivity(intent)
        }.onFailure {
            toast(getString(R.string.privacy_policy_open_failed))
        }
    }

    private fun showAppVersionDetailsDialog(versionDetails: AppVersionDetails) {
        val context = requireContext()
        val detailText = versionDetails.formatDetailText(context)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.app_version_detail_dialog_title)
            .setMessage(detailText)
            .setPositiveButton(android.R.string.ok, null)
            .setNeutralButton(R.string.app_version_detail_copy) { _, _ ->
                val clipboard =
                    context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                clipboard?.setPrimaryClip(
                    ClipData.newPlainText(
                        getString(R.string.app_version_title),
                        detailText,
                    )
                )
                toast(getString(R.string.app_version_detail_copied))
            }
            .show()
    }

    private fun setupRoutePreferences() {
        val routeTargets = mapOf(
            "physical_keyboard_shortcut_setting_preference" to R.id.physicalKeyboardShortcutListFragment,
            "custom_romaji_preference" to R.id.romajiMapFragment,
            "jasmine_model_status_preference" to R.id.modelDownloadFragment,
            "preference_open_source" to R.id.openSourceFragment,
        )

        routeTargets.forEach { (key, destinationId) ->
            findPreference<Preference>(key)?.setOnPreferenceClickListener {
                navigateSafely(destinationId)
                true
            }
        }
    }

    private fun updateJasmineModelStatusSummary() {
        val enablePref =
            findPreference<SwitchPreferenceCompat>(AppPreference.JASMINE_CONVERSION_ENABLE_KEY)
        val predictionPref =
            findPreference<SwitchPreferenceCompat>(AppPreference.JASMINE_PREDICTION_ENABLE_KEY)
        val statusPref = findPreference<Preference>("jasmine_model_status_preference")
        if (enablePref == null && predictionPref == null && statusPref == null) return

        val jasmineConversionDir = JasmineModelStorage.modelDir(requireContext())
        val info = JasmineModelStorage.inspectInstalledModel(jasmineConversionDir)
        val effectiveChecked = info.isReady && appPreference.jasmine_conversion_enable_preference
        enablePref?.let { pref ->
            if (pref.isChecked != effectiveChecked) {
                pref.isChecked = effectiveChecked
            }
        }
        updateJasminePredictionPreference(
            isModelReady = info.isReady,
            conversionEnabled = effectiveChecked,
        )
        statusPref?.summary = if (info.isReady) {
            val variant = JasmineModelVariant.fromId(
                info.variantId ?: appPreference.jasmine_model_installed_variant_id
            )
            if (variant != null && info.totalBytes > 0L) {
                val variantName = when (variant) {
                    JasmineModelVariant.PACK_1GB -> getString(R.string.model_download_variant_1gb_title)
                    JasmineModelVariant.PACK_5GB -> getString(R.string.model_download_variant_5gb_title)
                    JasmineModelVariant.PACK_10GB -> getString(R.string.model_download_variant_10gb_title)
                }
                getString(
                    R.string.model_download_status_installed_format,
                    variantName,
                    Formatter.formatFileSize(requireContext(), info.totalBytes),
                )
            } else {
                getString(R.string.jasmine_model_status_ready)
            }
        } else {
            getString(R.string.jasmine_model_status_fallback)
        }
    }

    private fun sensitivityLabel(value: Int): String = when (value) {
        in 0..50 -> getString(R.string.sensitivity_very_high)
        in 51..90 -> getString(R.string.sensitivity_high)
        in 91..110 -> getString(R.string.sensitivity_normal)
        in 111..150 -> getString(R.string.sensitivity_less)
        in 151..200 -> getString(R.string.sensitivity_low)
        else -> ""
    }

    private fun toast(msg: String) {
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
    }
}

internal fun clearPreferenceIconSpaceReservation(group: PreferenceGroup) {
    group.isIconSpaceReserved = false
    for (index in 0 until group.preferenceCount) {
        val child = group.getPreference(index)
        child.isIconSpaceReserved = false
        if (child is PreferenceGroup) {
            clearPreferenceIconSpaceReservation(child)
        }
    }
}
