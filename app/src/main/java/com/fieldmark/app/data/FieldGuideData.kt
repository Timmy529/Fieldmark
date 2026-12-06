package com.fieldmark.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream

/** Field-guide text for one species, from Wikipedia (CC BY-SA 4.0). */
data class WikiEntry(
    val title: String,
    val url: String,
    val about: String,
    val sections: List<Pair<String, String>>,
    val facts: List<String>,
)

/**
 * Read-only data bundled with the app by tools/build_guide.py: Wikipedia text and the species
 * recorded in each state/province (from iNaturalist research-grade observations).
 */
class FieldGuideData(private val context: Context) {

    /** Taxon keys in taxonomy.tsv row order; the guide files index species by row. */
    private val rowKeys: List<String> by lazy {
        context.assets.open("taxonomy.tsv").bufferedReader().useLines { lines ->
            lines.drop(1).filter { it.isNotBlank() }.map { it.substringBefore('\t') }.toList()
        }
    }
    private val rowOf: Map<String, Int> by lazy { rowKeys.withIndex().associate { it.value to it.index } }

    /** State/province code -> (taxon id -> number of iNaturalist records there). */
    private val regions: Map<String, Map<String, Int>> by lazy {
        context.assets.open("guide/regions.tsv").bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }.associate { line ->
                val code = line.substringBefore('\t')
                val species = line.substringAfter('\t').split(',').filter { it.isNotEmpty() }.associate { pair ->
                    val (row, count) = pair.split(':')
                    rowKeys[row.toInt()] to count.toInt()
                }
                code to species
            }
        }
    }

    /** Species recorded in [state], with record counts (a rough commonness signal), or null if unknown. */
    fun regionSpecies(state: String): Map<String, Int>? = regions[state]

    val regionCodes: Set<String> get() = regions.keys

    /** wiki.fmw layout: entries are stored in zlib-compressed blocks of [blockSize] rows. */
    private class WikiIndex(val blockSize: Int, val offsets: IntArray, val lengths: IntArray)

    private val wikiIndex: WikiIndex by lazy {
        context.assets.openFd("guide/wiki.fmw").use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { ch ->
                val head = ByteBuffer.allocate(16)
                ch.read(head, fd.startOffset)
                head.flip()
                head.getInt() // magic "FMW2"
                head.getInt() // row count
                val blockSize = head.getInt()
                val blocks = head.getInt()
                val table = ByteBuffer.allocate(blocks * 8)
                ch.read(table, fd.startOffset + 16)
                table.flip()
                val offsets = IntArray(blocks)
                val lengths = IntArray(blocks)
                for (i in 0 until blocks) {
                    offsets[i] = table.getInt()
                    lengths[i] = table.getInt()
                }
                WikiIndex(blockSize, offsets, lengths)
            }
        }
    }

    /** The most recently decoded block, since you often look at neighbouring species. */
    private var cachedBlock: Pair<Int, JSONArray>? = null

    private fun block(index: WikiIndex, b: Int): JSONArray {
        cachedBlock?.let { (n, arr) -> if (n == b) return arr }
        val bytes = context.assets.openFd("guide/wiki.fmw").use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { ch ->
                val buf = ByteBuffer.allocate(index.lengths[b])
                ch.read(buf, fd.startOffset + index.offsets[b])
                buf.array()
            }
        }
        val arr = JSONArray(InflaterInputStream(bytes.inputStream()).bufferedReader().readText())
        cachedBlock = b to arr
        return arr
    }

    @Synchronized
    fun wiki(taxonId: String): WikiEntry? {
        val row = rowOf[taxonId] ?: return null
        val index = wikiIndex
        val b = row / index.blockSize
        if (b >= index.offsets.size) return null
        val json = block(index, b).optJSONObject(row % index.blockSize) ?: return null
        val sections = json.optJSONArray("s")
        val facts = json.optJSONArray("f")
        return WikiEntry(
            title = json.getString("t"),
            url = json.getString("u"),
            about = json.getString("a"),
            sections = (0 until (sections?.length() ?: 0)).map { i ->
                val pair = sections!!.getJSONArray(i)
                pair.getString(0) to pair.getString(1)
            },
            facts = (0 until (facts?.length() ?: 0)).map { facts!!.getString(it) },
        )
    }
}
