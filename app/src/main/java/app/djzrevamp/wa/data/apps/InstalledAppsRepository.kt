package app.djzrevamp.wa.data.apps

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Installed-package query used by the "Apps" screen to select scope targets. */
@Singleton
class InstalledAppsRepository @Inject constructor(
    @ApplicationContext private val ctx: Context,
) {
    data class Entry(
        val packageName: String,
        val label: String,
        val isSystem: Boolean,
        val supported: SupportedApp?,
    )

    suspend fun load(includeSystem: Boolean): List<Entry> = withContext(Dispatchers.IO) {
        val pm = ctx.packageManager
        pm.getInstalledApplications(0)
            .asSequence()
            .filter { includeSystem || (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
            .map { info ->
                Entry(
                    packageName = info.packageName,
                    label = info.loadLabel(pm).toString(),
                    isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    supported = SupportedApp.byPkg[info.packageName],
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }
}
