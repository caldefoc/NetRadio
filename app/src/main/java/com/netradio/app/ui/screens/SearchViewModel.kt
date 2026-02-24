package com.netradio.app.ui.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.netradio.app.data.RadioRepository
import com.netradio.app.data.Station
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val results: List<Station> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

class SearchViewModel(
    private val repository: RadioRepository = RadioRepository()
): ViewModel() {
    private val queryState = MutableStateFlow("")
    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    init {
        observeQuery()
    }

    fun onQueryChange(value: String) {
        _uiState.value = _uiState.value.copy(query = value)
        queryState.value = value
    }

    fun submitSearch() {
        val q = _uiState.value.query
        if (q.length < 2) {
            _uiState.value = _uiState.value.copy(results = emptyList(), loading = false, error = null)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(loading = true, error = null)
            runCatching { repository.searchByName(q) }
                .onSuccess { res -> _uiState.value = _uiState.value.copy(results = res, loading = false) }
                .onFailure { e -> _uiState.value = _uiState.value.copy(error = e.message ?: "Error", loading = false) }
        }
    }

    @OptIn(FlowPreview::class)
    private fun observeQuery() {
        viewModelScope.launch(Dispatchers.IO) {
            queryState
                .debounce(400)
                .distinctUntilChanged()
                .collect { q ->
                    if (q.length < 2) {
                        _uiState.value = _uiState.value.copy(results = emptyList(), loading = false, error = null)
                        return@collect
                    }
                    _uiState.value = _uiState.value.copy(loading = true, error = null)
                    runCatching { repository.searchByName(q) }
                        .onSuccess { res -> _uiState.value = _uiState.value.copy(results = res, loading = false) }
                        .onFailure { e -> _uiState.value = _uiState.value.copy(error = e.message ?: "Error", loading = false) }
                }
        }
    }
}
