package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.annotation.AttrRes
import androidx.appcompat.R as AppCompatR
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.R as MaterialR
import com.google.android.material.card.MaterialCardView
import net.pakutoma.jasmine.core.R as CoreR
import net.pakutoma.jasmine.core.domain.theme.JasmineThemePalettePolicy
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelStorage
import net.pakutoma.jasmine.databinding.FragmentSettingHomeBinding
import net.pakutoma.jasmine.repository.RomajiMapRepository
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.setting_activity.ui.model_download.InitialSetupDestination
import net.pakutoma.jasmine.setting_activity.ui.model_download.InitialSetupFlowPolicy
import net.pakutoma.jasmine.setting_activity.ui.model_download.ModelDownloadFragment
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@AndroidEntryPoint
class SettingHomeFragment : Fragment() {

    private var _binding: FragmentSettingHomeBinding? = null
    private val binding get() = _binding!!

    @Inject
    lateinit var appPreference: AppPreference

    @Inject
    lateinit var romajiMapRepository: RomajiMapRepository

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initializeRomajiDataIfNeeded()
        renderAllSections()

        binding.settingHomeSearchButton.setOnClickListener {
            navigateSafely(R.id.settingSearchFragment)
        }

        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    requireActivity().finish()
                }
            }
        )
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            renderAllSections()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            binding.settingHomeProgressBar.isVisible = true
            val (enabled, isModelInstalled) = withContext(Dispatchers.IO) {
                isKeyboardBoardEnabled() to JasmineModelStorage.isModelReady(
                    JasmineModelStorage.modelDir(requireContext())
                )
            }
            if (_binding == null) return@launch
            binding.settingHomeProgressBar.isVisible = false
            if (enabled == null) return@launch

            val hasCompletedModelSetup = appPreference.initial_model_setup_completed
            if (InitialSetupFlowPolicy.shouldAutoMarkModelSetupCompleted(
                    isKeyboardEnabled = enabled,
                    hasCompletedInitialModelSetup = hasCompletedModelSetup,
                    isModelInstalled = isModelInstalled,
                )
            ) {
                appPreference.initial_model_setup_completed = true
            }

            when (
                InitialSetupFlowPolicy.resolveDestination(
                    isKeyboardEnabled = enabled,
                    hasCompletedInitialModelSetup = hasCompletedModelSetup,
                    isModelInstalled = isModelInstalled,
                )
            ) {
                InitialSetupDestination.ENABLE_KEYBOARD -> {
                    navigateSafely(R.id.enableKeyboardFragment)
                }

                InitialSetupDestination.MODEL_DOWNLOAD -> {
                    navigateSafely(
                        R.id.modelDownloadFragment,
                        bundleOf(ModelDownloadFragment.ARG_IS_INITIAL_SETUP to true),
                    )
                }

                InitialSetupDestination.SETTING_HOME -> Unit
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun renderAllSections() {
        val context = requireContext()
        binding.settingHomeManagementList.removeAllViews()
        SettingDestinations.management(context).forEach { destination ->
            binding.settingHomeManagementList.addView(createRow(destination))
        }

        binding.settingHomeCategoryList.removeAllViews()
        SettingDestinations.basicCategories(context).forEach { destination ->
            binding.settingHomeCategoryList.addView(createRow(destination))
        }

        binding.settingHomeOtherList.removeAllViews()
        SettingDestinations.otherCategories(context).forEach { destination ->
            binding.settingHomeOtherList.addView(createRow(destination))
        }
    }

    private fun createRow(destination: SettingDestination): View {
        val context = requireContext()
        val title = destination.title
        val summary = currentSummary(destination)
        val card = MaterialCardView(context).apply {
            radius = dp(10).toFloat()
            strokeWidth = dp(1)
            setStrokeColor(resolveColor(MaterialR.attr.colorOutline))
            setCardBackgroundColor(resolveColor(MaterialR.attr.colorSurface))
            isClickable = true
            isFocusable = true
            foreground = selectableItemBackground(context)
            contentDescription = "$title. $summary"
            setOnClickListener { navigateTo(destination) }
        }

        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(12), dp(12), dp(12))
            minimumHeight = dp(68)
        }

        row.addView(
            ImageView(context).apply {
                setImageResource(destination.iconRes)
                imageTintList = ColorStateList.valueOf(resolveColor(AppCompatR.attr.colorPrimary))
            },
            LinearLayout.LayoutParams(dp(26), dp(26))
        )

        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        textColumn.addView(
            TextView(context).apply {
                text = title
                setTextColor(resolveColor(MaterialR.attr.colorOnSurface))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 2
            }
        )
        textColumn.addView(
            TextView(context).apply {
                text = summary
                setTextColor(resolveColor(MaterialR.attr.colorOnSurfaceVariant))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                maxLines = 2
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
            }
        )

        row.addView(
            textColumn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(14)
            }
        )
        row.addView(
            ImageView(context).apply {
                setImageResource(CoreR.drawable.baseline_arrow_right_24)
                imageTintList =
                    ColorStateList.valueOf(resolveColor(MaterialR.attr.colorOnSurfaceVariant))
            },
            LinearLayout.LayoutParams(dp(22), dp(22))
        )

        card.addView(row)
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(8)
        }
        return card
    }

    private fun navigateTo(destination: SettingDestination) {
        val destinationId = SettingDestinations.destinationId(destination.destination) ?: return
        val args = SettingDestinations.highlightPreferenceKey(destination.destination)?.let { key ->
            bundleOf(CommonPreferenceFragment.ARG_HIGHLIGHT_PREFERENCE_KEY to key)
        }
        navigateSafely(destinationId, args)
    }

    private fun currentSummary(destination: SettingDestination): String {
        return when (destination.key) {
            "setting_route_display" -> getString(
                R.string.setting_home_current_value,
                "${colorSchemeLabel(appPreference.theme_color_scheme)}・${themeModeLabel(appPreference.theme_mode)}",
            )

            else -> destination.summary
        }
    }

    private fun themeModeLabel(mode: String): String =
        when (JasmineThemePalettePolicy.normalizeMode(mode)) {
            JasmineThemePalettePolicy.MODE_LIGHT -> getString(R.string.theme_light)
            JasmineThemePalettePolicy.MODE_DARK -> getString(R.string.theme_dark)
            else -> getString(R.string.theme_default)
        }

    private fun colorSchemeLabel(colorScheme: String): String =
        when (JasmineThemePalettePolicy.normalizeColorScheme(colorScheme)) {
            JasmineThemePalettePolicy.COLOR_SCHEME_MONOCHROME ->
                getString(R.string.theme_color_monochrome)

            else -> getString(R.string.theme_color_jasmine)
        }

    private fun initializeRomajiDataIfNeeded() {
        val romajiMapUpdated = appPreference.romaji_map_data_version
        lifecycleScope.launch(Dispatchers.IO) {
            if (romajiMapUpdated == 0) {
                romajiMapRepository.updateDefaultMap()
                appPreference.romaji_map_data_version = 1
            }
        }
    }

    private fun isKeyboardBoardEnabled(): Boolean? {
        val imm = ContextCompat.getSystemService(requireContext(), InputMethodManager::class.java)
        return imm?.enabledInputMethodList?.any { it.packageName == requireContext().packageName }
    }

    private fun selectableItemBackground(context: Context) =
        TypedValue().let { value ->
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
            AppCompatResources.getDrawable(context, value.resourceId)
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
