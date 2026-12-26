package com.fieldmark.app.location

import android.content.Context
import java.io.DataInputStream

/** One county, province or state outline from a bundled boundary file. */
class Boundary(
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

/** Boundaries read from the format written by tools/build_geo.py; [scale] is units per degree. */
class Boundaries(val scale: Int, val regions: List<Boundary>) {
    companion object {
        fun load(context: Context, asset: String): Boundaries =
            DataInputStream(context.assets.open(asset).buffered()).use(::read)

        private fun read(input: DataInputStream): Boundaries {
            val magic = ByteArray(4).also { input.readFully(it) }
            require(String(magic) == "FMG2") { "Unexpected boundary file" }
            val scale = input.readInt()
            val count = input.readUnsignedShort()
            val regions = ArrayList<Boundary>(count)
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
                regions += Boundary(kind == 0, String(code), String(name, Charsets.UTF_8), minLat, minLon, maxLat, maxLon, rings)
            }
            return Boundaries(scale, regions)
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
    }
}
