package com.waplus.xposed.xposed

import com.waplus.xposed.data.apps.TargetApp
import com.waplus.xposed.data.module.ModuleProbe
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam

/**
 * LSPosed/Xposed entry point. Declared in `assets/xposed_init`.
 *
 * Fires once per hooked process. Two distinct passes:
 *  1. **Own package** — replace [ModuleProbe.isModuleActive] with `true` so
 *     the Compose UI can light up the "Module active" card.
 *  2. **WhatsApp / WA Business** — load prefs, let the registry install each
 *     enabled feature's hooks.
 */
class XposedEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: LoadPackageParam) {
        val pkg = lpparam.packageName

        if (pkg == OWN_PACKAGE || pkg == "$OWN_PACKAGE.debug") {
            hookModuleProbe(lpparam)
            return
        }

        if (pkg !in TargetApp.hookedPackages) return

        XposedBridge.log("WAplus: loaded into $pkg")

        val prefs = try {
            XposedPrefs.load()
        } catch (t: Throwable) {
            XposedBridge.log("WAplus: could not load prefs — ${t.message}")
            return
        }

        val ctx = HookContext(lpparam = lpparam, prefs = prefs)
        HookRegistry.installEnabled(ctx)
    }

    /**
     * Flip our own [ModuleProbe.isModuleActive] to return true.
     * The UI calls that method to decide whether the module is loaded.
     */
    private fun hookModuleProbe(lpparam: LoadPackageParam) {
        try {
            val probeClass = XposedHelpers.findClass(
                "com.waplus.xposed.data.module.ModuleProbe",
                lpparam.classLoader,
            )
            XposedHelpers.findAndHookMethod(
                probeClass,
                "isModuleActive",
                XC_MethodReplacement.returnConstant(true),
            )
            XposedBridge.log("WAplus: self-probe hook installed in ${lpparam.packageName}")
        } catch (t: Throwable) {
            XposedBridge.log("WAplus: self-probe hook failed — ${t.message}")
        }
    }

    companion object {
        private const val OWN_PACKAGE = "com.waplus.xposed"
    }
}
