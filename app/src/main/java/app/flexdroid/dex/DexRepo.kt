package app.flexdroid.dex

import android.content.Context
import java.io.File

/** Loads the class list of an installed app and remembers the last one. */
object DexRepo {

    private var cachedKey: String? = null
    private var cached: DexIndex? = null

    @Synchronized
    fun get(context: Context, packageName: String): DexIndex {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        val paths = listOf(info.sourceDir) + (info.splitSourceDirs?.toList() ?: emptyList())
        // An update replaces the APK, which changes its path or its modification time.
        val key = paths.joinToString("|") { it + "@" + File(it).lastModified() }
        cached?.let { if (cachedKey == key) return it }
        val index = DexIndex.load(paths)
        cached = index
        cachedKey = key
        return index
    }
}
