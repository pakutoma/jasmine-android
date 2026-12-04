package net.pakutoma.jasmine.setting_activity.ui.user_dictionary

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.Toast
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.core.view.isGone
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.databinding.FragmentUserDictionaryBinding
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.user_dictionary.adapter.UserWordAdapter
import net.pakutoma.jasmine.user_dictionary.database.UserWord

@AndroidEntryPoint
class UserDictionaryFragment : Fragment() {

    private val viewModel: UserDictionaryViewModel by viewModels()

    @Inject
    lateinit var appPreference: AppPreference

    private var _binding: FragmentUserDictionaryBinding? = null
    private val binding get() = _binding!!
    private lateinit var userWordAdapter: UserWordAdapter
    private var allUserWords: List<UserWord> = emptyList()
    private var userDictionarySearchQuery: String = ""

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentUserDictionaryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupEnableToggle()
        setupMenu()
        setupRecyclerView()
        setupSearch()
        setupListeners()
        observeViewModel()
        setupSpinner()
        resetInputFields()
    }

    override fun onResume() {
        super.onResume()
        syncEnableToggle()
    }

    private fun setupEnableToggle() {
        syncEnableToggle()
        binding.switchUserDictionaryEnable.setOnCheckedChangeListener { _, isChecked ->
            appPreference.user_dictionary_preference = isChecked
        }
        binding.rowUserDictionaryEnable.setOnClickListener {
            binding.switchUserDictionaryEnable.toggle()
        }
    }

    private fun syncEnableToggle() {
        val binding = _binding ?: return
        val enabled = appPreference.user_dictionary_preference ?: true
        if (binding.switchUserDictionaryEnable.isChecked != enabled) {
            binding.switchUserDictionaryEnable.isChecked = enabled
        }
    }

    private fun setupMenu() {
        val menuHost: MenuHost = requireActivity()
        menuHost.addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menuInflater.inflate(R.menu.user_dictionary_menu, menu)
            }

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                return when (menuItem.itemId) {
                    R.id.action_delete_all -> {
                        showDeleteAllConfirmationDialog()
                        true
                    }

                    else -> false
                }
            }
        }, viewLifecycleOwner, Lifecycle.State.RESUMED)
    }

    private fun showDeleteAllConfirmationDialog() {
        AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.confirm_delete_title))
            .setMessage(getString(R.string.confirm_all_words_delete_message))
            .setPositiveButton(getString(R.string.delete_all)) { _, _ ->
                viewModel.deleteAll()
                Toast.makeText(
                    context,
                    getString(R.string.deleted_all_words_text),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(getString(R.string.cancel_string), null)
            .show()
    }

    private fun setupSpinner() {
        val adapter =
            ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, viewModel.posList)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerPosAdd.adapter = adapter
        binding.spinnerPosAdd.setSelection(viewModel.defaultPosIndex)
    }

    private fun setupRecyclerView() {
        userWordAdapter = UserWordAdapter { userWord ->
            showEditDialog(userWord)
        }
        binding.recyclerViewUserWords.adapter = userWordAdapter
        binding.userDictionaryFastScroller.attachToRecyclerView(binding.recyclerViewUserWords)
    }

    private fun setupSearch() {
        binding.editTextSearchUserDictionary.addTextChangedListener { text ->
            userDictionarySearchQuery = text?.toString().orEmpty()
            applyUserDictionaryFilter()
        }
    }

    private fun setupListeners() {
        binding.fabAddWord.setOnClickListener {
            val isCurrentlyGone = binding.cardViewAddWord.isGone
            binding.cardViewAddWord.isGone = !isCurrentlyGone

            if (!binding.cardViewAddWord.isGone) {
                binding.fabAddWord.setImageResource(net.pakutoma.jasmine.core.R.drawable.remove)
                binding.editTextWord.requestFocus()
                val imm =
                    context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(binding.editTextWord, InputMethodManager.SHOW_IMPLICIT)
            } else {
                binding.fabAddWord.setImageResource(android.R.drawable.ic_input_add)
                hideKeyboardAndClearFocus()
            }
        }

        binding.buttonAdd.setOnClickListener {
            addWord()
        }
    }

    private fun observeViewModel() {
        viewModel.allWords.observe(viewLifecycleOwner) { words ->
            words?.let {
                allUserWords = it
                applyUserDictionaryFilter()
            }
        }
    }

    private fun applyUserDictionaryFilter() {
        val binding = _binding ?: return
        val filteredWords = filterUserWords(allUserWords, userDictionarySearchQuery)
        userWordAdapter.submitList(filteredWords)
        binding.recyclerViewUserWords.post {
            _binding?.userDictionaryFastScroller?.invalidate()
        }
    }

    private fun addWord() {
        val word = binding.editTextWord.text.toString().trim()
        val reading = binding.editTextReading.text.toString().trim()

        if (word.isEmpty() || reading.isEmpty()) {
            Toast.makeText(
                context,
                getString(R.string.enter_word_and_yomi_string),
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val selectedPosIndex = binding.spinnerPosAdd.selectedItemPosition
            .takeIf { it in viewModel.posList.indices }
            ?: viewModel.defaultPosIndex

        val newUserWord =
            UserWord(
                word = word,
                reading = reading,
                posIndex = selectedPosIndex,
                posScore = UserDictionaryViewModel.DEFAULT_SCORE
            )
        viewModel.insert(newUserWord)

        Toast.makeText(
            context,
            "「$word${getString(R.string.is_registered_string)}",
            Toast.LENGTH_SHORT
        ).show()

        resetInputFields()

        binding.cardViewAddWord.isGone = true
        binding.fabAddWord.setImageResource(android.R.drawable.ic_input_add)
        hideKeyboardAndClearFocus()
    }

    private fun showEditDialog(userWord: UserWord) {
        val dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_edit_word, null)
        val editWord = dialogView.findViewById<EditText>(R.id.edit_text_word_dialog)
        val editReading = dialogView.findViewById<EditText>(R.id.edit_text_reading_dialog)
        val spinnerPosDialog = dialogView.findViewById<Spinner>(R.id.spinner_pos_dialog)

        val adapter =
            ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, viewModel.posList)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerPosDialog.adapter = adapter

        editWord.setText(userWord.word)
        editReading.setText(userWord.reading)
        val safePosIndex = userWord.posIndex.coerceIn(0, (viewModel.posList.size - 1).coerceAtLeast(0))
        spinnerPosDialog.setSelection(safePosIndex)

        AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.edit_word))
            .setView(dialogView)
            .setPositiveButton(getString(R.string.save_string)) { _, _ ->
                val updatedWord = editWord.text.toString().trim()
                val updatedReading = editReading.text.toString().trim()
                val updatedPosIndex = spinnerPosDialog.selectedItemPosition
                    .takeIf { it in viewModel.posList.indices }
                    ?: viewModel.defaultPosIndex

                if (updatedWord.isNotEmpty() && updatedReading.isNotEmpty()) {
                    val updatedUserWord = userWord.copy(
                        word = updatedWord,
                        reading = updatedReading,
                        posIndex = updatedPosIndex,
                        posScore = UserDictionaryViewModel.DEFAULT_SCORE
                    )
                    viewLifecycleOwner.lifecycleScope.launch {
                        when (viewModel.updateSafely(updatedUserWord)) {
                            UserWordUpdateResult.Updated -> {
                                Toast.makeText(
                                    context,
                                    getString(R.string.updated_string),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }

                            UserWordUpdateResult.Duplicate -> {
                                Toast.makeText(
                                    context,
                                    getString(R.string.user_dictionary_duplicate_entry),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }

                            UserWordUpdateResult.Error -> {
                                Toast.makeText(
                                    context,
                                    getString(R.string.update_failed),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.cancel_string), null)
            .setNeutralButton(getString(R.string.delete_string)) { _, _ ->
                AlertDialog.Builder(requireContext())
                    .setTitle(getString(R.string.confirm_delete_title))
                    .setMessage("「${userWord.word}」${getString(R.string.confirm_to_delete_text)}")
                    .setPositiveButton(getString(R.string.delete_string)) { _, _ ->
                        viewModel.delete(userWord.id)
                        Toast.makeText(
                            context,
                            getString(R.string.deleted_string),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    .setNegativeButton(getString(R.string.cancel_string), null)
                    .show()
            }
            .show()
    }

    private fun hideKeyboardAndClearFocus() {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view?.windowToken, 0)
        view?.clearFocus()
    }

    private fun resetInputFields() {
        binding.editTextWord.text?.clear()
        binding.editTextReading.text?.clear()
        if (viewModel.posList.isNotEmpty()) {
            binding.spinnerPosAdd.setSelection(viewModel.defaultPosIndex)
        }
    }

    override fun onDestroyView() {
        binding.userDictionaryFastScroller.detachFromRecyclerView()
        super.onDestroyView()
        _binding = null
    }

    companion object {
        internal fun filterUserWords(
            words: List<UserWord>,
            rawQuery: String,
        ): List<UserWord> {
            val query = rawQuery.trim()
            if (query.isEmpty()) return words
            return words
                .filter {
                    it.word.contains(query, ignoreCase = true) ||
                        it.reading.contains(query, ignoreCase = true)
                }
                .sortedWith(
                    compareBy<UserWord> { userWordSearchRank(it, query) }
                        .thenBy { userWordMatchedLength(it, query) }
                        .thenBy { it.reading }
                        .thenBy { it.word }
                )
        }

        private fun userWordSearchRank(userWord: UserWord, query: String): Int = when {
            userWord.word.equals(query, ignoreCase = true) ||
                userWord.reading.equals(query, ignoreCase = true) -> 0

            userWord.word.startsWith(query, ignoreCase = true) ||
                userWord.reading.startsWith(query, ignoreCase = true) -> 1

            else -> 2
        }

        private fun userWordMatchedLength(userWord: UserWord, query: String): Int =
            sequenceOf(userWord.reading, userWord.word)
                .filter { it.contains(query, ignoreCase = true) }
                .minOfOrNull { it.length } ?: Int.MAX_VALUE
    }
}
