package app.djzrevamp.wa.data.root

import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Detects which of the supported root loaders the user has installed.
 * Does NOT elevate, run `su`, or check if root is granted — only package
 * presence. Pair with libsu or a shell probe for the actual grant check.
 */
@Singleton
class RootLoaderDetector @Inject constructor(
    @ApplicationContext private val ctx: Context,
) {
    fun installed(): List<RootLoader> {
        val pm = ctx.packageManager
        return RootLoader.entries.filter { loader -> loader.packages.any { pm.isInstalled(it) } }
    }

    fun preferred(): RootLoader? = installed().firstOrNull()

    private fun PackageManager.isInstalled(pkg: String): Boolean = try {
        getPackageInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }
}
