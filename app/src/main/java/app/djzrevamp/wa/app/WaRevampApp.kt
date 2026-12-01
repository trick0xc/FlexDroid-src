package app.djzrevamp.wa.app

import android.app.Application
import android.util.Log
import app.djzrevamp.wa.app.i18n.AppLanguage
import app.djzrevamp.wa.app.module.FeaturePublisher
import app.djzrevamp.wa.app.module.ModuleEnabledNotifier
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * Application entry point. Registered as `.app.WaRevampApp` in the manifest.
 *
 * Mirrors the three Hilt-injected collaborators observed in the decompiled
 * APK's Application class:
 *   - [FeaturePublisher]      : dispatches module features to hooked WA process
 *   - [ModuleEnabledNotifier] : surfaces "module (not) enabled" UI banner
 *   - [AppLanguage]           : reapplies the user-chosen locale on cfg change
 */
@HiltAndroidApp
class WaRevampApp : Application() {

    @Inject lateinit var featurePublisher: FeaturePublisher
    @Inject lateinit var moduleEnabledNotifier: ModuleEnabledNotifier
    @Inject lateinit var appLanguage: AppLanguage

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "WaRevamp ${BUILD_TAG} starting")
        featurePublisher.start()
        moduleEnabledNotifier.attach(this)
        appLanguage.applyStored()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        appLanguage.onConfigurationChanged(newConfig)
    }

    companion object {
        private const val TAG = "WaRevampApp"
        private const val BUILD_TAG = "0.5-alpha"
    }
}
