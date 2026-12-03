package com.gaiaframework.gaia

import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import java.io.FileNotFoundException

class GaiaFileProvider : FileProvider() {
    private val exports by lazy { IntegrationExportFiles(requireNotNull(context).cacheDir) }

    override fun onCreate(): Boolean {
        val created = super.onCreate()
        exports.cleanExpired()
        return created
    }

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor? {
        exports.requireReadable(uri.pathSegments)
        if (uri.pathSegments.firstOrNull() in setOf("google_exports", "microsoft_exports") && mode != "r") {
            throw FileNotFoundException("Integration exports are read only.")
        }
        return super.openFile(uri, mode)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        exports.requireReadable(uri.pathSegments)
        return super.query(uri, projection, selection, selectionArgs, sortOrder)
    }

    override fun getType(uri: Uri): String? {
        exports.requireReadable(uri.pathSegments)
        return super.getType(uri)
    }
}
