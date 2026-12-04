package app.flexdroid.data

import android.content.Context

/** The app's own settings, kept on this device only. */
object Prefs {

    private const val FILE = "settings"
    private const val AUTO_RESTART = "auto_restart"
    private const val AUTHOR = "author"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Restart the target app when one of its patches is switched on or off. */
    fun autoRestart(context: Context): Boolean = prefs(context).getBoolean(AUTO_RESTART, true)

    fun setAutoRestart(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean(AUTO_RESTART, value).apply()

    /** Show the patches on the home as a grid of cards instead of a list. */
    fun gridHome(context: Context): Boolean = prefs(context).getBoolean("grid_home", false)

    fun setGridHome(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("grid_home", value).apply()

    /** Name written into new patches as their author. */
    fun author(context: Context): String = prefs(context).getString(AUTHOR, "").orEmpty()

    fun setAuthor(context: Context, value: String) =
        prefs(context).edit().putString(AUTHOR, value).apply()
}
