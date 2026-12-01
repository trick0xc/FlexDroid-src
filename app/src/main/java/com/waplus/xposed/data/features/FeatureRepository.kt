package com.waplus.xposed.data.features

import kotlinx.coroutines.flow.Flow

/**
 * Tiny facade over [FeaturePreferences] — the UI depends on this interface
 * so we could swap in a different storage (e.g. encrypted prefs, remote
 * channel) later without touching ViewModels.
 */
class FeatureRepository(private val prefs: FeaturePreferences) {
    fun observeAll(): Flow<Map<Feature, Boolean>> = prefs.observeAll()
    fun observe(feature: Feature): Flow<Boolean> = prefs.observe(feature)
    fun isEnabled(feature: Feature): Boolean = prefs.isEnabled(feature)
    fun set(feature: Feature, enabled: Boolean) = prefs.set(feature, enabled)
    fun toggle(feature: Feature) = prefs.toggle(feature)
    fun resetAll() = prefs.resetAll()
}
