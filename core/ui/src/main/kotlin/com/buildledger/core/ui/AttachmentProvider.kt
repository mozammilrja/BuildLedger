package com.buildledger.core.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.buildledger.core.security.SecureFiles
import java.io.File
import java.io.FileNotFoundException

/**
 * Hands one stored photo or document, decrypted on the fly, to the app the owner picked. Not exported: another app can read a file only
 * through a temporary grant for that exact file. Read-only, and no plaintext copy is left on disk.
 */
class AttachmentProvider : ContentProvider() {
    override fun onCreate() = true

    private fun file(uri: Uri): File {
        val ctx = context ?: throw FileNotFoundException()
        val name = uri.pathSegments.singleOrNull() ?: throw FileNotFoundException("Unknown file")
        val root = root(ctx).canonicalFile; val f = File(root, name).canonicalFile
        if (f.parentFile != root || !f.isFile) throw FileNotFoundException("Unknown file")
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        return SecureFiles.get(context!!).descriptor(context!!, file(uri))
    }

    override fun getType(uri: Uri): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = file(uri); val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns, 1).apply { addRow(columns.map { c -> when (c) { OpenableColumns.DISPLAY_NAME -> f.name; OpenableColumns.SIZE -> SecureFiles.get(context!!).channel(f).use { it.size() }; else -> null } }) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = throw UnsupportedOperationException()

    companion object {
        private fun root(context: Context) = File(context.filesDir, "attachments")
        /** The address of a stored attachment, or null when [file] isn't one (exported reports use the normal FileProvider). */
        fun uriFor(context: Context, file: File): Uri? =
            if (file.canonicalFile.parentFile == root(context).canonicalFile) Uri.Builder().scheme("content").authority(context.packageName + ".attachments").appendPath(file.name).build() else null
    }
}
