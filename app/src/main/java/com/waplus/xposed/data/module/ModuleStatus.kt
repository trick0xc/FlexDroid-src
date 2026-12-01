package com.waplus.xposed.data.module

/** Is the Xposed framework currently loading this module? */
enum class ModuleStatus { Unknown, Enabled, Disabled }

/**
 * Detection trick: the Xposed side rewrites one of our own classes at module
 * init (see [com.waplus.xposed.xposed.XposedEntry]).  If the method returns
 * true it means a hook ran against us — which is only possible when the
 * module is active.
 */
object ModuleProbe {
    @JvmStatic
    fun isModuleActive(): Boolean = false
}

fun probeModuleStatus(): ModuleStatus = when (ModuleProbe.isModuleActive()) {
    true -> ModuleStatus.Enabled
    false -> ModuleStatus.Disabled
}
