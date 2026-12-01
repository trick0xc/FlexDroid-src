package com.waplus.xposed.ui

import androidx.compose.runtime.compositionLocalOf
import com.waplus.xposed.data.features.FeatureRepository
import com.waplus.xposed.data.settings.AppSettings

/** The feature repository — provided by [com.waplus.xposed.MainActivity]. */
val LocalFeatureRepo = compositionLocalOf<FeatureRepository> {
    error("LocalFeatureRepo not provided")
}

/** App-wide settings (theme, dynamic color). */
val LocalAppSettings = compositionLocalOf<AppSettings> {
    error("LocalAppSettings not provided")
}
