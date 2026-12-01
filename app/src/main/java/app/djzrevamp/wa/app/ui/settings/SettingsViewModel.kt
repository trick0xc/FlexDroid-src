package app.djzrevamp.wa.app.ui.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.djzrevamp.wa.data.theme.ColorSpec
import app.djzrevamp.wa.data.theme.ColorStyle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

data class SettingsUiState(
    val colorStyle: ColorStyle = ColorStyle.TonalSpot,
    val colorSpec: ColorSpec = ColorSpec.Spec2025,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val ctx: Context,
) : ViewModel() {

    private val store = ctx.settingsStore
    private val styleKey = stringPreferencesKey("color_style")
    private val specKey = stringPreferencesKey("color_spec")

    val state: StateFlow<SettingsUiState> = store.data
        .map { prefs ->
            SettingsUiState(
                colorStyle = prefs[styleKey]?.let { runCatching { ColorStyle.valueOf(it) }.getOrNull() }
                    ?: ColorStyle.TonalSpot,
                colorSpec = prefs[specKey]?.let { runCatching { ColorSpec.valueOf(it) }.getOrNull() }
                    ?: ColorSpec.Spec2025,
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SettingsUiState())

    fun setColorStyle(style: ColorStyle) {
        viewModelScope.launch { store.edit { it[styleKey] = style.name } }
    }

    fun setColorSpec(spec: ColorSpec) {
        viewModelScope.launch { store.edit { it[specKey] = spec.name } }
    }
}
