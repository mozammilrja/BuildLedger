package com.buildledger.core.ui

import android.content.Context
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.buildledger.core.security.SecureFiles
import okio.FileSystem
import okio.buffer
import okio.source
import java.io.File

/** A photo or thumbnail stored by the app: encrypted on disk, decrypted in memory while Coil decodes it. */
internal data class StoredImage(val file: File)

internal class StoredImageFetcher(private val context: Context, private val image: StoredImage) : Fetcher {
    override suspend fun fetch(): FetchResult =
        SourceFetchResult(ImageSource(SecureFiles.get(context).open(image.file).source().buffer(), FileSystem.SYSTEM), null, DataSource.DISK)

    class Factory(private val context: Context) : Fetcher.Factory<StoredImage> {
        override fun create(data: StoredImage, options: Options, imageLoader: ImageLoader): Fetcher = StoredImageFetcher(context.applicationContext, data)
    }
}
