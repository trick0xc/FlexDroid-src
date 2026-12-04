package app.flexdroid.data

import android.content.Context

/** The app's own settings, kept on this device only. */
object Prefs {

    private const val FILE = "settings"
    private const val AUTO_RESTART = "auto_restart"
    private const val AUTHOR = "author"

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * Restart the target app when one of its patches is switched on or off. Off unless the
     * user asks for it: a running app picks the changes up by itself.
     */
    fun autoRestart(context: Context): Boolean = prefs(context).getBoolean(AUTO_RESTART, false)

    fun setAutoRestart(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean(AUTO_RESTART, value).apply()

    /** Show the patches on the home as a grid of cards instead of a list. */
    fun gridHome(context: Context): Boolean = prefs(context).getBoolean("grid_home", false)

    fun setGridHome(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("grid_home", value).apply()

    /** Look for a new version of the app when it opens. */
    fun autoUpdate(context: Context): Boolean = prefs(context).getBoolean("auto_update", true)

    fun setAutoUpdate(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("auto_update", value).apply()

    /** When the releases were last looked at, so that it happens a few times a day at most. */
    fun lastUpdateCheck(context: Context): Long = prefs(context).getLong("update_checked", 0)

    fun setLastUpdateCheck(context: Context, value: Long) =
        prefs(context).edit().putLong("update_checked", value).apply()

    /** Name written into new patches as their author. */
    fun author(context: Context): String = prefs(context).getString(AUTHOR, "").orEmpty()

    fun setAuthor(context: Context, value: String) =
        prefs(context).edit().putString(AUTHOR, value).apply()
}
