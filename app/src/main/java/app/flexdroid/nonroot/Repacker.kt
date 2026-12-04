package app.flexdroid.nonroot

import android.content.Context
import org.lsposed.patch.ApkPatcher
import org.lsposed.patch.ManifestOverrides
import org.lsposed.patch.PatchSpec
import org.lsposed.patch.util.Logger
import java.io.File
import java.util.zip.ZipFile

/**
 * Repackages an installed app with LSPatch (GPL-3.0, https://github.com/JingMatrix/LSPatch) so that
 * it loads FlexDroid by itself, with no root and no LSPosed. FlexDroid's own APK goes in as the
 * module; the patches are fetched from [app.flexdroid.data.PatchProvider] while the app runs.
 */
object Repacker {

    /** PackageManager hooks plus the redirect of the app opening its own APK. */
    private const val SIGNATURE_BYPASS = 2
    private const val ORIGINAL = "assets/lspatch/origin.apk"
    private const val MODULES = "assets/lspatch/modules/"

    fun outputDir(context: Context) = File(context.cacheDir, "nonroot")

    /** An installed app that carries FlexDroid inside. */
    class Repacked(val packageName: String, val current: Boolean)

    fun isRepacked(apk: String): Boolean =
        runCatching { ZipFile(apk).use { it.getEntry(ORIGINAL) != null } }.getOrDefault(false)

    /** Whether the FlexDroid inside the repackaged [apk] is this very build. */
    private fun carriesThisBuild(context: Context, apk: String): Boolean = runCatching {
        val mine = File(context.applicationInfo.sourceDir)
        ZipFile(apk).use { zip ->
            val inside = zip.getEntry(MODULES + context.packageName + ".apk") ?: return false
            if (inside.size != mine.length()) return false
            val crc = java.util.zip.CRC32()
            mine.inputStream().use { input ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    crc.update(buffer, 0, read)
                }
            }
            inside.crc == crc.value
        }
    }.getOrDefault(false)

    /** The repackaged apps on the device. Opens every user app's APK, so call it off the main thread. */
    fun installed(context: Context): List<Repacked> =
        context.packageManager.getInstalledApplications(0)
            .filter { it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0 && isRepacked(it.sourceDir) }
            .map { Repacked(it.packageName, carriesThisBuild(context, it.sourceDir)) }

    /**
     * @param line gets what the patcher reports, one line at a time, on the calling thread
     * @return the APKs to install together: the base and its splits
     */
    fun repack(context: Context, packageName: String, line: (String) -> Unit): List<File> {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        val out = outputDir(context)
        out.deleteRecursively()
        out.mkdirs()
        // An app that was repackaged before keeps the original inside; that is what gets patched
        // again, or every round would wrap the last one.
        val base = File(info.sourceDir).let { installed ->
            if (!isRepacked(installed.path)) installed else {
                val original = File(File(context.cacheDir, "nonroot_src").apply { deleteRecursively(); mkdirs() }, "base.apk")
                ZipFile(installed).use { zip ->
                    zip.getInputStream(zip.getEntry(ORIGINAL)).use { input ->
                        original.outputStream().use { input.copyTo(it) }
                    }
                }
                line("Using the original kept inside the repackaged app")
                original
            }
        }
        val sources = listOf(base) + info.splitSourceDirs.orEmpty().map { File(it) }
        val spec = PatchSpec.builder()
            .apks(sources)
            .outputDir(out)
            .module(File(context.applicationInfo.sourceDir))
            .sigBypassLevel(SIGNATURE_BYPASS)
            .forceOverwrite(true)
            // Lets the repackaged app find FlexDroid, to ask it for the patches.
            .manifestOverrides(
                ManifestOverrides.builder().addPermission("android.permission.QUERY_ALL_PACKAGES").build()
            )
            .build()
        val logger = object : Logger() {
            override fun d(msg: String) = Unit
            override fun i(msg: String) = line(msg)
            override fun e(msg: String) = line(msg)
        }
        return ApkPatcher(logger, spec).patch()
    }
}
