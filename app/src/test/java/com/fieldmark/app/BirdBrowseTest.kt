package com.fieldmark.app

import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.domain.Area
import com.fieldmark.app.domain.BirdFilter
import com.fieldmark.app.domain.BirdSort
import com.fieldmark.app.domain.LifeListRule
import com.fieldmark.app.domain.Logged
import com.fieldmark.app.domain.LoggedBirds
import com.fieldmark.app.domain.keeps
import com.fieldmark.app.domain.sortBirds
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.domain.yearSpecies
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class BirdBrowseTest {
    private fun taxon(id: String, order: Long, family: String, code: Int?, kind: TaxonKind = TaxonKind.SPECIES, counts: Boolean = true) =
        Taxon(id = id, sortOrder = order, kind = kind, commonName = id, scientificName = id, familyCommon = family, abaCode = code, countsAsSpecies = counts)

    private val teal = taxon("Teal", 1, "Ducks", 1)
    private val garganey = taxon("Garganey", 2, "Ducks", 4)
    private val auk = taxon("Great Auk", 3, "Auks", 6)
    private val robin = taxon("Robin", 4, "Thrushes", 1)
    private val fieldfare = taxon("Fieldfare", 5, "Thrushes", 4)
    private val thrushSp = taxon("thrush sp.", 6, "Thrushes", null, TaxonKind.GENUS, counts = false)
    private val exotic = taxon("Bulbul", 7, "Bulbuls", null, TaxonKind.PROVISIONAL)
    private val custom = taxon("Backyard mystery", 8, "", null, TaxonKind.CUSTOM, counts = false)
    private val all = listOf(teal, garganey, auk, robin, fieldfare, thrushSp, exotic, custom)

    private val reports = mapOf("Teal" to 50, "Robin" to 900, "Garganey" to 7, "Fieldfare" to 3)

    private fun record(t: Taxon, year: Int, seen: Boolean = true) = ObservationRecord(
        obsId = 1, checklistId = 1, taxonId = t.id, count = 1, seen = seen, heard = !seen,
        dateEpochDay = LocalDate.of(year, 5, 1).toEpochDay(), startMinuteOfDay = null, locationName = "", county = "", state = "TX",
        commonName = t.commonName, scientificName = t.scientificName, sortOrder = t.sortOrder, countsAsSpecies = t.countsAsSpecies, kind = t.kind,
    )

    private fun logged(rule: LifeListRule, vararg records: ObservationRecord) =
        LoggedBirds(tallySpecies(records.toList(), rule).associateBy { it.taxonId }, yearSpecies(records.toList(), rule, 2026))

    private fun shown(filter: BirdFilter, birds: LoggedBirds, area: Map<String, Int>? = mapOf("Teal" to 50, "Robin" to 9)) =
        all.filter { filter.keeps(it, birds, area) }.map { it.id }

    private val mine = logged(LifeListRule(), record(robin, 2025), record(teal, 2026), record(thrushSp, 2026))

    @Test
    fun filtersByWhatYouveLogged() {
        assertEquals(all.map { it.id }, shown(BirdFilter(), mine))
        assertEquals(listOf("Garganey", "Great Auk", "Fieldfare", "Bulbul"), shown(BirdFilter(Logged.NEW_TO_ME), mine))
        assertEquals(listOf("Garganey", "Great Auk", "Robin", "Fieldfare", "Bulbul"), shown(BirdFilter(Logged.NEW_THIS_YEAR), mine))
        assertEquals(listOf("Teal", "Robin", "thrush sp."), shown(BirdFilter(Logged.MINE), mine))
        assertEquals(listOf("thrush sp.", "Backyard mystery"), shown(BirdFilter(unidentified = true), mine))
    }

    @Test
    fun filtersByAreaAndCombines() {
        assertEquals(listOf("Teal", "Robin"), shown(BirdFilter(area = Area.IN), mine))
        assertEquals(listOf("Garganey", "Great Auk", "Fieldfare", "Bulbul"), shown(BirdFilter(area = Area.OUT), mine))
        assertEquals(listOf("Robin"), shown(BirdFilter(Logged.NEW_THIS_YEAR, Area.IN), mine))
        assertEquals(emptyList<String>(), shown(BirdFilter(Logged.MINE, Area.OUT), mine))
        // No area chosen yet: nothing can be said to be in or out of it.
        assertEquals(emptyList<String>(), shown(BirdFilter(area = Area.OUT), mine, area = null))
    }

    @Test
    fun heardOnlyBirdsStayNewWhenTheyDontCount() {
        val heard = record(robin, 2026, seen = false)
        assertEquals(true, "Robin" in shown(BirdFilter(Logged.NEW_TO_ME), logged(LifeListRule(heardOnlyCounts = false), heard)))
        assertEquals(true, "Robin" in shown(BirdFilter(Logged.NEW_THIS_YEAR), logged(LifeListRule(heardOnlyCounts = false), heard)))
        assertEquals(false, "Robin" in shown(BirdFilter(Logged.NEW_TO_ME), logged(LifeListRule(), heard)))
    }

    @Test
    fun sortsByFamily() {
        val list = sortBirds(all.reversed(), BirdSort.FAMILY, reports)
        assertEquals(listOf("Ducks", "Auks", "Thrushes", "Exotics & birds of unknown origin", "Your custom entries"), list.map { it.header })
        assertEquals(listOf("Robin", "Fieldfare", "thrush sp."), list[2].taxa.map { it.id })
        val az = sortBirds(all, BirdSort.FAMILY_AZ, reports).map { it.header }
        assertEquals(listOf("Auks", "Ducks", "Thrushes", "Exotics & birds of unknown origin", "Your custom entries"), az)
    }

    @Test
    fun sortsByRarityWithUnrankedBirdsLast() {
        val tail = listOf("Great Auk", "Bulbul", "thrush sp.", "Backyard mystery")
        val rarest = sortBirds(all, BirdSort.RAREST, reports)
        assertEquals(listOf("Fieldfare", "Garganey", "Teal", "Robin") + tail, rarest.flatMap { it.taxa }.map { it.id })
        assertEquals("Casual, a handful of records (ABA code 4)", rarest.first().header)
        val commonest = sortBirds(all, BirdSort.COMMONEST, reports)
        assertEquals(listOf("Robin", "Teal", "Garganey", "Fieldfare") + tail, commonest.flatMap { it.taxa }.map { it.id })
    }

    @Test
    fun ungroupedSorts() {
        val reported = sortBirds(all, BirdSort.REPORTED, reports).single()
        assertEquals(null, reported.header)
        assertEquals(listOf("Robin", "Teal", "Garganey", "Fieldfare"), reported.taxa.take(4).map { it.id })
        assertEquals("Backyard mystery", sortBirds(all, BirdSort.NAME, reports).single().taxa.first().id)
        assertEquals(0, sortBirds(emptyList(), BirdSort.NAME, reports).size)
    }

    @Test
    fun headingsAreUniqueForTheWholeChecklist() {
        val taxa = java.io.File("src/main/assets/taxonomy.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { line ->
            val c = line.split('\t')
            val kind = mapOf("S" to TaxonKind.SPECIES, "P" to TaxonKind.PROVISIONAL, "G" to TaxonKind.GENUS)[c[2]] ?: TaxonKind.GROUP
            taxon(c[0], c[1].toLong(), c[7], c[9].toIntOrNull(), kind, kind == TaxonKind.SPECIES || kind == TaxonKind.PROVISIONAL)
        }
        BirdSort.entries.forEach { sort ->
            val sections = sortBirds(taxa, sort, emptyMap())
            assertEquals(sections.size, sections.map { it.header }.distinct().size)
            assertEquals(taxa.size, sections.sumOf { it.taxa.size })
        }
    }
}
