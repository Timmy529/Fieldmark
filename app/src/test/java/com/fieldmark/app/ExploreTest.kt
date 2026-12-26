package com.fieldmark.app

import com.fieldmark.app.data.BirdPhoto
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.data.TaxonomySplits
import com.fieldmark.app.domain.SpeciesCount
import com.fieldmark.app.domain.isNewerVersion
import com.fieldmark.app.domain.matchNearby
import com.fieldmark.app.ui.explore.MapCamera
import com.fieldmark.app.ui.explore.Mercator
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class ExploreTest {
    private val inatIds = File("src/main/assets/guide/extra.tsv").readLines().filter { it.isNotBlank() }
        .associate { val c = it.split('\t'); c[0] to c.getOrElse(2) { "" }.toLongOrNull() }

    private val taxa = File("src/main/assets/taxonomy.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { line ->
        val c = line.split('\t')
        val kind = when (c[2]) {
            "S" -> TaxonKind.SPECIES
            "P" -> TaxonKind.PROVISIONAL
            "G" -> TaxonKind.GENUS
            else -> TaxonKind.GROUP
        }
        Taxon(
            id = c[0], sortOrder = c[1].toLong(), kind = kind, commonName = c[3], scientificName = c[4],
            aliases = c[5], inatId = inatIds[c[0]],
        )
    }

    private fun place(state: String, lat: Double, lon: Double, month: Int? = null) =
        TaxonomySplits.Place(state, lat, lon, month?.let { LocalDate.of(2026, it, 15).toEpochDay() })

    @Test
    fun matchesByNameAndRanksByRecords() {
        val birds = matchNearby(
            taxa,
            listOf(
                SpeciesCount(1, "Turdus migratorius", "American Robin", 5),
                SpeciesCount(2, "Cardinalis cardinalis", "Northern Cardinal", 9),
                SpeciesCount(3, "Not abird", "Unlisted Bird", 100),
            ),
            place("TX", 30.27, -97.74),
        )
        assertEquals(listOf("Northern Cardinal", "American Robin"), birds.map { it.taxon.commonName })
        assertEquals(listOf(9, 5), birds.map { it.records })
    }

    @Test
    fun lumpedSpeciesArePlacedByMap() {
        val egret = matchNearby(taxa, listOf(SpeciesCount(1, "Ardea alba", "Great Egret", 3)), place("TX", 29.3, -94.8))
        assertEquals("American Egret", egret.single().taxon.commonName)
        val willet = listOf(SpeciesCount(1, "Tringa semipalmata", "Willet", 3))
        assertEquals("Prairie Willet", matchNearby(taxa, willet, place("CO", 39.0, -104.0)).single().taxon.commonName)
        assertEquals("Prairie Willet", matchNearby(taxa, willet, place("TX", 29.3, -94.8, month = 1)).single().taxon.commonName)
        assertEquals("Prairie/Saltmarsh Willet", matchNearby(taxa, willet, place("TX", 29.3, -94.8, month = 6)).single().taxon.commonName)
    }

    @Test
    fun versionsCompareByNumber() {
        assertTrue(isNewerVersion("1.10.0", "1.9.2"))
        assertTrue(isNewerVersion("v1.3.1", "1.3"))
        assertFalse(isNewerVersion("1.3.0", "1.3.0"))
        assertFalse(isNewerVersion("1.2.9", "1.3.0"))
    }

    @Test
    fun photoSizesStayWithinTheOriginal() {
        val (id, small) = BirdPhoto.parse("sp:X y\tcommons/thumb/a/ab/Bird.jpg/{w}px-Bird.jpg\t800\tSomeone\tCC BY 2.0\tBird.jpg")!!
        assertEquals("sp:X y", id)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/thumb/a/ab/Bird.jpg/250px-Bird.jpg", small.url(BirdPhoto.THUMB))
        assertTrue(small.url(BirdPhoto.LARGE).contains("/500px-"))
    }

    @Test
    fun bundledPhotosBelongToKnownTaxa() {
        val photos = File("src/main/assets/guide/photos.tsv").readLines().filter { it.isNotBlank() }
        val ids = taxa.map { it.id }.toSet()
        photos.forEach { line ->
            val (id, photo) = BirdPhoto.parse(line) ?: error("Bad line: $line")
            assertTrue(id, id in ids)
            assertTrue(line, photo.artist.isNotBlank() && photo.license.isNotBlank())
        }
        assertTrue("only ${photos.size} photos", photos.size > 900)
    }

    @Test
    fun mapProjectionRoundTripsAndZoomKeepsThePointUnderYourFinger() {
        assertEquals(30.27, Mercator.lat(Mercator.y(30.27)), 1e-6)
        assertEquals(-97.74, Mercator.lon(Mercator.x(-97.74)), 1e-6)
        val before = MapCamera.lower48(1080, 900)
        val finger = Offset(200f, -120f)
        val after = before.moved(finger, Offset.Zero, 2f)
        assertEquals(before.x + finger.x / before.scale, after.x + finger.x / after.scale, 1e-3)
        assertEquals(before.y + finger.y / before.scale, after.y + finger.y / after.scale, 1e-3)
    }
}
