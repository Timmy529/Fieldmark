package com.fieldmark.app.ui.explore

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.fieldmark.app.location.Boundaries
import com.fieldmark.app.location.Boundary
import com.fieldmark.app.location.RegionLocator
import com.fieldmark.app.ui.components.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sinh
import kotlin.math.tan

/** Web-Mercator "world units": the whole world is [WORLD] across, so a unit is about 38 m at the equator. */
internal object Mercator {
    const val WORLD = 1_048_576.0
    private const val EARTH_KM = 40_075.017

    fun x(lon: Double) = (lon + 180) / 360 * WORLD
    fun y(lat: Double) = (0.5 - ln(tan(PI / 4 + Math.toRadians(lat) / 2)) / (2 * PI)) * WORLD
    fun lon(x: Double) = x / WORLD * 360 - 180
    fun lat(y: Double) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / WORLD))))

    /** World units per kilometre at [lat]. */
    fun perKm(lat: Double) = WORLD / (EARTH_KM * cos(Math.toRadians(lat)))
}

/** What the map shows: the world point at its centre and pixels per world unit. */
data class MapCamera(val x: Double, val y: Double, val scale: Double) {
    /** Zooms by [zoom] around, and pans by, screen positions measured from the middle of the map. */
    fun moved(fromCentre: Offset, pan: Offset, zoom: Float): MapCamera {
        val s = (scale * zoom).coerceIn(MIN_SCALE, MAX_SCALE)
        return MapCamera(
            x = (x + fromCentre.x / scale - (fromCentre.x + pan.x) / s).coerceIn(0.0, Mercator.WORLD),
            y = (y + fromCentre.y / scale - (fromCentre.y + pan.y) / s).coerceIn(0.0, Mercator.WORLD),
            scale = s,
        )
    }

    companion object {
        private const val MIN_SCALE = 0.0006
        private const val MAX_SCALE = 1.0

        /** Fits a box of coordinates into [width] x [height] pixels. */
        fun fit(minLat: Double, minLon: Double, maxLat: Double, maxLon: Double, width: Int, height: Int): MapCamera {
            val x0 = Mercator.x(minLon)
            val x1 = Mercator.x(maxLon)
            val y0 = Mercator.y(maxLat)
            val y1 = Mercator.y(minLat)
            val scale = min(width / (x1 - x0), height / (y1 - y0)).coerceIn(MIN_SCALE, MAX_SCALE)
            return MapCamera((x0 + x1) / 2, (y0 + y1) / 2, scale)
        }

        fun lower48(width: Int, height: Int) = fit(24.0, -125.0, 50.0, -66.0, width, height)

        /** Close enough to see the search circle with some room around it. */
        fun around(lat: Double, lon: Double, radiusKm: Int, width: Int, height: Int): MapCamera {
            val across = 2.6 * radiusKm * Mercator.perKm(lat)
            return MapCamera(Mercator.x(lon), Mercator.y(lat), (min(width, height) / across).coerceIn(MIN_SCALE, MAX_SCALE))
        }
    }
}

/** Boundary shapes ready to draw. County shapes are only made once they come into view. */
private class MapShapes(outlines: Boundaries, private val counties: Boundaries) {
    class Shape(val path: Path, val minX: Double, val minY: Double, val maxX: Double, val maxY: Double)

    val states: List<Shape> = outlines.regions.map { shape(it, outlines.scale) }
    private val countyRegions = counties.regions.filter { it.isCounty }
    private val countyShapes = HashMap<Boundary, Shape>()

    fun countiesIn(minX: Double, minY: Double, maxX: Double, maxY: Double): List<Shape> {
        val s = counties.scale
        val minLat = Mercator.lat(maxY) * s
        val maxLat = Mercator.lat(minY) * s
        val minLon = Mercator.lon(minX) * s
        val maxLon = Mercator.lon(maxX) * s
        return countyRegions
            .filter { it.maxLat >= minLat && it.minLat <= maxLat && it.maxLon >= minLon && it.minLon <= maxLon }
            .map { countyShapes.getOrPut(it) { shape(it, s) } }
    }

    private fun shape(b: Boundary, scale: Int): Shape {
        val path = Path().apply { fillType = PathFillType.EvenOdd }
        for (ring in b.rings) {
            for (i in 0 until ring.size / 2) {
                val x = Mercator.x(ring[2 * i + 1].toDouble() / scale).toFloat()
                val y = Mercator.y(ring[2 * i].toDouble() / scale).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        return Shape(
            path,
            minX = Mercator.x(b.minLon.toDouble() / scale), minY = Mercator.y(b.maxLat.toDouble() / scale),
            maxX = Mercator.x(b.maxLon.toDouble() / scale), maxY = Mercator.y(b.minLat.toDouble() / scale),
        )
    }

    companion object {
        /** Kept between visits to the tab: reading the outlines takes a moment. */
        @Volatile private var loaded: MapShapes? = null

        fun load(context: Context, locator: RegionLocator): MapShapes = loaded
            ?: MapShapes(Boundaries.load(context, "geo/outlines.bin"), locator.boundaries).also { loaded = it }
    }
}

/** Below this many degrees across, county lines are drawn too. */
private const val COUNTY_VIEW_DEGREES = 12.0

/**
 * A map of the US and Canada drawn from boundaries bundled with the app, so it needs no connection
 * and no map service learns where you're looking. Drag, pinch, and tap to pick a spot.
 */
@Composable
fun ExploreMap(
    camera: MapCamera?,
    onCameraChange: (MapCamera) -> Unit,
    onSize: (Int, Int) -> Unit,
    spot: Spot?,
    /** Search circle to draw around [spot], if the search uses one. */
    radiusKm: Int?,
    onTap: (latitude: Double, longitude: Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = app()
    val shapes by produceState<MapShapes?>(null) {
        value = withContext(Dispatchers.Default) { MapShapes.load(app, app.regionLocator) }
    }
    val currentCamera by rememberUpdatedState(camera)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnCamera by rememberUpdatedState(onCameraChange)
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    val cs = MaterialTheme.colorScheme
    val water = cs.surfaceContainerHighest
    val land = cs.surfaceContainerLowest
    val countyLine = cs.outlineVariant
    val stateLine = cs.outline
    val accent = cs.primary

    /** Zooms for the buttons, holding the picked spot still if it's in view (else the middle of the map). */
    fun zoomBy(factor: Float) {
        val c = camera ?: return
        val anchor = spot?.let {
            Offset(((Mercator.x(it.longitude) - c.x) * c.scale).toFloat(), ((Mercator.y(it.latitude) - c.y) * c.scale).toFloat())
        }?.takeIf { abs(it.x) <= mapSize.width / 2f && abs(it.y) <= mapSize.height / 2f }
        onCameraChange(c.moved(anchor ?: Offset.Zero, Offset.Zero, factor))
    }

    Box(modifier) {
        Canvas(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .semantics { contentDescription = "Map of the US and Canada. Tap a spot to see its birds, or use Near me." }
                .onSizeChanged { mapSize = it; onSize(it.width, it.height) }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val middle = Offset(size.width / 2f, size.height / 2f)
                        currentCamera?.let { currentOnCamera(it.moved(centroid - pan - middle, pan, zoom)) }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures { at ->
                        currentCamera?.let { c ->
                            currentOnTap(
                                Mercator.lat(c.y + (at.y - size.height / 2f) / c.scale),
                                Mercator.lon(c.x + (at.x - size.width / 2f) / c.scale),
                            )
                        }
                    }
                },
        ) {
            drawRect(water)
            val c = camera ?: return@Canvas
            val s = shapes ?: return@Canvas
            val halfW = size.width / 2 / c.scale
            val halfH = size.height / 2 / c.scale
            val minX = c.x - halfW
            val maxX = c.x + halfW
            val minY = c.y - halfH
            val maxY = c.y + halfH
            val scale = c.scale.toFloat()
            fun screen(x: Double, y: Double) =
                Offset(((x - c.x) * c.scale).toFloat() + size.width / 2, ((y - c.y) * c.scale).toFloat() + size.height / 2)

            withTransform({
                translate(size.width / 2 - (c.x * c.scale).toFloat(), size.height / 2 - (c.y * c.scale).toFloat())
                scale(scale, scale, Offset.Zero)
            }) {
                val states = s.states.filter { it.maxX >= minX && it.minX <= maxX && it.maxY >= minY && it.minY <= maxY }
                states.forEach { drawPath(it.path, land) }
                if (Mercator.lon(maxX) - Mercator.lon(minX) < COUNTY_VIEW_DEGREES) {
                    val line = Stroke(width = 0.75.dp.toPx() / scale)
                    s.countiesIn(minX, minY, maxX, maxY).forEach { drawPath(it.path, countyLine, style = line) }
                }
                val line = Stroke(width = 1.25.dp.toPx() / scale)
                states.forEach { drawPath(it.path, stateLine, style = line) }
            }

            if (spot != null) {
                val at = screen(Mercator.x(spot.longitude), Mercator.y(spot.latitude))
                if (radiusKm != null) {
                    val r = (radiusKm * Mercator.perKm(spot.latitude) * c.scale).toFloat()
                    drawCircle(accent, r, at, alpha = 0.15f)
                    drawCircle(accent, r, at, style = Stroke(2.dp.toPx()))
                }
                drawCircle(cs.onPrimary, 7.dp.toPx(), at)
                drawCircle(accent, 5.dp.toPx(), at)
            }
        }
        Column(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
            FilledTonalIconButton(onClick = { zoomBy(1.8f) }) {
                Icon(Icons.Filled.Add, contentDescription = "Zoom in")
            }
            FilledTonalIconButton(onClick = { zoomBy(1 / 1.8f) }) {
                Icon(Icons.Filled.Remove, contentDescription = "Zoom out")
            }
        }
    }
}
