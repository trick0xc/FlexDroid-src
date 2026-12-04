package app.flexdroid.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import java.io.File

/**
 * Hands the saved patches to an app repackaged to run without root. Such an app carries its own
 * copy of the framework, so the framework's remote preferences never reach it; it asks here instead.
 * Read only: the patches hold nothing private, and nothing can be written through this.
 */
class PatchProvider : ContentProvider() {

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != METHOD) return null
        val context = context ?: return null
        val json = runCatching { File(context.filesDir, "patches.json").readText() }.getOrDefault("")
        return Bundle().apply { putString(KEY, json) }
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0

    companion object {
        const val AUTHORITY = "app.flexdroid.patches"
        const val METHOD = "patches"
        const val KEY = "json"
    }
}
