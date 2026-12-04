package net.pakutoma.jasmine.setting_activity.ui.setting

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.jasmine_conversion.JasmineModelStorage
import net.pakutoma.jasmine.databinding.FragmentSettingSearchBinding
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.setting_activity.ui.model_download.ModelDownloadFragment

class SettingSearchFragment : Fragment() {

    private var _binding: FragmentSettingSearchBinding? = null
    private val binding get() = _binding!!

    private lateinit var searchableDestinations: List<SettingDestination>
    private lateinit var searchAdapter: SettingSearchAdapter
    private lateinit var settingCardEditorController: SettingCardEditorController

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingSearchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        settingCardEditorController = SettingCardEditorController(requireContext())
        searchableDestinations = SettingSearchIndex.searchable(requireContext())
        searchAdapter = SettingSearchAdapter(
            editorController = settingCardEditorController,
            onClick = ::handleSearchResultClick,
        )

        binding.settingSearchResultRecyclerView.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = searchAdapter
        }
        binding.settingSearchInput.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    renderResults(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) = Unit
            }
        )
        renderResults("")
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            renderResults(
                query = binding.settingSearchInput.text?.toString().orEmpty(),
                rebindVisibleItems = true,
            )
        }
    }

    override fun onDestroyView() {
        binding.settingSearchResultRecyclerView.adapter = null
        super.onDestroyView()
        _binding = null
    }

    private fun renderResults(
        query: String,
        rebindVisibleItems: Boolean = false,
    ) {
        val normalizedQuery = SettingSearchIndex.normalizeForSearch(query)
        val results = SettingSearchIndex.search(
            context = requireContext(),
            destinations = searchableDestinations,
            query = query,
        )
        searchAdapter.submitList(results) {
            if (rebindVisibleItems && _binding != null) {
                searchAdapter.notifyVisibleItemsChanged()
            }
        }

        when {
            normalizedQuery.isBlank() -> {
                binding.settingSearchResultLabel.isVisible = false
                showEmptyState(getString(R.string.setting_search_initial_empty))
            }

            results.isEmpty() -> {
                updateResultCount(0)
                showEmptyState(getString(R.string.setting_search_empty))
            }

            else -> {
                updateResultCount(results.size)
                binding.settingSearchEmptyText.isVisible = false
                binding.settingSearchResultRecyclerView.isVisible = true
            }
        }
    }

    private fun updateResultCount(count: Int) {
        val text = getString(R.string.setting_search_result_count, count)
        binding.settingSearchResultLabel.apply {
            isVisible = true
            this.text = text
            contentDescription = text
        }
    }

    private fun showEmptyState(message: String) {
        binding.settingSearchResultRecyclerView.isVisible = false
        binding.settingSearchEmptyText.apply {
            isVisible = true
            text = message
            contentDescription = message
        }
    }

    private fun navigateTo(destination: SettingDestination) {
        val destinationId = SettingDestinations.destinationId(destination.destination) ?: return
        val args = SettingDestinations.highlightPreferenceKey(destination.destination)?.let { key ->
            bundleOf(CommonPreferenceFragment.ARG_HIGHLIGHT_PREFERENCE_KEY to key)
        }
        navigateSafely(destinationId, args)
    }

    private fun handleSearchResultClick(destination: SettingDestination) {
        val target = destination.destination
        if (
            target is SettingDestinationType.SwitchPreference &&
            target.preferenceKey == AppPreference.JASMINE_CONVERSION_ENABLE_KEY &&
            !settingCardEditorController.readSwitchPreference(target) &&
            !JasmineModelStorage.isModelReady(JasmineModelStorage.modelDir(requireContext()))
        ) {
            AppPreference.jasmine_conversion_enable_preference = false
            navigateSafely(
                R.id.modelDownloadFragment,
                bundleOf(ModelDownloadFragment.ARG_ENABLE_CONVERSION_ON_COMPLETE to true),
            )
            return
        }
        if (
            target is SettingDestinationType.SwitchPreference &&
            target.preferenceKey == AppPreference.JASMINE_PREDICTION_ENABLE_KEY &&
            !settingCardEditorController.isJasminePredictionAvailable()
        ) {
            navigateTo(destination)
            return
        }
        val handled = settingCardEditorController.handleClick(destination) {
            searchAdapter.notifyDestinationChanged(destination)
            if (
                target is SettingDestinationType.SwitchPreference &&
                target.preferenceKey == AppPreference.JASMINE_CONVERSION_ENABLE_KEY
            ) {
                searchAdapter.notifyDestinationKeyChanged(AppPreference.JASMINE_PREDICTION_ENABLE_KEY)
            }
        }
        if (!handled) {
            navigateTo(destination)
        }
    }
}
