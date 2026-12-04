package app.flexdroid

import com.google.android.material.color.DynamicColors
import com.highcapable.yukihookapi.YukiHook
import com.highcapable.yukihookapi.hook.xposed.application.ModuleApplication
import app.flexdroid.data.PatchStore

class App : ModuleApplication() {

    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        PatchStore.init(this)
        // Patches reach the hooked apps through the framework's remote preferences,
        // so they are pushed again every time the framework service connects.
        YukiHook.Status.observeFrameworkService { available ->
            PatchStore.onServiceChanged(available)
        }
    }
}
