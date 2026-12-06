package com.fieldmark.app.location

import android.content.Context
import java.io.DataInputStream
import kotlin.math.cos
import kotlin.math.sqrt

/** What the offline boundary lookup found for a point. */
data class RegionMatch(
    /** Two-letter state or province code. */
    val state: String,
    /** County name ("Travis"); blank for Canadian provinces. */
    val county: String,
    /** Distance in metres to the nearest boundary of the matched region. */
    val edgeDistanceM: Double,
    /** The neighbouring county across the nearest boundary, when that boundary is close. */
    val nearbyCounty: String? = null,
    /** True when the point is outside every region and this is just the closest one (e.g. offshore). */
    val nearestOnly: Boolean = false,
)

/**
 * Finds the US county or Canadian province containing a GPS point using boundaries bundled in
 * assets/geo/regions.bin (built by tools/build_geo.py), so it works with no signal and without
 * Google's geocoder.
 */
class RegionLocator(private val context: Context) {
    private class Region(
        val isCounty: Boolean,
        val state: String,
        val name: String,
        val minLat: Int,
        val minLon: Int,
        val maxLat: Int,
        val maxLon: Int,
        /** Each ring as interleaved lat, lon in scale units. */
        val rings: List<IntArray>,
    )

    private class Data(val scale: Int, val regions: List<Region>)

    private val data: Data by lazy { load() }

    private fun load(): Data {
        DataInputStream(context.assets.open("geo/regions.bin").buffered()).use { input ->
            val magic = ByteArray(4).also { input.readFully(it) }
            require(String(magic) == "FMG2") { "Unexpected boundary file" }
            val scale = input.readInt()
            val count = input.readUnsignedShort()
            val regions = ArrayList<Region>(count)
            repeat(count) {
                val kind = input.readUnsignedByte()
                val code = ByteArray(2).also { input.readFully(it) }
                val name = ByteArray(input.readUnsignedByte()).also { input.readFully(it) }
                val minLat = input.readInt()
                val minLon = input.readInt()
                val maxLat = input.readInt()
                val maxLon = input.readInt()
                val ringCount = input.readUnsignedShort()
                val rings = ArrayList<IntArray>(ringCount)
                repeat(ringCount) {
                    val n = readVarint(input)
                    val ring = IntArray(n * 2)
                    var lat = 0
                    var lon = 0
                    for (i in 0 until n) {
                        lat += unzigzag(readVarint(input))
                        lon += unzigzag(readVarint(input))
                        ring[2 * i] = lat
                        ring[2 * i + 1] = lon
                    }
                    rings += ring
                }
                regions += Region(kind == 0, String(code), String(name, Charsets.UTF_8), minLat, minLon, maxLat, maxLon, rings)
            }
            return Data(scale, regions)
        }
    }

    private fun readVarint(input: DataInputStream): Int {
        var result = 0
        var shift = 0
        while (true) {
            val b = input.readUnsignedByte()
            result = result or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }

    private fun unzigzag(n: Int): Int = (n ushr 1) xor -(n and 1)

    /** Loads the boundary data ahead of time (it takes a moment on first use). */
    fun warmUp() {
        data
    }

    fun locate(latitude: Double, longitude: Double): RegionMatch? {
        val d = data
        val lat = latitude * d.scale
        val lon = longitude * d.scale
        // Metres per scale unit, for distance-to-boundary checks.
        val kLat = 111_320.0 / d.scale
        val kLon = kLat * cos(Math.toRadians(latitude))

        fun contains(r: Region): Boolean {
            if (lat < r.minLat || lat > r.maxLat || lon < r.minLon || lon > r.maxLon) return false
            var inside = false
            for (ring in r.rings) {
                val n = ring.size / 2
                var j = n - 1
                for (i in 0 until n) {
                    val yi = ring[2 * i].toDouble()
                    val xi = ring[2 * i + 1].toDouble()
                    val yj = ring[2 * j].toDouble()
                    val xj = ring[2 * j + 1].toDouble()
                    if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
                    j = i
                }
            }
            return inside
        }

        fun edgeDistance(r: Region): Double {
            var best = Double.MAX_VALUE
            for (ring in r.rings) {
                val n = ring.size / 2
                for (i in 0 until n) {
                    val j = if (i == 0) n - 1 else i - 1
                    val ax = (ring[2 * j + 1] - lon) * kLon
                    val ay = (ring[2 * j] - lat) * kLat
                    val bx = (ring[2 * i + 1] - lon) * kLon
                    val by = (ring[2 * i] - lat) * kLat
                    val dx = bx - ax
                    val dy = by - ay
                    val len2 = dx * dx + dy * dy
                    val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                    val px = ax + t * dx
                    val py = ay + t * dy
                    val dist = sqrt(px * px + py * py)
                    if (dist < best) best = dist
                }
            }
            return best
        }

        // Only examine regions whose box is within ~30 km of the point.
        val pad = 30_000 / kLat
        val near = d.regions.filter {
            lat >= it.minLat - pad && lat <= it.maxLat + pad && lon >= it.minLon - pad * kLat / kLon &&
                lon <= it.maxLon + pad * kLat / kLon
        }
        val counties = near.filter { it.isCounty }
        val hit = counties.firstOrNull(::contains)
        if (hit != null) {
            val edge = edgeDistance(hit)
            val neighbour = if (edge < 500) {
                counties.filter { it !== hit }.minByOrNull(::edgeDistance)
                    ?.takeIf { edgeDistance(it) < edge + 300 }
            } else {
                null
            }
            return RegionMatch(
                state = hit.state,
                county = hit.name,
                edgeDistanceM = edge,
                nearbyCounty = neighbour?.let { if (it.state == hit.state) it.name else "${it.name}, ${it.state}" },
            )
        }
        near.filter { !it.isCounty }.firstOrNull(::contains)?.let {
            return RegionMatch(state = it.state, county = "", edgeDistanceM = edgeDistance(it))
        }
        // Offshore or just outside the simplified coastline: report the nearest county within 25 km.
        val nearest = counties.minByOrNull(::edgeDistance) ?: return null
        val dist = edgeDistance(nearest)
        return if (dist <= 25_000) {
            RegionMatch(nearest.state, nearest.name, dist, nearestOnly = true)
        } else {
            null
        }
    }

    /** Raw boundary bytes, served to the desktop companion's map. */
    fun rawBytes(): ByteArray = context.assets.open("geo/regions.bin").use { it.readBytes() }
}
