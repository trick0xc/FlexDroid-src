package app.djzrevamp.wa.app.module

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Collects the currently-enabled module features, serializes them, and
 * publishes to the hooked WhatsApp process (originally over the libxposed
 * remote preferences channel). Stub: wire a real channel when porting.
 */
@Singleton
class FeaturePublisher @Inject constructor() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun start() {
        scope.launch {
            Log.d(TAG, "FeaturePublisher started (stub)")
            // TODO publish feature set over libxposed remote prefs
        }
    }

    companion object {
        private const val TAG = "FeaturePublisher"
    }
}
