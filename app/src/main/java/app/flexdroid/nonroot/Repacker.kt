package app.flexdroid.nonroot

import android.content.Context
import org.lsposed.patch.ApkPatcher
import org.lsposed.patch.ManifestOverrides
import org.lsposed.patch.PatchSpec
import org.lsposed.patch.util.Logger
import java.io.File

/**
 * Repackages an installed app with LSPatch (GPL-3.0, https://github.com/JingMatrix/LSPatch) so that
 * it loads FlexDroid by itself, with no root and no LSPosed. FlexDroid's own APK goes in as the
 * module; the patches are fetched from [app.flexdroid.data.PatchProvider] while the app runs.
 */
object Repacker {

    /** PackageManager hooks plus the redirect of the app opening its own APK. */
    private const val SIGNATURE_BYPASS = 2

    fun outputDir(context: Context) = File(context.cacheDir, "nonroot")

    /**
     * @param line gets what the patcher reports, one line at a time, on the calling thread
     * @return the APKs to install together: the base and its splits
     */
    fun repack(context: Context, packageName: String, line: (String) -> Unit): List<File> {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        val sources = (listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()).map { File(it) }
        val out = outputDir(context)
        out.deleteRecursively()
        out.mkdirs()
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
