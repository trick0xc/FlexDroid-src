package app.flexdroid.dex

import android.content.Context
import java.io.File

/**
 * Gives the processed index of an installed app. The first request for an app
 * extracts it (slow); the result is saved under `files/extracted/<package>` and
 * reused until the app is updated.
 */
object DexRepo {

    private var cachedKey: String? = null
    private var cached: DexIndex? = null

    private fun dirFor(context: Context, packageName: String) =
        File(File(context.filesDir, "extracted"), packageName)

    /** True when the app was already processed, so [get] will be fast. */
    fun isExtracted(context: Context, packageName: String): Boolean =
        File(dirFor(context, packageName), "classes.idx").isFile

    @Synchronized
    fun get(context: Context, packageName: String, progress: (Int, Int) -> Unit = { _, _ -> }): DexIndex {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        val paths = listOf(info.sourceDir) + (info.splitSourceDirs?.toList() ?: emptyList())
        // An update replaces the APK, which changes its path or its modification time.
        val key = paths.joinToString("|") { it + "@" + File(it).lastModified() }
        cached?.let { if (cachedKey == key) return it }

        val dir = dirFor(context, packageName)
        val index = DexIndex.open(dir, key) ?: DexIndex.build(dir, key, paths, progress)
        cached = index
        cachedKey = key
        return index
    }

    /** Throws away the saved index so that the next [get] extracts the app again. */
    @Synchronized
    fun forget(context: Context, packageName: String) {
        cached = null
        cachedKey = null
        dirFor(context, packageName).deleteRecursively()
    }
}
