package com.waplus.xposed.data.features

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * SharedPreferences-backed feature toggles.
 *
 * MODE_WORLD_READABLE is deprecated on modern Android but Xposed/LSPosed
 * specifically expects it: the hooked app process reads these same values
 * through `XSharedPreferences`. LSPosed forces the file world-readable for
 * modules regardless of the API warning, so it's safe here.
 */
class FeaturePreferences(context: Context) {

    @SuppressLint("WorldReadableFiles")
    private val prefs: SharedPreferences = try {
        context.getSharedPreferences(FILE, Context.MODE_WORLD_READABLE)
    } catch (_: SecurityException) {
        // Not running under Xposed — fall back to private mode so the app itself still works.
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    fun isEnabled(feature: Feature): Boolean =
        prefs.getBoolean(feature.key, feature.defaultEnabled)

    fun enabledSnapshot(): Map<Feature, Boolean> =
        Feature.entries.associateWith { isEnabled(it) }

    fun set(feature: Feature, enabled: Boolean) {
        prefs.edit().putBoolean(feature.key, enabled).apply()
    }

    fun toggle(feature: Feature) {
        set(feature, !isEnabled(feature))
    }

    fun resetAll() {
        prefs.edit().clear().apply()
    }

    fun observe(feature: Feature): Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == feature.key) trySend(isEnabled(feature))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
        .onStart { emit(isEnabled(feature)) }
        .distinctUntilChanged()

    fun observeAll(): Flow<Map<Feature, Boolean>> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(enabledSnapshot())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
        .onStart { emit(enabledSnapshot()) }
        .map { it.toMap() }

    companion object {
        const val FILE = "waplus_features"
    }
}
