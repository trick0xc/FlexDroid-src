package app.djzrevamp.wa.data.module

import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tracks whether the LSPosed service is reachable and the module is active.
 * The port currently probes by querying the XposedService provider's own
 * authority — a cheap presence check; the real build will go through
 * libxposed-service once the SDK bump is done.
 */
@Singleton
class ModuleStatusRepository @Inject constructor(
    @ApplicationContext private val ctx: Context,
) {
    private val _state = MutableStateFlow(ModuleStatus.Unavailable)
    val state: StateFlow<ModuleStatus> = _state.asStateFlow()

    fun refresh() {
        _state.value = probe()
    }

    private fun probe(): ModuleStatus {
        val authority = "${ctx.packageName}.XposedService"
        val resolver = ctx.contentResolver
        return try {
            val info = ctx.packageManager.resolveContentProvider(authority, 0)
            if (info == null) ModuleStatus.Unavailable
            else resolver.acquireContentProviderClient(authority)
                ?.use { ModuleStatus.Enabled }
                ?: ModuleStatus.Disabled
        } catch (_: SecurityException) {
            ModuleStatus.Disabled
        } catch (_: Exception) {
            ModuleStatus.Unavailable
        }
    }

    private inline fun <T : android.content.ContentProviderClient, R> T.use(block: (T) -> R): R =
        try { block(this) } finally { close() }
}
