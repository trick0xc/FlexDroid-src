package app.flexdroid.ui

import android.content.Context
import android.content.res.Configuration
import app.flexdroid.R

/**
 * The looks the app can take: a background, an accent colour and a text size. Each pair of
 * background and accent is a set of the same colour names in its own resource folder
 * (values-mcc900 … values-mcc979), and the chosen one is brought in by telling the screen's
 * resources that folder's number applies. The number is a resource qualifier meant for mobile
 * country codes; these values are test codes no network uses, so nothing else answers to them.
 * It lets every screen and drawable keep naming plain colours.
 */
object Themes {

    class Theme(val id: String, val index: Int, val label: Int)

    /** An accent colour; [color] is only for showing it in the list (0: the background's own). */
    class Accent(val id: String, val index: Int, val label: Int, val color: Int)

    val all = listOf(
        Theme("navy", 0, R.string.theme_navy),
        Theme("black", 1, R.string.theme_black),
        Theme("graphite", 2, R.string.theme_graphite),
        Theme("purple", 3, R.string.theme_purple),
        Theme("green", 4, R.string.theme_green),
        Theme("red", 5, R.string.theme_red),
        Theme("ocean", 6, R.string.theme_ocean),
        Theme("coffee", 7, R.string.theme_coffee)
    )

    val accents = listOf(
        Accent("theme", 0, R.string.accent_theme, 0),
        Accent("blue", 1, R.string.accent_blue, 0xFF5AA2F0.toInt()),
        Accent("orange", 2, R.string.accent_orange, 0xFFF0A04B.toInt()),
        Accent("purple", 3, R.string.accent_purple, 0xFFB085F5.toInt()),
        Accent("green", 4, R.string.accent_green, 0xFF4CC38A.toInt()),
        Accent("red", 5, R.string.accent_red, 0xFFF0707F.toInt()),
        Accent("pink", 6, R.string.accent_pink, 0xFFF06FB5.toInt()),
        Accent("yellow", 7, R.string.accent_yellow, 0xFFD9A520.toInt()),
        Accent("cyan", 8, R.string.accent_cyan, 0xFF3CC8D8.toInt()),
        Accent("lime", 9, R.string.accent_lime, 0xFF8BC34A.toInt())
    )

    /** Text sizes, as a share of the size the phone is set to. */
    val textSizes = listOf(0.85f, 1f, 1.15f, 1.3f)

    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun current(context: Context): Theme {
        val id = prefs(context).getString("theme", null)
        return all.firstOrNull { it.id == id } ?: all[0]
    }

    fun choose(context: Context, theme: Theme) = prefs(context).edit().putString("theme", theme.id).apply()

    fun accent(context: Context): Accent {
        val id = prefs(context).getString("accent", null)
        return accents.firstOrNull { it.id == id } ?: accents[0]
    }

    fun chooseAccent(context: Context, accent: Accent) = prefs(context).edit().putString("accent", accent.id).apply()

    fun textSize(context: Context): Float = prefs(context).getFloat("text_size", 1f)

    fun chooseTextSize(context: Context, scale: Float) = prefs(context).edit().putFloat("text_size", scale).apply()

    /** The context a screen is built on, carrying the chosen look. Call from attachBaseContext. */
    fun wrap(base: Context): Context {
        val theme = current(base).index
        val accent = accent(base).index
        val scale = textSize(base)
        if (theme == 0 && accent == 0 && scale == 1f) return base
        val config = Configuration()
        if (theme != 0 || accent != 0) config.mcc = 900 + theme * 10 + accent
        if (scale != 1f) config.fontScale = base.resources.configuration.fontScale * scale
        return base.createConfigurationContext(config)
    }
}
