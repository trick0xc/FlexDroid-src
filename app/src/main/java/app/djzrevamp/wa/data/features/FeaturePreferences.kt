package app.djzrevamp.wa.data.features

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.featureStore: DataStore<Preferences> by preferencesDataStore(name = "features")

@Singleton
class FeaturePreferences @Inject constructor(
    @ApplicationContext private val ctx: Context,
) {
    private val store = ctx.featureStore

    fun observe(): Flow<Map<Feature, Boolean>> = store.data.map { prefs ->
        Feature.entries.associateWith { prefs[keyFor(it)] ?: false }
    }

    fun observe(feature: Feature): Flow<Boolean> = store.data.map { it[keyFor(feature)] ?: false }

    suspend fun set(feature: Feature, enabled: Boolean) {
        store.edit { it[keyFor(feature)] = enabled }
    }

    suspend fun toggle(feature: Feature) {
        store.edit { prefs ->
            val k = keyFor(feature)
            prefs[k] = !(prefs[k] ?: false)
        }
    }

    private fun keyFor(f: Feature) = booleanPreferencesKey("feature:${f.key}")
}
