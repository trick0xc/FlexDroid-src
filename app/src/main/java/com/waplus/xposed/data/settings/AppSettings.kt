package com.waplus.xposed.data.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onStart

enum class ThemeMode { System, Light, Dark }

/** App-wide UI preferences — separate from the feature toggles file. */
class AppSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var themeMode: ThemeMode
        get() = ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.System.name) ?: ThemeMode.System.name)
        set(value) { prefs.edit().putString(KEY_THEME, value.name).apply() }

    var dynamicColor: Boolean
        get() = prefs.getBoolean(KEY_DYNAMIC, true)
        set(value) { prefs.edit().putBoolean(KEY_DYNAMIC, value).apply() }

    fun observe(): Flow<Snapshot> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            trySend(Snapshot(themeMode, dynamicColor))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
        .onStart { emit(Snapshot(themeMode, dynamicColor)) }
        .distinctUntilChanged()

    data class Snapshot(val themeMode: ThemeMode, val dynamicColor: Boolean)

    companion object {
        private const val FILE = "waplus_settings"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_DYNAMIC = "dynamic_color"
    }
}
