package app.flexdroid.ui

import android.content.Context
import android.content.res.Configuration
import app.flexdroid.R

/**
 * The looks the app can take. Each one is a set of the same colour names in its own resource
 * folder (values-mcc901, values-mcc902, …), and the chosen one is brought in by telling the
 * screen's resources that folder's number applies. The number is a resource qualifier meant for
 * mobile country codes; these values are test codes no network uses, so nothing else answers to
 * them. It lets every screen and drawable keep naming plain colours.
 */
object Themes {

    class Theme(val id: String, val code: Int, val label: Int)

    val all = listOf(
        Theme("navy", 0, R.string.theme_navy),
        Theme("black", 901, R.string.theme_black),
        Theme("graphite", 902, R.string.theme_graphite),
        Theme("purple", 903, R.string.theme_purple),
        Theme("green", 904, R.string.theme_green),
        Theme("red", 905, R.string.theme_red)
    )

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun current(context: Context): Theme {
        val id = prefs(context).getString("theme", null)
        return all.firstOrNull { it.id == id } ?: all[0]
    }

    fun choose(context: Context, theme: Theme) = prefs(context).edit().putString("theme", theme.id).apply()

    /** The context a screen is built on, carrying the chosen look. Call from attachBaseContext. */
    fun wrap(base: Context): Context {
        val code = current(base).code
        if (code == 0) return base
        val config = Configuration()
        config.mcc = code
        return base.createConfigurationContext(config)
    }
}
