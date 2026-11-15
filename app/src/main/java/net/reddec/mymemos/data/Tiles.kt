package net.reddec.mymemos.data

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Map tiles for the place picker. OpenStreetMap raster tiles, fetched once and kept in memory:
 * a picker is opened rarely and closed quickly, so there is nothing to persist.
 */
class Tiles(private val client: OkHttpClient = default) {

    private val cache = LruCache<String, ImageBitmap>(TILE_CACHE)

    suspend fun load(zoom: Int, x: Int, y: Int): ImageBitmap? {
        val key = "$zoom/$x/$y"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${TILE_URL.replace("{z}", "$zoom").replace("{x}", "$x").replace("{y}", "$y")}")
                // OSM wants to know who is asking; anonymous bulk traffic gets blocked.
                .header("User-Agent", "MyMemos/1.0 (Android; place picker)")
                .build()
            runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val bytes = response.body?.bytes() ?: return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                }
            }.getOrNull()?.also { cache.put(key, it) }
        }
    }

    companion object {
        const val TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        private const val TILE_CACHE = 160

        private val default: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()
        }
    }
}
