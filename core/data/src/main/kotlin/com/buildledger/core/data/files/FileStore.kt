package com.buildledger.core.data.files

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.security.SecureFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.OutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class StoredFile(
    val relativePath: String,
    val thumbnailPath: String?,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256: String,
    val width: Int?,
    val height: Int?,
    val takenAt: Long?,
)

/**
 * App-private file storage for photos, bills and documents (filesDir/attachments). Files get random safe names,
 * so user-supplied names never become paths. Content is encrypted on disk by [SecureFiles]: read it with [open], never directly. Thumbnails are generated off the main thread with subsampled decoding,
 * so large camera images are never fully loaded into memory.
 */
@Singleton
class FileStore @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val secure = SecureFiles.get(context)
    val root: File get() = File(context.filesDir, ROOT).apply { mkdirs() }
    private val thumbs: File get() = File(context.filesDir, THUMBS).apply { mkdirs() }

    fun resolve(relativePath: String): File {
        val f = File(context.filesDir, relativePath).canonicalFile
        require(f.path.startsWith(context.filesDir.canonicalPath)) { "Invalid path" }
        return f
    }

    suspend fun importUri(uri: Uri): StoredFile = withContext(io) {
        val resolver = context.contentResolver
        var name = "file"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0)?.let { name = it }
        }
        val mime = resolver.getType(uri) ?: guessMime(name)
        val input = resolver.openInputStream(uri) ?: error("Cannot open selected file")
        input.use { store(it, name, mime) }
    }

    /** Writes a file into the phone's Downloads, where every file app finds it; since Android 10 that needs no permission. Returns its name there. Half a file is never left. */
    suspend fun toDownloads(name: String, mime: String, write: (OutputStream) -> Unit): String = withContext(io) {
        val r = context.contentResolver; val f = MediaStore.MediaColumns.DISPLAY_NAME
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply { put(f, name); put(MediaStore.MediaColumns.MIME_TYPE, mime); put(MediaStore.MediaColumns.IS_PENDING, 1) }) ?: error("the Downloads folder can't be written")
        try { (r.openOutputStream(uri, "w") ?: error("the Downloads folder can't be written")).use(write); r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) } catch (e: Throwable) { r.delete(uri, null, null); throw e }
        r.query(uri, arrayOf(f), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: name
    }

    suspend fun importFile(source: File, originalName: String, mime: String): StoredFile = withContext(io) {
        source.inputStream().use { store(it, originalName, mime) }
    }

    /** When a photo was taken, by its own note. A camera that doesn't say its time zone means the time here. */
    private fun takenAt(photo: ExifInterface): Long? = photo.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let { at ->
        val zone = photo.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)?.let { runCatching { ZoneOffset.of(it.trim()) }.getOrNull() } ?: ZoneId.systemDefault()
        LocalDateTime.parse(at.trim(), DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")).atZone(zone).toInstant().toEpochMilli() }

    private fun store(input: InputStream, originalName: String, mime: String): StoredFile {
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: originalName.substringAfterLast('.', "bin").take(5)
        val safeExt = ext.lowercase().filter(Char::isLetterOrDigit).ifEmpty { "bin" }
        val dest = File(root, "${UUID.randomUUID()}.$safeExt")
        val written = secure.write(input, dest)
        var w: Int? = null; var h: Int? = null; var thumb: String? = null; var taken: Long? = null
        if (mime.startsWith("image/")) {
            val bounds = bounds(dest)
            w = bounds.outWidth.takeIf { it > 0 }; h = bounds.outHeight.takeIf { it > 0 }
            thumb = runCatching { makeThumbnail(dest) }.getOrNull()
            taken = runCatching { open(dest).use { takenAt(ExifInterface(it)) } }.getOrNull()
        }
        return StoredFile(
            relativePath = dest.relativeTo(context.filesDir).path,
            thumbnailPath = thumb,
            originalName = originalName.take(120),
            mimeType = mime,
            sizeBytes = written.sizeBytes,
            sha256 = written.sha256,
            width = w, height = h, takenAt = taken,
        )
    }

    /** Decrypted content of a stored file (photos and documents are encrypted on disk, see [SecureFiles]). */
    fun open(file: File): InputStream = secure.open(file)
    private fun bounds(file: File) = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { o -> open(file).use { BitmapFactory.decodeStream(it, null, o) } }

    /** 512px JPEG thumbnail respecting EXIF orientation; decoded with inSampleSize to bound memory. Encrypted like the original. */
    fun makeThumbnail(file: File, maxSide: Int = 512): String? {
        val bounds = bounds(file)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide && bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        val bmp = open(file).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val rotation = runCatching { open(file).use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        val scale = maxSide.toFloat() / maxOf(bmp.width, bmp.height)
        val m = Matrix().apply { if (scale < 1f) postScale(scale, scale); if (rotation != 0) postRotate(rotation.toFloat()) }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        val jpeg = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 82, it) }.toByteArray()
        if (out !== bmp) out.recycle(); bmp.recycle()
        val dest = File(thumbs, file.nameWithoutExtension + ".jpg")
        secure.write(jpeg.inputStream(), dest)
        return dest.relativeTo(context.filesDir).path
    }

    /** Encrypts files stored by version 1.0.0. Safe to interrupt and repeat; returns how many were converted and how many failed. */
    suspend fun encryptExisting(): Pair<Int, Int> = withContext(io) {
        var done = 0; var failed = 0
        listOf(root, thumbs).forEach { dir ->
            File(dir, SecureFiles.WORK).deleteRecursively()
            dir.listFiles().orEmpty().filter { it.isFile }.forEach { f ->
                if (f.name.endsWith(SecureFiles.PARTIAL)) f.delete()
                else runCatching { if (secure.encryptInPlace(f)) done++ }.onFailure { failed++ }
            }
        }
        done to failed
    }

    suspend fun delete(relativePath: String?, thumbnailPath: String?) = withContext(io) {
        relativePath?.let { runCatching { resolve(it).delete() } }
        thumbnailPath?.let { runCatching { resolve(it).delete() } }
    }

    suspend fun totalBytes(): Long = withContext(io) { root.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
    suspend fun thumbnailBytes(): Long = withContext(io) { thumbs.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
    suspend fun clearThumbnails() = withContext(io) { thumbs.listFiles()?.forEach { it.delete() } }
    fun cacheDir(): File = File(context.cacheDir, "exports").apply { mkdirs() }

    /** Screen 259 only: removes every stored attachment, thumbnail and cached export. */
    suspend fun deleteEverything() = withContext(io) {
        root.deleteRecursively(); thumbs.deleteRecursively(); File(context.cacheDir, "exports").deleteRecursively()
    }

    /** Size of the cached exports folder (screen 257). */
    suspend fun cacheBytes(): Long = withContext(io) { File(context.cacheDir, "exports").walkTopDown().filter { it.isFile }.sumOf { it.length() } }
    suspend fun clearCache() = withContext(io) { File(context.cacheDir, "exports").listFiles()?.forEach { it.deleteRecursively() } }

    fun guessMime(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    companion object {
        const val ROOT = "attachments"
        const val THUMBS = "thumbnails"
    }
}
