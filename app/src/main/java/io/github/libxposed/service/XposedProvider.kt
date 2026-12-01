package io.github.libxposed.service

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * Local stub for `io.github.libxposed.service.XposedProvider` so the
 * manifest's provider declaration stays resolvable without pulling in the
 * published `io.github.libxposed:service` AAR (which requires compileSdk 37
 * and AGP 8.11+). Swap for the real dependency once the toolchain is bumped.
 *
 * The real provider is the IPC entry-point for LSPosed to inject itself into
 * a module's process. This stub returns an empty cursor so the manifest
 * reference is valid and the app installs; no hooks will be bound until the
 * real artifact is wired back in.
 */
class XposedProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor = MatrixCursor(projection ?: arrayOf("key", "value"))

    override fun getType(uri: Uri): String = "vnd.android.cursor.dir/libxposed-service"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
