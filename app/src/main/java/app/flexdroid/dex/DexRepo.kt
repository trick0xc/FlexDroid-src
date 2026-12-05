package app.flexdroid.dex

import android.content.Context
import java.io.File

/**
 * Gives the processed index of an installed app. The first request for an app
 * extracts it (slow); the result is saved under `files/extracted/<package>` and
 * reused until the app is updated.
 */
object DexRepo {

    private const val SYSTEM_PACKAGE = "android"
    private val SYSTEM_FILES = listOf("/system/framework/services.jar", "/system/framework/framework.jar")

    private var cachedKey: String? = null
    private var cached: DexIndex? = null

    private fun dirFor(context: Context, packageName: String) =
        File(File(context.filesDir, "extracted"), packageName)

    /** True when the app was already processed, so [get] will be fast. */
    fun isExtracted(context: Context, packageName: String): Boolean =
        File(dirFor(context, packageName), "classes.idx").isFile

    /** Marks an app whose index was built with its frameworks, so [get] keeps building it that way. */
    private fun frameworkMarker(context: Context, packageName: String) = File(dirFor(context, packageName), "frameworks")

    /** Whether the saved index of [packageName] includes the app's frameworks. */
    fun hasFrameworks(context: Context, packageName: String): Boolean =
        frameworkMarker(context, packageName).isFile

    /**
     * The files whose classes make up the index. [withFrameworks] adds the shared libraries the
     * app links against (Flex's "App Frameworks"), which hold classes the app's own apk does not.
     */
    private fun pathsFor(context: Context, packageName: String, withFrameworks: Boolean): List<String> {
        if (packageName == SYSTEM_PACKAGE) {
            // The system's own "APK" has no code; its classes are in these files.
            return SYSTEM_FILES.filter { File(it).isFile }
        }
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        val own = listOf(info.sourceDir) + (info.splitSourceDirs?.toList() ?: emptyList())
        if (!withFrameworks) return own
        val frameworks = info.sharedLibraryFiles?.toList().orEmpty().filter { File(it).isFile }
        return own + frameworks
    }

    @Synchronized
    fun get(context: Context, packageName: String, progress: (Int, Int) -> Unit = { _, _ -> }): DexIndex {
        // The frameworks choice is sticky: whatever the app was last processed with is kept.
        val paths = pathsFor(context, packageName, hasFrameworks(context, packageName))
        // An update replaces the APK, which changes its path or its modification time.
        val key = paths.joinToString("|") { it + "@" + File(it).lastModified() }
        cached?.let { if (cachedKey == key) return it }

        val dir = dirFor(context, packageName)
        val index = DexIndex.open(dir, key) ?: DexIndex.build(dir, key, paths, progress)
        cached = index
        cachedKey = key
        return index
    }

    /**
     * Reads an app's classes again from scratch, as after an app update. With [withFrameworks] the
     * app's shared libraries are indexed too. Returns how many classes were found.
     */
    @Synchronized
    fun process(
        context: Context,
        packageName: String,
        withFrameworks: Boolean,
        progress: (Int, Int) -> Unit = { _, _ -> }
    ): Int {
        forget(context, packageName)
        val paths = pathsFor(context, packageName, withFrameworks)
        val key = paths.joinToString("|") { it + "@" + File(it).lastModified() }
        val dir = dirFor(context, packageName)
        val index = DexIndex.build(dir, key, paths, progress)
        // The marker is written after the build, which recreated a clean directory.
        if (withFrameworks) frameworkMarker(context, packageName).writeText("1")
        cached = index
        cachedKey = key
        return index.classNames.size
    }

    /** Throws away every saved index, to free the space they take. */
    @Synchronized
    fun forgetAll(context: Context) {
        cached = null
        cachedKey = null
        File(context.filesDir, "extracted").deleteRecursively()
    }

    /** Throws away the saved index so that the next [get] extracts the app again. */
    @Synchronized
    fun forget(context: Context, packageName: String) {
        cached = null
        cachedKey = null
        dirFor(context, packageName).deleteRecursively()
    }
}
