package app.flexdroid.ui

import android.content.Context

/** Intent extra names used between the screens. */
object Extras {
    const val PATCH_ID = "patch_id"
    const val PACKAGE = "package"
    const val CLASS_NAME = "class_name"
    const val SIGNATURE = "signature"

    /** The class the user started from before going up to a superclass. */
    const val ORIGIN_CLASS = "origin_class"
}

object Apps {
    /** The app's visible name, or the package name when the app is not installed. */
    fun label(context: Context, packageName: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)

    fun isInstalled(context: Context, packageName: String): Boolean = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0)
    }.isSuccess
}
