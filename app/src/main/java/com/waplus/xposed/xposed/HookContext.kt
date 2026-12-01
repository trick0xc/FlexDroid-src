package com.waplus.xposed.xposed

import com.waplus.xposed.data.features.Feature
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam

/**
 * Everything a [FeatureHook] needs to install itself.
 * Kept as a plain data holder so hooks are trivial to write and test.
 */
data class HookContext(
    val lpparam: LoadPackageParam,
    val prefs: XposedPrefs,
) {
    val classLoader get() = lpparam.classLoader
    val packageName get() = lpparam.packageName

    fun isEnabled(feature: Feature): Boolean = prefs.isEnabled(feature)
}
