package app.djzrevamp.wa.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.djzrevamp.wa.app.ui.about.AboutScreen
import app.djzrevamp.wa.app.ui.apps.AppsScreen
import app.djzrevamp.wa.app.ui.home.HomeScreen
import app.djzrevamp.wa.app.ui.settings.SettingsScreen
import app.djzrevamp.wa.data.features.FeaturePage
import app.djzrevamp.wa.features.audio.ui.AudioScreen
import app.djzrevamp.wa.features.conversation.ui.ConversationScreen
import app.djzrevamp.wa.features.emoji.ui.EmojiScreen
import app.djzrevamp.wa.features.homebar.ui.HomeBarScreen
import app.djzrevamp.wa.features.status.ui.StatusScreen
import app.djzrevamp.wa.features.sticker.ui.StickerScreen
import app.djzrevamp.wa.features.themes.ui.ThemesScreen
import app.djzrevamp.wa.features.time.ui.TimeScreen

object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val APPS = "apps"
    const val ABOUT = "about"
    // Feature pages use `FeaturePage.route`.
}

@Composable
fun AppNavHost() {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onNavigateToPage = { page -> nav.navigate(page.route) },
                onOpenSettings = { nav.navigate(Routes.SETTINGS) },
                onOpenApps = { nav.navigate(Routes.APPS) },
                onOpenAbout = { nav.navigate(Routes.ABOUT) },
            )
        }
        composable(Routes.SETTINGS) { SettingsScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.APPS) { AppsScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.ABOUT) { AboutScreen(onBack = { nav.popBackStack() }) }

        composable(FeaturePage.Audio.route) { AudioScreen(onBack = { nav.popBackStack() }) }
        composable(FeaturePage.Conversation.route) { ConversationScreen(onBack = { nav.popBackStack() }) }
        composable(FeaturePage.Emoji.route) { EmojiScreen(onBack = { nav.popBackStack() }) }
        composable(FeaturePage.HomeBar.route) { HomeBarScreen(onBack = { nav.popBackStack() }) }
        composable(FeaturePage.Status.route) { StatusScreen(onBack = { nav.popBackStack() }) }
        composable(FeaturePage.Sticker.route) { StickerScreen(onBack = { nav.popBackStack() }) }
        composable(FeaturePage.Themes.route) { ThemesScreen(onBack = { nav.popBackStack() }) }
        composable(FeaturePage.Time.route) { TimeScreen(onBack = { nav.popBackStack() }) }
    }
}
