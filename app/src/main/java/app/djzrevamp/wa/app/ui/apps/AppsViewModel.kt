package app.djzrevamp.wa.app.ui.apps

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.djzrevamp.wa.data.apps.InstalledAppsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AppsUiState(
    val loading: Boolean = true,
    val query: String = "",
    val showSystem: Boolean = false,
    val entries: List<InstalledAppsRepository.Entry> = emptyList(),
    val selected: Set<String> = emptySet(),
)

@HiltViewModel
class AppsViewModel @Inject constructor(
    private val repo: InstalledAppsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(AppsUiState())
    val state: StateFlow<AppsUiState> = _state.asStateFlow()

    init { reload() }

    fun reload() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val entries = repo.load(includeSystem = _state.value.showSystem)
            _state.update { it.copy(loading = false, entries = entries) }
        }
    }

    fun setQuery(q: String) = _state.update { it.copy(query = q) }

    fun setShowSystem(enabled: Boolean) {
        _state.update { it.copy(showSystem = enabled) }
        reload()
    }

    fun toggle(pkg: String) = _state.update {
        val next = if (pkg in it.selected) it.selected - pkg else it.selected + pkg
        it.copy(selected = next)
    }
}
