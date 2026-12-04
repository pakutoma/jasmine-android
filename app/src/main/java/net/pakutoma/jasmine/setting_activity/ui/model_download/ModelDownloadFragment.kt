package net.pakutoma.jasmine.setting_activity.ui.model_download

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.text.format.Formatter
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.AttrRes
import androidx.appcompat.R as AppCompatR
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.google.android.material.R as MaterialR
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineInstalledModelInfo
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelDownloadErrorKind
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelDownloadManager
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelDownloadState
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelVariant
import net.pakutoma.jasmine.databinding.FragmentModelDownloadBinding
import net.pakutoma.jasmine.setting_activity.AppPreference
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class ModelDownloadFragment : Fragment() {

    companion object {
        const val ARG_IS_INITIAL_SETUP = "isInitialSetup"
        const val ARG_ENABLE_CONVERSION_ON_COMPLETE = "enableConversionOnComplete"

        internal fun shouldEnableConversionOnComplete(arguments: Bundle?): Boolean {
            if (arguments == null) return false
            return arguments.getBoolean(ARG_IS_INITIAL_SETUP, false) ||
                arguments.getBoolean(ARG_ENABLE_CONVERSION_ON_COMPLETE, false)
        }
    }

    @Inject
    lateinit var downloadManager: JasmineModelDownloadManager

    @Inject
    lateinit var appPreference: AppPreference

    private var _binding: FragmentModelDownloadBinding? = null
    private val binding get() = _binding!!

    private var isInitialSetup: Boolean = false
    private var enableConversionOnComplete: Boolean = false
    private var selectedVariant: JasmineModelVariant? = null
    private var installedInfo: JasmineInstalledModelInfo? = null
    private var availableStorageBytes: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isInitialSetup = arguments?.getBoolean(ARG_IS_INITIAL_SETUP, false) == true
        enableConversionOnComplete = shouldEnableConversionOnComplete(arguments)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentModelDownloadBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.modelDownloadSubtitle.setText(
            if (isInitialSetup) {
                R.string.model_download_subtitle_initial_setup
            } else {
                R.string.model_download_subtitle_settings
            }
        )
        binding.btnInitialSetupContinue.isVisible = isInitialSetup

        binding.btnStartDownload.setOnClickListener {
            onStartDownloadClicked()
        }
        binding.btnCancelDownload.setOnClickListener {
            downloadManager.cancelDownload()
        }
        binding.btnDeleteModel.setOnClickListener {
            confirmDeleteModel()
        }
        binding.btnInitialSetupContinue.setOnClickListener {
            onInitialSetupContinueClicked()
        }

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (isInitialSetup) {
                        onInitialSetupContinueClicked()
                    } else {
                        isEnabled = false
                        requireActivity().onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        )

        refreshInstalledModelAsync(selectInstalledVariant = true)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                downloadManager.downloadState.collect { state ->
                    if (state is JasmineModelDownloadState.Completed) {
                        installedInfo = state.installedInfo
                        refreshInstalledModelAsync(selectInstalledVariant = false)
                    }
                    renderDownloadState(state)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (activity as? AppCompatActivity)?.supportActionBar?.apply {
            title = if (isInitialSetup) "" else getString(R.string.model_download_title)
            setDisplayHomeAsUpEnabled(!isInitialSetup)
        }
        refreshInstalledModelAsync(selectInstalledVariant = false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun refreshInstalledModelAsync(selectInstalledVariant: Boolean) {
        viewLifecycleOwner.lifecycleScope.launch {
            val (info, freeBytes) = withContext(Dispatchers.IO) {
                downloadManager.inspectInstalledModel() to downloadManager.availableStorageBytes()
            }
            if (_binding == null) return@launch
            installedInfo = info
            availableStorageBytes = freeBytes
            if (selectInstalledVariant) {
                val activeVariant = activeDownloadVariant(downloadManager.downloadState.value)
                val installedVariant = JasmineModelVariant.fromId(info.variantId)
                selectedVariant = activeVariant ?: installedVariant
            }
            renderStatusCard()
            renderVariantCards()
            renderActionButtons(downloadManager.downloadState.value)
        }
    }

    private fun renderStatusCard() {
        val info = installedInfo
        val context = requireContext()
        val isActive = downloadManager.downloadState.value.isActive
        val freeText = availableStorageBytes?.let { bytes ->
            getString(
                R.string.model_download_free_space_format,
                Formatter.formatFileSize(context, bytes),
            )
        }

        if (info?.isReady == true) {
            val variantLabel = JasmineModelVariant.fromId(info.variantId)?.let { variantTitle(it) }
                ?: getString(R.string.model_download_variant_custom)
            val sizeText = Formatter.formatFileSize(context, info.totalBytes)
            binding.modelStatusHeadline.text = getString(
                R.string.model_download_status_installed_format,
                variantLabel,
                sizeText,
            )
            val detailParts = buildList {
                add(getString(R.string.model_download_file_count_format, info.fileCount))
                if (freeText != null) add(freeText)
            }
            binding.modelStatusDetail.text = detailParts.joinToString(" ・ ")
            binding.btnDeleteModel.isVisible = true
            binding.btnDeleteModel.isEnabled = !isActive
        } else {
            binding.modelStatusHeadline.text = getString(R.string.model_download_status_not_installed)
            binding.modelStatusDetail.text = freeText
                ?: getString(R.string.model_download_status_fallback_hint)
            binding.btnDeleteModel.isVisible = false
        }
    }

    private fun renderVariantCards() {
        val inflater = LayoutInflater.from(requireContext())
        val container = binding.modelVariantList
        container.removeAllViews()

        val state = downloadManager.downloadState.value
        val isActive = state.isActive
        val installedVariantId = installedInfo?.takeIf { it.isReady }?.variantId

        JasmineModelVariant.entries.forEach { variant ->
            val isSelected = variant == selectedVariant
            val isInstalled = variant.id == installedVariantId

            val card = inflater.inflate(
                R.layout.item_model_variant_card,
                container,
                false,
            ) as MaterialCardView

            card.strokeWidth = dp(if (isSelected) 2 else 1)
            card.strokeColor = resolveColor(
                if (isSelected) AppCompatR.attr.colorPrimary else MaterialR.attr.colorOutline
            )
            card.isClickable = !isActive
            card.isFocusable = !isActive
            card.setOnClickListener {
                if (!downloadManager.downloadState.value.isActive && selectedVariant != variant) {
                    selectedVariant = variant
                    renderVariantCards()
                    renderActionButtons(downloadManager.downloadState.value)
                }
            }

            val radio = card.findViewById<RadioButton>(R.id.model_variant_radio)
            val titleView = card.findViewById<TextView>(R.id.model_variant_title)
            val badgeView = card.findViewById<TextView>(R.id.model_variant_badge)
            val sizeView = card.findViewById<TextView>(R.id.model_variant_size)
            val descView = card.findViewById<TextView>(R.id.model_variant_description)

            radio.isChecked = isSelected
            radio.isEnabled = !isActive
            titleView.text = variantTitle(variant)
            badgeView.isVisible = isInstalled
            if (isInstalled) {
                badgeView.setText(R.string.model_download_badge_installed)
            }
            sizeView.text = variantSizeSummary(variant)
            descView.text = variantDescription(variant)

            container.addView(card)
        }
    }

    private fun renderDownloadState(state: JasmineModelDownloadState) {
        val context = requireContext()
        when (state) {
            is JasmineModelDownloadState.Idle -> {
                binding.modelProgressCard.isVisible = false
            }

            is JasmineModelDownloadState.FetchingFileList -> {
                binding.modelProgressCard.isVisible = true
                binding.modelProgressStatusText.text = getString(
                    R.string.model_download_state_fetching,
                    variantTitle(state.variant),
                )
                binding.modelProgressIndicator.isVisible = true
                binding.modelProgressIndicator.isIndeterminate = true
                binding.modelProgressFileText.isVisible = false
                binding.modelProgressBytesText.isVisible = false
                binding.modelProgressErrorText.isVisible = false
                binding.btnCancelDownload.isVisible = true
            }

            is JasmineModelDownloadState.Downloading -> {
                binding.modelProgressCard.isVisible = true
                binding.modelProgressStatusText.text = getString(
                    R.string.model_download_state_downloading_format,
                    variantTitle(state.variant),
                    state.progressPercent,
                )
                binding.modelProgressIndicator.isVisible = true
                binding.modelProgressIndicator.isIndeterminate = state.totalBytes <= 0L
                if (state.totalBytes > 0L) {
                    binding.modelProgressIndicator.progress = state.progressPercent
                }
                binding.modelProgressFileText.isVisible = true
                binding.modelProgressFileText.text = getString(
                    R.string.model_download_file_progress_format,
                    state.currentFileName,
                    state.currentFileIndex,
                    state.totalFileCount,
                )
                binding.modelProgressBytesText.isVisible = true
                val downloadedStr = Formatter.formatFileSize(context, state.downloadedBytes)
                val totalStr = Formatter.formatFileSize(context, state.totalBytes)
                val speedStr = if (state.bytesPerSecond > 0L) {
                    " ・ ${Formatter.formatFileSize(context, state.bytesPerSecond)}/s"
                } else {
                    ""
                }
                binding.modelProgressBytesText.text = "$downloadedStr / $totalStr$speedStr"
                binding.modelProgressErrorText.isVisible = false
                binding.btnCancelDownload.isVisible = true
            }

            is JasmineModelDownloadState.Installing -> {
                binding.modelProgressCard.isVisible = true
                binding.modelProgressStatusText.text = getString(R.string.model_download_state_installing)
                binding.modelProgressIndicator.isVisible = true
                binding.modelProgressIndicator.isIndeterminate = true
                binding.modelProgressFileText.isVisible = false
                binding.modelProgressBytesText.isVisible = false
                binding.modelProgressErrorText.isVisible = false
                binding.btnCancelDownload.isVisible = false
            }

            is JasmineModelDownloadState.Completed -> {
                binding.modelProgressCard.isVisible = true
                binding.modelProgressStatusText.text = getString(
                    R.string.model_download_state_completed,
                    variantTitle(state.variant),
                )
                binding.modelProgressIndicator.isVisible = true
                binding.modelProgressIndicator.isIndeterminate = false
                binding.modelProgressIndicator.progress = 100
                binding.modelProgressFileText.isVisible = true
                binding.modelProgressFileText.text = getString(R.string.model_download_applied_immediately)
                binding.modelProgressBytesText.isVisible = false
                binding.modelProgressErrorText.isVisible = false
                binding.btnCancelDownload.isVisible = false
            }

            is JasmineModelDownloadState.Cancelled -> {
                binding.modelProgressCard.isVisible = true
                binding.modelProgressStatusText.text = getString(R.string.model_download_state_cancelled)
                binding.modelProgressIndicator.isVisible = false
                binding.modelProgressFileText.isVisible = true
                binding.modelProgressFileText.text = getString(R.string.model_download_resume_hint)
                binding.modelProgressBytesText.isVisible = false
                binding.modelProgressErrorText.isVisible = false
                binding.btnCancelDownload.isVisible = false
            }

            is JasmineModelDownloadState.Failed -> {
                binding.modelProgressCard.isVisible = true
                binding.modelProgressStatusText.text = getString(R.string.model_download_state_failed)
                binding.modelProgressIndicator.isVisible = false
                binding.modelProgressFileText.isVisible = false
                binding.modelProgressBytesText.isVisible = false
                binding.modelProgressErrorText.isVisible = true
                binding.modelProgressErrorText.text = formatErrorMessage(state)
                binding.btnCancelDownload.isVisible = false
            }
        }

        renderStatusCard()
        renderVariantCards()
        renderActionButtons(state)
    }

    private fun renderActionButtons(state: JasmineModelDownloadState) {
        val isActive = state.isActive
        val installed = installedInfo?.takeIf { it.isReady }
        val chosen = selectedVariant
        binding.btnStartDownload.isEnabled = !isActive && chosen != null

        binding.btnStartDownload.text = when {
            chosen == null -> getString(R.string.model_download_select_prompt_button)
            state is JasmineModelDownloadState.Failed && state.variant == chosen ->
                getString(R.string.model_download_retry_button)
            state is JasmineModelDownloadState.Cancelled && state.variant == chosen ->
                getString(R.string.model_download_resume_button)
            installed == null -> getString(R.string.model_download_start_button)
            installed.variantId == chosen.id -> getString(R.string.model_download_redownload_button)
            else -> getString(R.string.model_download_switch_button)
        }

        if (isInitialSetup) {
            binding.btnInitialSetupContinue.isVisible = true
            val isReady = installed != null || state is JasmineModelDownloadState.Completed
            binding.btnInitialSetupContinue.setText(
                if (isReady) {
                    R.string.model_download_finish_setup_button
                } else {
                    R.string.model_download_skip_button
                }
            )
        }
    }

    private fun onStartDownloadClicked() {
        val variant = selectedVariant ?: return
        val networkState = currentNetworkState()
        if (networkState == NetworkState.OFFLINE) {
            Toast.makeText(
                requireContext(),
                R.string.model_download_error_offline,
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (networkState == NetworkState.METERED) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.model_download_metered_dialog_title)
                .setMessage(
                    getString(
                        R.string.model_download_metered_dialog_message,
                        Formatter.formatFileSize(requireContext(), variant.estimatedBytes),
                    )
                )
                .setPositiveButton(R.string.model_download_continue_anyway) { _, _ ->
                    downloadManager.startDownload(
                        variant = variant,
                        enableConversionOnComplete = enableConversionOnComplete,
                    )
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        downloadManager.startDownload(
            variant = variant,
            enableConversionOnComplete = enableConversionOnComplete,
        )
    }

    private fun onInitialSetupContinueClicked() {
        if (downloadManager.downloadState.value.isActive) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.model_download_leave_while_active_title)
                .setMessage(R.string.model_download_leave_while_active_message)
                .setPositiveButton(R.string.model_download_continue_background) { _, _ ->
                    completeInitialSetupAndOpenHome()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        completeInitialSetupAndOpenHome()
    }

    private fun completeInitialSetupAndOpenHome() {
        val isReadyOrDownloading = installedInfo?.isReady == true ||
            downloadManager.downloadState.value is JasmineModelDownloadState.Completed ||
            downloadManager.downloadState.value.isActive
        appPreference.jasmine_conversion_enable_preference = isReadyOrDownloading
        appPreference.initial_model_setup_completed = true
        val navController = runCatching { findNavController() }.getOrNull() ?: return
        val navOptions = NavOptions.Builder()
            .setPopUpTo(R.id.mobile_navigation, inclusive = true)
            .build()
        runCatching {
            navController.navigate(R.id.navigation_setting, null, navOptions)
        }
    }

    private fun confirmDeleteModel() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.model_download_delete_confirm_title)
            .setMessage(R.string.model_download_delete_confirm_message)
            .setPositiveButton(R.string.model_download_delete_button) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        downloadManager.deleteInstalledModel()
                    }
                    if (_binding == null) return@launch
                    Toast.makeText(
                        requireContext(),
                        R.string.model_download_deleted_toast,
                        Toast.LENGTH_SHORT,
                    ).show()
                    refreshInstalledModelAsync(selectInstalledVariant = false)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun formatErrorMessage(state: JasmineModelDownloadState.Failed): String {
        val context = requireContext()
        return when (state.errorKind) {
            JasmineModelDownloadErrorKind.INSUFFICIENT_STORAGE -> {
                if (state.requiredBytes != null && state.availableBytes != null) {
                    getString(
                        R.string.model_download_error_insufficient_storage_detail,
                        Formatter.formatFileSize(context, state.requiredBytes),
                        Formatter.formatFileSize(context, state.availableBytes),
                    )
                } else {
                    getString(R.string.model_download_error_insufficient_storage)
                }
            }

            JasmineModelDownloadErrorKind.NOT_FOUND ->
                getString(R.string.model_download_error_not_found, state.detailMessage.orEmpty())

            JasmineModelDownloadErrorKind.NETWORK_ERROR ->
                getString(R.string.model_download_error_network, state.detailMessage.orEmpty())

            JasmineModelDownloadErrorKind.VALIDATION_ERROR ->
                getString(R.string.model_download_error_validation, state.detailMessage.orEmpty())

            JasmineModelDownloadErrorKind.UNKNOWN ->
                getString(R.string.model_download_error_unknown, state.detailMessage.orEmpty())
        }
    }

    private fun variantTitle(variant: JasmineModelVariant): String = when (variant) {
        JasmineModelVariant.PACK_1GB -> getString(R.string.model_download_variant_1gb_title)
        JasmineModelVariant.PACK_5GB -> getString(R.string.model_download_variant_5gb_title)
        JasmineModelVariant.PACK_10GB -> getString(R.string.model_download_variant_10gb_title)
    }

    private fun variantSizeSummary(variant: JasmineModelVariant): String = when (variant) {
        JasmineModelVariant.PACK_1GB -> getString(R.string.model_download_variant_1gb_size)
        JasmineModelVariant.PACK_5GB -> getString(R.string.model_download_variant_5gb_size)
        JasmineModelVariant.PACK_10GB -> getString(R.string.model_download_variant_10gb_size)
    }

    private fun variantDescription(variant: JasmineModelVariant): String = when (variant) {
        JasmineModelVariant.PACK_1GB -> getString(R.string.model_download_variant_1gb_description)
        JasmineModelVariant.PACK_5GB -> getString(R.string.model_download_variant_5gb_description)
        JasmineModelVariant.PACK_10GB -> getString(R.string.model_download_variant_10gb_description)
    }

    private fun activeDownloadVariant(state: JasmineModelDownloadState): JasmineModelVariant? =
        when (state) {
            is JasmineModelDownloadState.FetchingFileList -> state.variant
            is JasmineModelDownloadState.Downloading -> state.variant
            is JasmineModelDownloadState.Installing -> state.variant
            is JasmineModelDownloadState.Completed -> state.variant
            is JasmineModelDownloadState.Cancelled -> state.variant
            is JasmineModelDownloadState.Failed -> state.variant
            JasmineModelDownloadState.Idle -> null
        }

    private enum class NetworkState {
        UNMETERED,
        METERED,
        OFFLINE,
    }

    private fun currentNetworkState(): NetworkState {
        val cm = ContextCompat.getSystemService(requireContext(), ConnectivityManager::class.java)
            ?: return NetworkState.UNMETERED
        val network = cm.activeNetwork ?: return NetworkState.OFFLINE
        val caps = cm.getNetworkCapabilities(network) ?: return NetworkState.OFFLINE
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkState.OFFLINE
        }
        return if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        ) {
            NetworkState.UNMETERED
        } else {
            NetworkState.METERED
        }
    }

    private fun resolveColor(@AttrRes attr: Int): Int {
        val value = TypedValue()
        requireContext().theme.resolveAttribute(attr, value, true)
        return if (value.resourceId != 0) {
            ContextCompat.getColor(requireContext(), value.resourceId)
        } else {
            value.data
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
