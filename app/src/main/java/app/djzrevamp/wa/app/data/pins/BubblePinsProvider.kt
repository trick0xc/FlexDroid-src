package app.djzrevamp.wa.app.data.pins

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.util.Log

/**
 * Content provider exposing pinned-chat ("bubble pin") metadata.
 *
 * Mirrors the `BubblePinsProvider` declared in the original manifest at
 * `authority = ${applicationId}.pins`. The original implementation reads
 * from a Room/DataStore backed store populated by the WhatsApp Xposed
 * hook — this stub returns an empty cursor so the manifest reference and
 * authority stay valid while the real data path is ported.
 */
class BubblePinsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        Log.d(TAG, "query: $uri")
        val cols = projection ?: DEFAULT_COLUMNS
        return MatrixCursor(cols)
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/pin"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        private const val TAG = "BubblePinsProvider"
        private val DEFAULT_COLUMNS = arrayOf("jid", "label", "position", "color")
    }
}
