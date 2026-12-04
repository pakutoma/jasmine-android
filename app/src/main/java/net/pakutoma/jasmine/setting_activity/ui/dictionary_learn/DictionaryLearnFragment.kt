package net.pakutoma.jasmine.setting_activity.ui.dictionary_learn

import android.os.Bundle
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.core.view.isVisible
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.textfield.TextInputEditText
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.databinding.FragmentLearnDictionaryBinding
import net.pakutoma.jasmine.learning.adapter.LearnDictionaryAdapter
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.LearnUpdateResult
import net.pakutoma.jasmine.setting_activity.AppPreference

@AndroidEntryPoint
class DictionaryLearnFragment : Fragment() {

    private var _binding: FragmentLearnDictionaryBinding? = null
    private val binding get() = _binding!!

    @Inject
    lateinit var learnRepository: LearnRepository

    @Inject
    lateinit var appPreference: AppPreference

    @Inject
    lateinit var kanaKanjiEngine: KanaKanjiEngine

    private lateinit var learnDictionaryAdapter: LearnDictionaryAdapter
    private var allLearnItems: List<LearnEntity> = emptyList()
    private var learnSearchQuery: String = ""

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLearnDictionaryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupEnableToggle()
        setupMenu()
        setupRecyclerView()
        setupSearch()
        observeDictionaryData()
    }

    override fun onResume() {
        super.onResume()
        syncEnableToggle()
    }

    private fun setupEnableToggle() {
        syncEnableToggle()
        binding.switchLearnDictionaryEnable.setOnCheckedChangeListener { _, isChecked ->
            appPreference.learn_dictionary_preference = isChecked
        }
        binding.rowLearnDictionaryEnable.setOnClickListener {
            binding.switchLearnDictionaryEnable.toggle()
        }
    }

    private fun syncEnableToggle() {
        val binding = _binding ?: return
        val enabled = appPreference.learn_dictionary_preference ?: true
        if (binding.switchLearnDictionaryEnable.isChecked != enabled) {
            binding.switchLearnDictionaryEnable.isChecked = enabled
        }
    }

    private fun setupMenu() {
        val menuHost: MenuHost = requireActivity()
        menuHost.addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menuInflater.inflate(R.menu.learn_dictionary_menu, menu)
            }

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                return when (menuItem.itemId) {
                    R.id.action_delete_all_learn -> {
                        showDeleteAllConfirmationDialog()
                        true
                    }

                    else -> false
                }
            }
        }, viewLifecycleOwner, Lifecycle.State.RESUMED)
    }

    private fun setupRecyclerView() {
        learnDictionaryAdapter = LearnDictionaryAdapter { entry ->
            showEditDeleteDialog(entry)
        }
        binding.learnDictionaryRecyclerView.apply {
            layoutManager = LinearLayoutManager(context)
            adapter = learnDictionaryAdapter
        }
        binding.learnDictionaryFastScroller.attachToRecyclerView(binding.learnDictionaryRecyclerView)
    }

    private fun setupSearch() {
        binding.editTextSearchLearnDictionary.addTextChangedListener { text ->
            learnSearchQuery = text?.toString().orEmpty()
            applyLearnDictionaryFilter()
        }
    }

    private fun observeDictionaryData() {
        viewLifecycleOwner.lifecycleScope.launch {
            learnRepository.all().collectLatest { data ->
                allLearnItems = sortLearnEntries(data)
                applyLearnDictionaryFilter()
            }
        }
    }

    private fun applyLearnDictionaryFilter() {
        val binding = _binding ?: return
        val filteredItems = filterLearnEntries(allLearnItems, learnSearchQuery)
        learnDictionaryAdapter.submitList(filteredItems)
        binding.learnDictionaryRecyclerView.post {
            _binding?.learnDictionaryFastScroller?.invalidate()
        }
    }

    private fun showDeleteAllConfirmationDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.reset_learning_dictionary_dialog_title))
            .setMessage(getString(R.string.reset_learning_dictionary_dialog_message))
            .setPositiveButton(getString(R.string.delete_all)) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch { deleteAll() }
            }
            .setNegativeButton(getString(R.string.cancel_string), null)
            .show()
    }

    private fun showEditDeleteDialog(entry: LearnEntity) {
        viewLifecycleOwner.lifecycleScope.launch {
            val entity = learnRepository.findLearnDataByInputAndOutput(entry.input, entry.out)
            if (entity == null) {
                Toast.makeText(
                    context,
                    getString(R.string.data_not_found_string),
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }

            val context = requireContext()
            val dialogView =
                LayoutInflater.from(context).inflate(R.layout.dialog_edit_learn_entry, null)
            val editTextYomi = dialogView.findViewById<TextInputEditText>(R.id.edit_text_input)
            val editTextTango = dialogView.findViewById<TextInputEditText>(R.id.edit_text_output)

            editTextYomi.setText(entity.input)
            editTextTango.setText(entity.out)

            val dialog = AlertDialog.Builder(context)
                .setTitle(getString(R.string.learn_dictionary_edit_dialog_title))
                .setView(dialogView)
                .setPositiveButton(getString(R.string.save_string)) { _, _ ->
                    val newInput = editTextYomi.text.toString().trim()
                    val newOutput = editTextTango.text.toString().trim()

                    if (newInput.isNotBlank() && newOutput.isNotBlank()) {
                        updateLearnData(entity, newInput, newOutput)
                    }
                }
                .setNegativeButton(getString(R.string.cancel_string), null)
                .setNeutralButton(getString(R.string.delete_string)) { _, _ ->
                    showConfirmationDialog(
                        message = buildSpannableMessage(
                            getString(R.string.word_edit_text_title),
                            entity.out
                        ),
                        positiveAction = { deleteByInputAndOutput(entity.input, entity.out) }
                    )
                }
                .show()

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setTextColor(
                    ContextCompat.getColor(
                        context,
                        net.pakutoma.jasmine.core.R.color.enter_key_bg
                    )
                )
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                .setTextColor(
                    ContextCompat.getColor(
                        context,
                        net.pakutoma.jasmine.core.R.color.main_text_color
                    )
                )
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setTextColor(
                    ContextCompat.getColor(
                        context,
                        net.pakutoma.jasmine.core.R.color.main_text_color
                    )
                )
        }
    }

    private fun updateLearnData(
        originalEntity: LearnEntity,
        newInput: String,
        newOutput: String,
    ) {
        viewLifecycleOwner.lifecycleScope.launch {
            binding.progressBarLearnDictionaryFragment.isVisible = true
            val isKnownWord = withContext(Dispatchers.IO) {
                if (!kanaKanjiEngine.isInitialOptionalDictionaryStateLoaded()) {
                    runCatching { kanaKanjiEngine.initializeOptionalDictionaryStateFromCurrentSources() }
                }
                kanaKanjiEngine.isKnownDictionaryWord(newInput, newOutput)
            }
            val changed = originalEntity.input != newInput || originalEntity.out != newOutput
            val updatedEntity = originalEntity.copy(
                input = newInput,
                out = newOutput,
                leftId = if (changed) null else originalEntity.leftId,
                rightId = if (changed) null else originalEntity.rightId,
                posPairs = if (changed) null else originalEntity.posPairs,
                isKnownWord = isKnownWord,
            )
            when (learnRepository.updateSafely(updatedEntity)) {
                LearnUpdateResult.Updated -> {
                    Toast.makeText(context, getString(R.string.updated_string), Toast.LENGTH_SHORT)
                        .show()
                }

                LearnUpdateResult.Duplicate -> {
                    Toast.makeText(
                        context,
                        getString(R.string.duplicate_item_exists),
                        Toast.LENGTH_SHORT
                    ).show()
                }

                LearnUpdateResult.Error -> {
                    Toast.makeText(context, getString(R.string.update_failed), Toast.LENGTH_SHORT)
                        .show()
                }
            }
            _binding?.progressBarLearnDictionaryFragment?.isVisible = false
        }
    }

    private fun showConfirmationDialog(
        message: CharSequence, positiveAction: suspend () -> Unit
    ) {
        val dialog =
            AlertDialog.Builder(requireContext()).setTitle(getString(R.string.confirm_delete_title))
                .setMessage(message)
                .setPositiveButton(getString(R.string.yes_string)) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        binding.progressBarLearnDictionaryFragment.isVisible = true
                        positiveAction()
                        binding.progressBarLearnDictionaryFragment.isVisible = false
                    }
                }.setNegativeButton(getString(R.string.no_string), null).show()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    net.pakutoma.jasmine.core.R.color.enter_key_bg
                )
            )
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            .setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    net.pakutoma.jasmine.core.R.color.main_text_color
                )
            )
    }

    private fun buildSpannableMessage(prefix: String, content: String): SpannableStringBuilder {
        return SpannableStringBuilder().append(prefix).append(
            content, ForegroundColorSpan(
                ContextCompat.getColor(
                    requireContext(),
                    net.pakutoma.jasmine.core.R.color.enter_key_bg
                )
            ), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        ).append(getString(R.string.confirm_delete_message))
    }

    private suspend fun deleteByInputAndOutput(input: String, output: String) {
        learnRepository.deleteByInputAndOutput(input = input, output = output)
    }

    private suspend fun deleteAll() {
        learnRepository.deleteAll()
    }

    override fun onDestroyView() {
        binding.learnDictionaryFastScroller.detachFromRecyclerView()
        super.onDestroyView()
        _binding = null
    }

    companion object {
        internal fun sortLearnEntries(entries: List<LearnEntity>): List<LearnEntity> =
            entries.sortedWith(
                compareBy<LearnEntity> { it.input }
                    .thenByDescending { it.isPhrase }
                    .thenBy { it.score }
                    .thenByDescending { it.lastUsedAt }
                    .thenBy { it.out }
            )

        internal fun filterLearnEntries(
            entries: List<LearnEntity>,
            rawQuery: String,
        ): List<LearnEntity> {
            val query = rawQuery.trim()
            if (query.isEmpty()) return entries
            return entries
                .filter {
                    it.input.contains(query, ignoreCase = true) ||
                        it.out.contains(query, ignoreCase = true)
                }
                .sortedWith(
                    compareBy<LearnEntity> { learnEntrySearchRank(it, query) }
                        .thenBy { learnEntryMatchedLength(it, query) }
                        .thenBy { it.input }
                        .thenByDescending { it.isPhrase }
                        .thenBy { it.score }
                        .thenByDescending { it.lastUsedAt }
                        .thenBy { it.out }
                )
        }

        private fun learnEntrySearchRank(entry: LearnEntity, query: String): Int = when {
            entry.input.equals(query, ignoreCase = true) ||
                entry.out.equals(query, ignoreCase = true) -> 0

            entry.input.startsWith(query, ignoreCase = true) ||
                entry.out.startsWith(query, ignoreCase = true) -> 1

            else -> 2
        }

        private fun learnEntryMatchedLength(entry: LearnEntity, query: String): Int =
            sequenceOf(entry.input, entry.out)
                .filter { it.contains(query, ignoreCase = true) }
                .minOfOrNull { it.length } ?: Int.MAX_VALUE
    }
}
