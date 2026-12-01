package app.djzrevamp.wa.features.conversation.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.djzrevamp.wa.data.features.Feature
import app.djzrevamp.wa.data.features.FeatureRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ConversationViewModel @Inject constructor(
    private val repo: FeatureRepository,
) : ViewModel() {
    val state: StateFlow<Map<Feature, Boolean>> = repo.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    fun toggle(feature: Feature) { viewModelScope.launch { repo.toggle(feature) } }
}
