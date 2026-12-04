package app.flexdroid.data

import com.highcapable.yukihookapi.YukiHook

/** Asks the Xposed framework which apps the module is enabled for. */
object ScopeHelper {

    /** True/false when the framework answers, null when it is not reachable. */
    fun isInScope(packageName: String): Boolean? = runCatching {
        val scope = YukiHook.Module.scope
        if (!scope.isAvailable) null else scopeNames(packageName).any { it in scope.packages }
    }.getOrNull()

    /** The framework lists the Android system as "system" (older versions: "android"). */
    private fun scopeNames(packageName: String): List<String> =
        if (packageName == "android") listOf("system", "android") else listOf(packageName)

    /** Asks the framework to add the app to the module scope; the user confirms in LSPosed. */
    fun request(packageName: String, done: (approved: Boolean, message: String?) -> Unit) {
        runCatching<Unit> {
            YukiHook.Module.scope.request(scopeNames(packageName).first()) { approved, message, _ ->
                done(approved, message)
            }
        }.onFailure { done(false, it.message) }
    }
}
