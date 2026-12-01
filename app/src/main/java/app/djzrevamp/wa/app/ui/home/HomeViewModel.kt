package app.djzrevamp.wa.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.djzrevamp.wa.data.features.FeaturePage
import app.djzrevamp.wa.data.features.FeatureRepository
import app.djzrevamp.wa.data.module.ModuleStatus
import app.djzrevamp.wa.data.module.ModuleStatusRepository
import app.djzrevamp.wa.data.root.RootLoader
import app.djzrevamp.wa.data.root.RootLoaderDetector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val moduleStatus: ModuleStatus = ModuleStatus.Unavailable,
    val enabledCount: Int = 0,
    val detectedLoaders: List<RootLoader> = emptyList(),
    val pages: List<FeaturePage> = FeaturePage.entries,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val features: FeatureRepository,
    private val moduleStatus: ModuleStatusRepository,
    private val rootDetector: RootLoaderDetector,
) : ViewModel() {

    private val _loaders = MutableStateFlow<List<RootLoader>>(emptyList())

    val state: StateFlow<HomeUiState> =
        features.observeAll()
            .map { map -> map.count { it.value } }
            .combineThree(moduleStatus.state, _loaders) { enabled, status, loaders ->
                HomeUiState(
                    moduleStatus = status,
                    enabledCount = enabled,
                    detectedLoaders = loaders,
                )
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState())

    init {
        refresh()
    }

    fun refresh() {
        moduleStatus.refresh()
        viewModelScope.launch { _loaders.value = rootDetector.installed() }
    }
}

private fun <A, B, C, R> kotlinx.coroutines.flow.Flow<A>.combineThree(
    b: kotlinx.coroutines.flow.Flow<B>,
    c: kotlinx.coroutines.flow.Flow<C>,
    block: (A, B, C) -> R,
): kotlinx.coroutines.flow.Flow<R> = kotlinx.coroutines.flow.combine(this, b, c, block)
