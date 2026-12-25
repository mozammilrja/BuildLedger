package com.buildledger.core.data.ocr

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import com.buildledger.core.common.IoDispatcher
import com.buildledger.core.parsing.BillFields
import com.buildledger.core.parsing.BillOcrParser
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrResult(val lines: List<String>, val fields: BillFields)

/**
 * On-device text recognition with the bundled ML Kit Latin model (no Play-services download, no network).
 * Images are decoded at a bounded size to keep memory low on mid-range phones.
 */
@Singleton
class OcrService @Inject constructor(
    @ApplicationContext private val context: Context,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun recognize(file: File): OcrResult {
        val bitmap = withContext(io) { decode(file) } ?: error("Couldn't read the image")
        val text = suspendCancellableCoroutine { cont ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }
        val lines = text.textBlocks.flatMap { b -> b.lines }.sortedWith(compareBy({ it.boundingBox?.top ?: 0 }, { it.boundingBox?.left ?: 0 }))
            .map { it.text }
        bitmap.recycle()
        return OcrResult(lines, BillOcrParser.parse(lines))
    }

    private fun open(file: File) = com.buildledger.core.security.SecureFiles.get(context).open(file)
    private fun decode(file: File, maxSide: Int = 2048): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(file).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
        val bmp = open(file).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return null
        val rotation = runCatching { open(file).use { ExifInterface(it).rotationDegrees } }.getOrDefault(0)
        if (rotation == 0) return bmp
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        if (rotated !== bmp) bmp.recycle()
        return rotated
    }
}
