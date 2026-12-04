package net.pakutoma.jasmine.ng_word.ui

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
import android.widget.EditText
import android.widget.Toast
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.core.view.isGone
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.databinding.FragmentNgWordBinding
import net.pakutoma.jasmine.ng_word.adapter.NgWordAdapter
import net.pakutoma.jasmine.ng_word.database.NgWord
import net.pakutoma.jasmine.setting_activity.AppPreference

@AndroidEntryPoint
class NgWordFragment : Fragment() {

    private val viewModel: NgWordViewModel by viewModels()

    @Inject
    lateinit var appPreference: AppPreference

    private var _binding: FragmentNgWordBinding? = null
    private val binding get() = _binding!!
    private lateinit var ngWordAdapter: NgWordAdapter
    private var allNgWords: List<NgWord> = emptyList()
    private var ngWordSearchQuery: String = ""

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNgWordBinding.inflate(inflater, container, false)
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
    }

    override fun onResume() {
        super.onResume()
        syncEnableToggle()
    }

    private fun setupEnableToggle() {
        syncEnableToggle()
        binding.switchNgWordEnable.setOnCheckedChangeListener { _, isChecked ->
            appPreference.ng_word_preference = isChecked
        }
        binding.rowNgWordEnable.setOnClickListener {
            binding.switchNgWordEnable.toggle()
        }
    }

    private fun syncEnableToggle() {
        val binding = _binding ?: return
        val enabled = appPreference.ng_word_preference ?: false
        if (binding.switchNgWordEnable.isChecked != enabled) {
            binding.switchNgWordEnable.isChecked = enabled
        }
    }

    private fun setupMenu() {
        val menuHost: MenuHost = requireActivity()
        menuHost.addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, inflater: MenuInflater) {
                inflater.inflate(R.menu.ng_word_menu, menu)
            }

            override fun onMenuItemSelected(item: MenuItem): Boolean {
                return when (item.itemId) {
                    R.id.action_delete_all -> {
                        showDeleteAllDialog()
                        true
                    }

                    android.R.id.home -> {
                        findNavController().popBackStack()
                    }

                    else -> false
                }
            }
        }, viewLifecycleOwner, Lifecycle.State.RESUMED)
    }

    private fun showDeleteAllDialog() {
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

    private fun setupSearch() {
        binding.editTextSearchNgWord.addTextChangedListener { text ->
            ngWordSearchQuery = text?.toString().orEmpty()
            applyNgWordFilter()
        }
    }

    private fun setupListeners() {
        binding.fabAddNgWord.setOnClickListener {
            val cv = binding.cardViewAddNgWord
            cv.isGone = !cv.isGone
            if (!cv.isGone) {
                binding.fabAddNgWord.setImageResource(net.pakutoma.jasmine.core.R.drawable.remove)
                binding.editTextTango.requestFocus()
                (context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.showSoftInput(binding.editTextTango, InputMethodManager.SHOW_IMPLICIT)
            } else {
                binding.fabAddNgWord.setImageResource(android.R.drawable.ic_input_add)
                hideKeyboardAndClearFocus()
            }
        }
        binding.buttonAddNgWord.setOnClickListener {
            addNgWord()
        }
    }

    private fun addNgWord() {
        val yomi = binding.editTextYomi.text.toString().trim()
        val tango = binding.editTextTango.text.toString().trim()
        if (yomi.isEmpty() || tango.isEmpty()) {
            Toast.makeText(
                context,
                getString(R.string.enter_word_and_yomi_string),
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        binding.buttonAddNgWord.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (viewModel.insert(yomi, tango)) {
                    NgWordInsertResult.Inserted -> {
                        val currentBinding = _binding ?: return@launch
                        Toast.makeText(
                            context,
                            formatRegisteredMessage(
                                tango,
                                getString(R.string.is_registered_string),
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                        currentBinding.editTextYomi.text?.clear()
                        currentBinding.editTextTango.text?.clear()
                        hideKeyboardAndClearFocus()
                        currentBinding.cardViewAddNgWord.isGone = true
                        currentBinding.fabAddNgWord.setImageResource(android.R.drawable.ic_input_add)
                    }

                    NgWordInsertResult.Duplicate -> {
                        Toast.makeText(
                            context,
                            getString(R.string.duplicate_item_exists),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } finally {
                _binding?.buttonAddNgWord?.isEnabled = true
            }
        }
    }

    private fun setupRecyclerView() {
        ngWordAdapter = NgWordAdapter { ng ->
            showEditDialog(ng)
        }
        binding.recyclerViewNgWords.adapter = ngWordAdapter
        binding.ngWordFastScroller.attachToRecyclerView(binding.recyclerViewNgWords)
    }

    private fun observeViewModel() {
        viewModel.allNgWords.observe(viewLifecycleOwner) { list ->
            allNgWords = list.orEmpty()
            applyNgWordFilter()
        }
    }

    private fun applyNgWordFilter() {
        val binding = _binding ?: return
        val filtered = filterNgWords(allNgWords, ngWordSearchQuery)
        ngWordAdapter.submitList(filtered)
        binding.recyclerViewNgWords.post {
            _binding?.ngWordFastScroller?.invalidate()
        }
    }

    private fun showEditDialog(item: NgWord) {
        val v = layoutInflater.inflate(R.layout.dialog_edit_ng_word, null)
        val etYomi = v.findViewById<EditText>(R.id.edit_text_yomi_dialog)
        val etTango = v.findViewById<EditText>(R.id.edit_text_tango_dialog)
        etYomi.setText(item.yomi)
        etTango.setText(item.tango)

        AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.edit_ng_word_dialog_title))
            .setView(v)
            .setPositiveButton(getString(R.string.save_string)) { _, _ ->
                val newY = etYomi.text.toString().trim()
                val newT = etTango.text.toString().trim()
                if (newY.isNotEmpty() && newT.isNotEmpty()) {
                    viewModel.update(item.copy(yomi = newY, tango = newT))
                }
            }
            .setNeutralButton(getString(R.string.delete_string)) { _, _ ->
                viewModel.delete(item)
            }
            .setNegativeButton(getString(R.string.cancel_string), null)
            .show()
    }

    private fun hideKeyboardAndClearFocus() {
        (context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(view?.windowToken, 0)
        view?.clearFocus()
    }

    override fun onDestroyView() {
        binding.ngWordFastScroller.detachFromRecyclerView()
        super.onDestroyView()
        _binding = null
    }

    companion object {
        internal fun formatRegisteredMessage(
            tango: String,
            registeredSuffix: String,
        ): String = "「$tango」$registeredSuffix"

        internal fun filterNgWords(
            words: List<NgWord>,
            rawQuery: String,
        ): List<NgWord> {
            val query = rawQuery.trim()
            if (query.isEmpty()) return words
            return words
                .filter {
                    it.tango.contains(query, ignoreCase = true) ||
                        it.yomi.contains(query, ignoreCase = true)
                }
                .sortedWith(
                    compareBy<NgWord> { ngWordSearchRank(it, query) }
                        .thenBy { ngWordMatchedLength(it, query) }
                        .thenBy { it.yomi }
                        .thenBy { it.tango }
                )
        }

        private fun ngWordSearchRank(word: NgWord, query: String): Int = when {
            word.tango.equals(query, ignoreCase = true) ||
                word.yomi.equals(query, ignoreCase = true) -> 0

            word.tango.startsWith(query, ignoreCase = true) ||
                word.yomi.startsWith(query, ignoreCase = true) -> 1

            else -> 2
        }

        private fun ngWordMatchedLength(word: NgWord, query: String): Int =
            sequenceOf(word.yomi, word.tango)
                .filter { it.contains(query, ignoreCase = true) }
                .minOfOrNull { it.length } ?: Int.MAX_VALUE
    }
}
