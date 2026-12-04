package net.pakutoma.jasmine.ng_word.ui

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import net.pakutoma.jasmine.ng_word.database.NgWord
import net.pakutoma.jasmine.repository.NgWordRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NgWordViewModel @Inject constructor(
    private val repo: NgWordRepository
) : ViewModel() {

    private val _allNgWords = MutableLiveData<List<NgWord>>()
    val allNgWords: LiveData<List<NgWord>> = _allNgWords

    init {
        loadAll()
    }

    private fun loadAll() {
        viewModelScope.launch {
            refreshAll()
        }
    }

    private suspend fun refreshAll() {
        _allNgWords.value = repo.getAllNgWords()
    }

    suspend fun insert(yomi: String, tango: String): NgWordInsertResult {
        if (!repo.addNgWord(yomi, tango)) {
            return NgWordInsertResult.Duplicate
        }
        refreshAll()
        return NgWordInsertResult.Inserted
    }

    fun insertAll(list: List<NgWord>) {
        viewModelScope.launch {
            list.forEach { repo.addNgWord(it.yomi, it.tango) }
            loadAll()
        }
    }

    fun update(item: NgWord) {
        viewModelScope.launch {
            repo.removeNgWord(item)
            repo.addNgWord(item.yomi, item.tango)
            loadAll()
        }
    }

    fun delete(item: NgWord) {
        viewModelScope.launch {
            repo.removeNgWord(item)
            loadAll()
        }
    }

    fun deleteAll() {
        viewModelScope.launch {
            repo.clearAll()
            loadAll()
        }
    }
}

enum class NgWordInsertResult {
    Inserted,
    Duplicate,
}
