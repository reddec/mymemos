package net.reddec.mymemos.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.geometry.Offset
import java.util.Locale
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import kotlin.coroutines.resume

/** A place attached to a memo. Coordinates are the label: geocoding needs Google's backend. */
data class GeoPoint(val latitude: Double, val longitude: Double, val place: String)

fun geoLabel(latitude: Double, longitude: Double): String =
    String.format(Locale.US, "%.5f, %.5f", latitude, longitude)

/** A tap target for any map app; the coordinates are also the query text. */
fun geoUri(point: GeoPoint): String =
    String.format(Locale.US, "geo:%f,%f?q=%f,%f(%s)", point.latitude, point.longitude, point.latitude, point.longitude, point.place)

fun grantedCoarseLocation(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Precise permission: the difference between a street and a city for the attached place. */
fun grantedFineLocation(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

/**
 * Last known position first (instant, works with the screen off), then one live fix on Android 11+
 * with a short timeout. Returns null when there is no permission or no fix — the composer says so
 * instead of attaching a place at 0,0.
 */
@SuppressLint("MissingPermission") // guarded by grantedCoarseLocation() on the first line
suspend fun currentLocation(context: Context, timeoutMs: Long = 10_000): GeoPoint? = withContext(Dispatchers.IO) {
    if (!grantedCoarseLocation(context)) return@withContext null
    val manager = context.getSystemService(LocationManager::class.java) ?: return@withContext null

    val last = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
        .maxByOrNull { it.time }

    // A cached fix from ten minutes ago is fine; one from another country is not.
    if (last != null && System.currentTimeMillis() - last.time < FRESH_MS) return@withContext last.toGeo()
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext last?.toGeo()
    val provider = when {
        grantedFineLocation(context) && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ->
            LocationManager.GPS_PROVIDER

        manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
        manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
        else -> return@withContext null
    }
    val live = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { continuation ->
            runCatching {
                manager.getCurrentLocation(
                    provider,
                    null,
                    { runnable -> runnable.run() },
                ) { location ->
                    if (continuation.isActive) continuation.resume(location?.toGeo())
                }
            }.onFailure { if (continuation.isActive) continuation.resume(null) }
        }
    }
    // No live fix (indoors, no provider): the old cached position still beats nothing.
    live ?: last?.toGeo()
}

private const val FRESH_MS = 120_000L

private fun Location.toGeo(): GeoPoint = GeoPoint(latitude, longitude, geoLabel(latitude, longitude))

/** Web Mercator slippy-map maths, shared by the place picker and its tests. */
const val TILE = 256f

fun worldSize(zoom: Int): Float = TILE * 2f.pow(zoom)

fun worldX(longitude: Double, zoom: Int): Float =
    (((longitude + 180.0) / 360.0) * worldSize(zoom)).toFloat()

fun worldY(latitude: Double, zoom: Int): Float {
    val rad = latitude.coerceIn(-85.0, 85.0) * PI / 180.0
    return ((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * worldSize(zoom)).toFloat()
}

fun lonOf(x: Float, zoom: Int): Double = x / worldSize(zoom) * 360.0 - 180.0

fun latOf(y: Float, zoom: Int): Double {
    val n = PI - 2.0 * PI * y / worldSize(zoom)
    return Math.toDegrees(atan(0.5 * (exp(n) - exp(-n))))
}

/** Keeps the same geography under the pin when the zoom changes. */
fun rescale(center: Offset, from: Int, to: Int): Offset {
    val scale = worldSize(to) / worldSize(from)
    return Offset(center.x * scale, center.y * scale)
}
