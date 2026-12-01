package com.waplus.xposed

import android.app.Application
import com.waplus.xposed.data.features.FeaturePreferences
import com.waplus.xposed.data.features.FeatureRepository
import com.waplus.xposed.data.settings.AppSettings

/**
 * Application class. Owns the lazy singletons every screen needs.
 * We intentionally avoid Hilt: this project has no injection graph worth
 * the KSP overhead — two singletons, read by Compose directly.
 */
class WaPlusApp : Application() {

    val featurePrefs: FeaturePreferences by lazy { FeaturePreferences(this) }
    val featureRepo: FeatureRepository by lazy { FeatureRepository(featurePrefs) }
    val settings: AppSettings by lazy { AppSettings(this) }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        lateinit var instance: WaPlusApp
            private set
    }
}
