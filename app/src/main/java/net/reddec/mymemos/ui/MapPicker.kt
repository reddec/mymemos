package net.reddec.mymemos.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.reddec.mymemos.R
import net.reddec.mymemos.data.GeoPoint
import net.reddec.mymemos.data.Tiles
import net.reddec.mymemos.data.currentLocation
import net.reddec.mymemos.data.geoLabel
import kotlin.math.floor
import net.reddec.mymemos.data.TILE
import net.reddec.mymemos.data.latOf
import net.reddec.mymemos.data.lonOf
import net.reddec.mymemos.data.rescale
import net.reddec.mymemos.data.worldSize
import net.reddec.mymemos.data.worldX
import net.reddec.mymemos.data.worldY

private const val MIN_ZOOM = 3
private const val MAX_ZOOM = 19

/**
 * Pick a place on a map, for the rare note about somewhere you are not standing. The pin stays in
 * the middle and the map moves under it: nothing to hit on a phone. Tiles are OpenStreetMap raster
 * tiles — no Play Services, no key, nothing fetched while the picker is closed. It renders inside
 * the composer, not on top of it: one sheet at a time.
 */
@Composable
fun MapPicker(
    start: GeoPoint?,
    onPick: (GeoPoint) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val tiles = remember { Tiles() }
    val scope = rememberCoroutineScope()
    val loaded = remember { mutableStateMapOf<String, ImageBitmap>() }

    var zoom by remember { mutableIntStateOf(15) }
    var center by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(Unit) {
        val known = start
        if (known != null) {
            center = Offset(worldX(known.longitude, zoom), worldY(known.latitude, zoom))
            return@LaunchedEffect
        }
        // No place yet and a fix can take seconds: show the world to drag around, then zoom in
        // when the position lands. An ocean tile at street zoom helps nobody.
        zoom = MIN_ZOOM
        center = Offset(worldX(0.0, zoom), worldY(0.0, zoom))
        val here = currentLocation(context) ?: return@LaunchedEffect
        zoom = 15
        center = Offset(worldX(here.longitude, zoom), worldY(here.latitude, zoom))
    }

    val middle = center
    val picked = middle?.let {
        val latitude = latOf(it.y, zoom)
        val longitude = lonOf(it.x, zoom)
        GeoPoint(latitude, longitude, geoLabel(latitude, longitude))
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Kicker("Pick a place")
            Spacer(Modifier.weight(1f))
            IconAction(painterResource(R.drawable.ic_ms_close), "Close", size = 15.dp, onClick = onDismiss)
        }
        Spacer(Modifier.height(12.dp))

        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val widthPx = with(density) { maxWidth.toPx() }
            val heightPx = with(density) { maxHeight.toPx() }

            // Everything visible, plus a tile of margin so a drag does not open onto nothing.
            LaunchedEffect(zoom, middle, widthPx, heightPx) {
                val held = middle ?: return@LaunchedEffect
                loadAround(zoom, held, widthPx + 2 * TILE, heightPx + 2 * TILE, tiles, loaded, scope)
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(zoom) {
                        detectDragGestures { change, delta ->
                            change.consume()
                            val held = middle ?: Offset(0f, 0f)
                            center = Offset(
                                (held.x - delta.x).coerceIn(0f, worldSize(zoom)),
                                (held.y - delta.y).coerceIn(0f, worldSize(zoom)),
                            )
                        }
                    }
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    heldTiles(zoom, middle ?: Offset(0f, 0f), loaded, this)
                }
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, Color.White, CircleShape)
                )
                Column(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ZoomButton(R.drawable.ic_mdi_light_plus, "Zoom in") {
                        val next = (zoom + 1).coerceAtMost(MAX_ZOOM)
                        center = rescale(middle ?: Offset(0f, 0f), zoom, next)
                        zoom = next
                    }
                    ZoomButton(R.drawable.ic_mdi_minus, "Zoom out") {
                        val next = (zoom - 1).coerceAtLeast(MIN_ZOOM)
                        center = rescale(middle ?: Offset(0f, 0f), zoom, next)
                        zoom = next
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            picked?.place ?: "Getting the map…",
            style = Editorial.meta,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Meta("Drag to move the pin")
            Spacer(Modifier.weight(1f))
            PrimaryCompactButton(
                text = "Use this place",
                enabled = picked != null,
                onClick = { picked?.let(onPick) },
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun ZoomButton(icon: Int, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), description, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onBackground)
    }
}

private fun DrawScope.heldTiles(zoom: Int, middle: Offset, loaded: Map<String, ImageBitmap>, scope: DrawScope) {
    val left = middle.x - scope.size.width / 2f
    val top = middle.y - scope.size.height / 2f
    for (ty in floor(top / TILE).toInt()..floor((top + scope.size.height) / TILE).toInt()) {
        for (tx in floor(left / TILE).toInt()..floor((left + scope.size.width) / TILE).toInt()) {
            val bitmap = loaded["$zoom/$tx/$ty"] ?: continue
            scope.drawImage(bitmap, topLeft = Offset(tx * TILE - left, ty * TILE - top))
        }
    }
}

private fun loadAround(
    zoom: Int,
    middle: Offset,
    width: Float,
    height: Float,
    tiles: Tiles,
    loaded: MutableMap<String, ImageBitmap>,
    scope: CoroutineScope,
) {
    val left = middle.x - width / 2f
    val top = middle.y - height / 2f
    val span = 1 shl zoom
    for (ty in floor(top / TILE).toInt()..floor((top + height) / TILE).toInt()) {
        if (ty < 0 || ty >= span) continue
        for (tx in floor(left / TILE).toInt()..floor((left + width) / TILE).toInt()) {
            val wrapped = ((tx % span) + span) % span
            val key = "$zoom/$tx/$ty"
            if (loaded.containsKey(key)) continue
            scope.launch {
                val bitmap = tiles.load(zoom, wrapped, ty) ?: return@launch
                loaded[key] = bitmap
            }
        }
    }
}
