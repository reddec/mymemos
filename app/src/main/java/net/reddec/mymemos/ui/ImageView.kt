package net.reddec.mymemos.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.reddec.mymemos.R
import java.io.File

/**
 * Decodes cached attachments off the main thread and keeps the last few in memory. Every image on
 * screen already exists on disk, so this never waits on the network.
 */
private object ImageCache {
    private val bitmaps = LruCache<String, ImageBitmap>(24)

    suspend fun load(file: File, maxPx: Int): ImageBitmap? {
        val key = "${file.path}:$maxPx"
        bitmaps.get(key)?.let { return it }
        val decoded = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0) return@withContext null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.asImageBitmap()
        }
        if (decoded != null) bitmaps.put(key, decoded)
        return decoded
    }
}

/** A file inside the app's attachment directory, or null when it was never cached. */
@Composable
fun attachmentFile(name: String?): File? {
    if (name.isNullOrBlank()) return null
    val context = LocalContext.current
    return remember(name) { File(context.filesDir, "attachments/$name").takeIf { it.exists() } }
}

@Composable
fun AttachmentImage(
    file: File?,
    description: String?,
    modifier: Modifier = Modifier,
    maxPx: Int = 1200,
    contentScale: ContentScale = ContentScale.FillWidth,
    /** Reserved shape while decoding, so a picture never pushes the text around as it loads. */
    ratio: Float? = 4f / 3f,
    onClick: (() -> Unit)? = null,
) {
    var bitmap by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(file) {
        bitmap = file?.let { ImageCache.load(it, maxPx) }
    }

    val base = modifier
        .clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)
        .let { if (onClick == null) it else it.clickable(onClick = onClick) }
        .let { shaped ->
            val loaded = bitmap
            if (ratio == null) shaped else shaped.aspectRatio(
                loaded?.let { it.width.toFloat() / it.height.toFloat() } ?: ratio
            )
        }

    Box(base, contentAlignment = Alignment.Center) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = description,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        } else {
            Icon(
                painterResource(R.drawable.ic_mdi_light_image),
                description,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.outlineVariant,
            )
        }
    }
}

/** Small square thumbnail for the feed: cropped, quiet, and a plain slot until the cache fills. */
@Composable
fun LeadThumbnail(fileName: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val file = attachmentFile(fileName)
    AttachmentImage(
        file = file,
        description = null,
        modifier = modifier.size(58.dp),
        maxPx = 200,
        contentScale = ContentScale.Crop,
        ratio = null,
        onClick = onClick,
    )
}

@Composable
fun FileRow(label: String, meta: String) {
    Row(
        Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_mdi_light_file),
            null,
            Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Meta(meta)
        }
    }
}
