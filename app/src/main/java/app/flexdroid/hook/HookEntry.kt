package app.flexdroid.hook

import com.highcapable.yukihookapi.YukiHook
import com.highcapable.yukihookapi.annotation.xposed.YukiHookLibXposedEntry
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule
import app.flexdroid.model.Shared

/**
 * Module entry point. The scope is left empty on purpose: the user picks the target
 * apps in the LSPosed manager (or accepts the scope request the app sends).
 */
@YukiHookLibXposedEntry(
    minApiVersion = 101,
    targetApiVersion = 101,
    hotReload = YukiHookLibXposedEntry.HotReload.NONE
)
class HookEntry : YukiHookXposedModule {

    override fun onInit() {
        YukiHook.configure {
            logging { tag = Shared.TAG }
        }
    }

    override fun onHook() = encase {
        loadApp(excludeSelf = true) {
            PatchApplier.apply(this)
        }
        // Patches made for the Android system run inside system_server.
        loadSystem {
            PatchApplier.apply(this, Shared.SYSTEM)
        }
    }
}
