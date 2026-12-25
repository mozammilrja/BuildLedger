package com.buildledger.core.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Opens the Android share sheet for an app-private file (no network involved). Stored attachments are decrypted by [AttachmentProvider]. */
fun shareFile(context: Context, file: File, mime: String, title: String = "Share") {
    val uri = AttachmentProvider.uriFor(context, file) ?: FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Opens a file in another installed viewer app (PDF viewer, gallery). Returns false if none is installed. */
fun viewFile(context: Context, file: File, mime: String): Boolean {
    val uri = AttachmentProvider.uriFor(context, file) ?: FileProvider.getUriForFile(context, context.packageName + ".files", file)
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: ActivityNotFoundException) { false }
}

fun shareText(context: Context, text: String, title: String = "Share") {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
