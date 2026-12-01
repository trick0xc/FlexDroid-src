package com.waplus.xposed.xposed

import android.content.SharedPreferences
import com.waplus.xposed.BuildConfig
import com.waplus.xposed.data.features.Feature
import com.waplus.xposed.data.features.FeaturePreferences
import de.robv.android.xposed.XSharedPreferences

/**
 * Hook-side view of the feature toggles — reads the same SharedPreferences
 * file the app writes, through LSPosed's XSharedPreferences channel.
 *
 * We try both the debug and release package suffixes because debug builds
 * have `.debug` appended to `applicationId`.
 */
class XposedPrefs private constructor(private val prefs: XSharedPreferences) : SharedPreferences by prefs {

    fun isEnabled(feature: Feature): Boolean {
        prefs.reload()
        return prefs.getBoolean(feature.key, feature.defaultEnabled)
    }

    companion object {
        fun load(): XposedPrefs {
            val candidates = listOf(
                BuildConfig.APPLICATION_ID,                                  // release
                BuildConfig.APPLICATION_ID.removeSuffix(".debug"),           // defensive
                "com.waplus.xposed",                                         // release id
                "com.waplus.xposed.debug",                                   // debug id
            ).distinct()
            for (pkg in candidates) {
                val p = XSharedPreferences(pkg, FeaturePreferences.FILE)
                if (p.file.exists()) return XposedPrefs(p)
            }
            // Fall back to the configured applicationId so calls still work once the file gets created.
            return XposedPrefs(XSharedPreferences(BuildConfig.APPLICATION_ID, FeaturePreferences.FILE))
        }
    }
}
