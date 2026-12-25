package com.buildledger.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.buildledger.core.designsystem.BlTheme
import com.buildledger.core.designsystem.component.BlIcon
import java.io.File

/**
 * Loads an app-private image file (thumbnails preferred). Coil is used without its network module,
 * so only local files can be loaded.
 */
@Composable
fun LocalImage(relativePath: String?, contentDescription: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    if (relativePath == null) {
        Box(modifier.background(BlTheme.colors.surfaceElevated), contentAlignment = Alignment.Center) { BlIcon("image", tint = BlTheme.colors.onSurfaceSecondary) }
        return
    }
    AsyncImage(
        model = ImageRequest.Builder(context).data(StoredImage(File(context.filesDir, relativePath))).fetcherFactory(StoredImageFetcher.Factory(context))
            .memoryCacheKey(relativePath).build(),
        contentDescription = contentDescription,
        contentScale = contentScale,
        modifier = modifier.background(BlTheme.colors.surfaceElevated),
    )
}
