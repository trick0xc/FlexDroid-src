package app.djzrevamp.wa.data.features

import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin facade above [FeaturePreferences]. Exists so callers depend on an
 * interface instead of the DataStore wrapper directly — simplifies tests
 * and lets us plug in the LSPosed remote-prefs channel later.
 */
@Singleton
class FeatureRepository @Inject constructor(
    private val prefs: FeaturePreferences,
) {
    fun observeAll(): Flow<Map<Feature, Boolean>> = prefs.observe()
    fun observe(feature: Feature): Flow<Boolean> = prefs.observe(feature)
    suspend fun set(feature: Feature, enabled: Boolean) = prefs.set(feature, enabled)
    suspend fun toggle(feature: Feature) = prefs.toggle(feature)
}
