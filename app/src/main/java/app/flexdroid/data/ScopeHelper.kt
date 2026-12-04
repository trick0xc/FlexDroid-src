package app.flexdroid.data

import com.highcapable.yukihookapi.YukiHook

/** Asks the Xposed framework which apps the module is enabled for. */
object ScopeHelper {

    /** True/false when the framework answers, null when it is not reachable. */
    fun isInScope(packageName: String): Boolean? = runCatching {
        val scope = YukiHook.Module.scope
        if (!scope.isAvailable) null else packageName in scope.packages
    }.getOrNull()

    /** Asks the framework to add the app to the module scope; the user confirms in LSPosed. */
    fun request(packageName: String, done: (approved: Boolean, message: String?) -> Unit) {
        runCatching<Unit> {
            YukiHook.Module.scope.request(packageName) { approved, message, _ ->
                done(approved, message)
            }
        }.onFailure { done(false, it.message) }
    }
}
