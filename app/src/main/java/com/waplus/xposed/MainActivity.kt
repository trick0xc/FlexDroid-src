package com.waplus.xposed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.waplus.xposed.data.settings.AppSettings
import com.waplus.xposed.ui.LocalAppSettings
import com.waplus.xposed.ui.LocalFeatureRepo
import com.waplus.xposed.ui.nav.AppShell
import com.waplus.xposed.ui.theme.WAplusTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as WaPlusApp

        setContent {
            val settings by app.settings.observe().collectAsState(
                initial = AppSettings.Snapshot(
                    themeMode = app.settings.themeMode,
                    dynamicColor = app.settings.dynamicColor,
                ),
            )
            WAplusTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor,
            ) {
                CompositionLocalProvider(
                    LocalFeatureRepo provides app.featureRepo,
                    LocalAppSettings provides app.settings,
                ) {
                    AppShell()
                }
            }
        }
    }
}
