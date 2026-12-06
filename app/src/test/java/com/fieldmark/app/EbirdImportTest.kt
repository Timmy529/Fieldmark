package com.fieldmark.app

import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.EbirdImport
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class EbirdImportTest {
    private fun sp(sci: String, common: String, order: Long) = Taxon("sp:$sci", order, TaxonKind.SPECIES, common, sci)

    private val taxa = listOf(
        sp("Turdus migratorius", "American Robin", 1),
        sp("Cardinalis cardinalis", "Northern Cardinal", 2),
        sp("Cyanocitta cristata", "Blue Jay", 3),
        sp("Zenaida macroura", "Mourning Dove", 4),
        sp("Anas platyrhynchos", "Mallard", 5),
        sp("Anas diazi", "Mexican Duck", 6),
        Taxon("group:peep", 7, TaxonKind.GROUP, "peep sp.", "Calidris sp. (peep)", countsAsSpecies = false),
    )

    private val header = listOf(
        "Submission ID", "Common Name", "Scientific Name", "Taxonomic Order", "Count", "State/Province", "County",
        "Location ID", "Location", "Latitude", "Longitude", "Date", "Time", "Protocol", "Duration (Min)",
        "All Obs Reported", "Distance Traveled (km)", "Area Covered (ha)", "Number of Observers", "Breeding Code",
        "Observation Details", "Checklist Comments", "ML Catalog Numbers",
    )

    private fun row(sub: String, common: String, sci: String, count: String, date: String = "2026-05-22", time: String = "07:30 AM") =
        listOf(sub, common, sci, "1", count, "US-TN", "Shelby", "L1", "Ensley Bottoms", "35.06", "-90.14", date, time,
            "eBird - Traveling Count", "60", "1", "2.5", "", "1", "", "", "Windy.", "")

    private val file = listOf(
        header,
        row("S1", "American Robin", "Turdus migratorius", "3"),
        row("S1", "Northern Cardinal", "Cardinalis cardinalis", "X"),
        row("S1", "Blue Jay", "Cyanocitta cristata", "1"),
        row("S1", "Mallard/Mexican Duck", "Anas platyrhynchos/diazi", "2"),
        row("S1", "peep sp.", "Calidris sp. (peep)", "12"),
        row("S2", "Mourning Dove", "Zenaida macroura", "4", date = "2026-05-23", time = "06:05 PM"),
    )

    private val may22 = LocalDate.of(2026, 5, 22).toEpochDay()

    @Test
    fun importsChecklists() {
        val p = EbirdImport.plan(file, taxa, emptyList())
        assertEquals(2, p.newLists)
        val s1 = p.lists.first { it.checklist.externalId == "ebird:S1" }
        assertEquals("TN", s1.checklist.state)
        assertEquals(may22, s1.checklist.dateEpochDay)
        assertEquals(7 * 60 + 30, s1.checklist.startMinuteOfDay)
        assertEquals(60, s1.checklist.durationMinutes)
        assertNull(s1.observations.first { it.taxonId == "sp:Cardinalis cardinalis" }.count)
        assertEquals(18 * 60 + 5, p.lists.first { it.checklist.externalId == "ebird:S2" }.checklist.startMinuteOfDay)
        // The slash becomes an uncounted custom entry; "peep sp." maps to Fieldmark's own entry.
        assertTrue(s1.observations.any { it.taxonId == "group:peep" })
        assertEquals(listOf("Mallard/Mexican Duck"), p.newCustom.map { it.commonName })
        assertTrue(p.newCustom.none { it.countsAsSpecies })
    }

    @Test
    fun reimportingTheSameFileAddsNothing() {
        val first = EbirdImport.plan(file, taxa, emptyList())
        val existing = first.lists.mapIndexed { i, l ->
            EbirdImport.ExistingList(l.checklist.copy(id = i + 1L), l.observations.map { it.taxonId }.toSet())
        }
        val again = EbirdImport.plan(file, taxa, existing)
        assertEquals(0, again.newLists)
        assertEquals(2, again.alreadyImported)
        assertTrue(again.merges.isEmpty())
    }

    @Test
    fun mergesIntoAListLoggedInFieldmark() {
        val mine = Checklist(id = 7, dateEpochDay = may22, startMinuteOfDay = 7 * 60 + 15, locationName = "Ensley Bottoms")
        val existing = listOf(EbirdImport.ExistingList(mine, setOf("sp:Turdus migratorius", "sp:Cardinalis cardinalis", "sp:Blue Jay")))
        val p = EbirdImport.plan(file, taxa, existing)
        assertEquals(1, p.merges.size)
        assertEquals(7L, p.merges[0].existing.id)
        assertEquals("ebird:S1", p.merges[0].incoming.checklist.externalId)
        assertEquals(1, p.newLists) // S2 is still new
    }

    @Test
    fun doesNotMergeDifferentOutings() {
        val laterSameDay = Checklist(id = 8, dateEpochDay = may22, startMinuteOfDay = 15 * 60, locationName = "Ensley Bottoms")
        val otherBirds = Checklist(id = 9, dateEpochDay = may22, startMinuteOfDay = 7 * 60 + 30, locationName = "Backyard")
        val fromEbird = Checklist(id = 10, dateEpochDay = may22, externalId = "ebird:S999")
        val robinCardinal = setOf("sp:Turdus migratorius", "sp:Cardinalis cardinalis")
        val p = EbirdImport.plan(file, taxa, listOf(
            EbirdImport.ExistingList(laterSameDay, robinCardinal),
            EbirdImport.ExistingList(otherBirds, setOf("sp:Zenaida macroura", "sp:Anas diazi")),
            EbirdImport.ExistingList(fromEbird, robinCardinal),
        ))
        assertTrue(p.merges.isEmpty())
        assertEquals(2, p.newLists)
    }

    @Test
    fun dropsEbirdsHotspotNag() {
        val nag = row("S3", "Blue Jay", "Cyanocitta cristata", "1").toMutableList()
        nag[8] = "Noxubee NWR (Noxubee Co.) (please consider using more specific location/hotspot)"
        val p = EbirdImport.plan(listOf(header, nag), taxa, emptyList())
        assertEquals("Noxubee NWR (Noxubee Co.)", p.lists.single().checklist.locationName)
    }

    /** Runs against a real export when FIELDMARK_EBIRD_CSV points at one (not part of the normal suite). */
    @Test
    fun realExportIfProvided() {
        val path = System.getenv("FIELDMARK_EBIRD_CSV") ?: return
        val all = File("src/main/assets/taxonomy.tsv").readLines().drop(1).map { line ->
            val c = line.split('\t')
            val kind = mapOf("S" to TaxonKind.SPECIES, "P" to TaxonKind.PROVISIONAL, "G" to TaxonKind.GENUS, "X" to TaxonKind.GROUP).getValue(c[2])
            Taxon(c[0], c[1].toLong(), kind, c[3], c[4], aliases = c[5], countsAsSpecies = kind == TaxonKind.SPECIES || kind == TaxonKind.PROVISIONAL)
        }
        val rows = File(path).bufferedReader().use { EbirdImport.parseCsv(it) }
        val p = EbirdImport.plan(rows, all, emptyList())
        println("Real export: ${p.newLists} checklists, ${p.observations} birds, custom: ${p.newCustom.map { it.commonName }}, unmatched: ${p.unmatchedNames}")
        val existing = p.lists.mapIndexed { i, l -> EbirdImport.ExistingList(l.checklist.copy(id = i + 1L), l.observations.map { it.taxonId }.toSet()) }
        val again = EbirdImport.plan(rows, all, existing)
        println("Second import: ${again.newLists} new, ${again.alreadyImported} already imported, ${again.merges.size} merges")
        assertEquals(0, again.newLists)
        assertTrue(p.unmatchedNames.isEmpty())
    }
}
