package com.fieldmark.app

import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.domain.TaxonIndex
import com.fieldmark.app.domain.editDistance
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.domain.tallyStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

class TaxonSearchTest {
    companion object {
        private lateinit var index: TaxonIndex

        /** Parses the bundled asset the same way TaxonomySeeder does, without needing a Context. */
        @BeforeClass
        @JvmStatic
        fun load() {
            val taxa = File("src/main/assets/taxonomy.tsv").readLines().drop(1).filter { it.isNotBlank() }.map { line ->
                val c = line.split('\t')
                val kind = when (c[2]) {
                    "S" -> TaxonKind.SPECIES
                    "P" -> TaxonKind.PROVISIONAL
                    "G" -> TaxonKind.GENUS
                    else -> TaxonKind.GROUP
                }
                Taxon(
                    id = c[0], sortOrder = c[1].toLong(), kind = kind, commonName = c[3], scientificName = c[4],
                    aliases = c[5], alphaCode = c[6], familyCommon = c[7], familyScientific = c[8],
                    abaCode = c[9].toIntOrNull(), hawaiiOnly = c[10] == "1", note = c.getOrElse(11) { "" },
                    countsAsSpecies = kind == TaxonKind.SPECIES || kind == TaxonKind.PROVISIONAL,
                )
            }
            index = TaxonIndex(taxa)
        }

        private fun top(query: String, hawaii: Boolean = false) = index.search(query, hawaii).taxa.map { it.commonName }
    }

    @Test fun bandingCodeFindsSpecies() = assertEquals("American Robin", top("AMRO").first())

    @Test fun commonNamePrefix() = assertEquals("Northern Cardinal", top("northern card").first())

    @Test fun scientificName() = assertEquals("Northern Cardinal", top("Cardinalis cardinalis").first())

    @Test fun genusSpuhAndMembers() {
        val results = top("spizella")
        assertTrue(results.contains("Spizella sp."))
        assertTrue(results.contains("Chipping Sparrow"))
    }

    @Test fun peepGroup() = assertEquals("peep sp.", top("peep").first())

    @Test fun typoFallsBackToFuzzy() {
        val result = index.search("empidax", includeHawaii = false)
        assertTrue(result.fuzzy)
        assertEquals("Empidonax sp.", result.taxa.first().commonName)
        // Real Empidonax flycatchers rank above the look-alike genus Empidonomus.
        val firstOther = result.taxa.indexOfFirst { !it.scientificName.startsWith("Empidonax") }
        assertTrue(firstOther == -1 || firstOther > 10)
    }

    @Test fun oldSibleyNameFindsCurrentSpecies() = assertEquals("Canada Jay", top("gray jay").first())

    @Test fun yellowWarblerStillFound() = assertTrue(top("yellow warbler").take(2).contains("Northern Yellow Warbler"))

    @Test fun spacingAndApostrophesIgnored() = assertTrue(top("le conte").any { it.startsWith("LeConte") })

    @Test fun hawaiiHiddenByDefault() {
        val hidden = index.search("apapane", includeHawaii = false)
        assertTrue(hidden.taxa.isEmpty())
        assertEquals(1, hidden.hiddenHawaiiMatches)
        assertEquals("Apapane", top("apapane", hawaii = true).first())
    }

    @Test fun editDistanceCountsTranspositions() {
        assertEquals(1, editDistance("robni", "robin"))
        assertEquals(2, editDistance("empidax", "empidonax"))
    }

    @Test fun indexCoversAbaList() {
        // ABA v8.19 (1,161) plus the 2026 splits: Prairie Willet, American Egret, Western Marsh Wren.
        assertEquals(1164, index.taxa.count { it.kind == TaxonKind.SPECIES })
        assertEquals(index.taxa.size, index.taxa.map { it.id }.toSet().size)
    }
}

class StatsTest {
    private fun record(id: Long, list: Long, taxon: String, count: Int?, seen: Boolean, heard: Boolean, state: String, day: Long) =
        ObservationRecord(
            obsId = id, checklistId = list, taxonId = taxon, count = count, seen = seen, heard = heard,
            dateEpochDay = day, startMinuteOfDay = 420, locationName = "Park", county = "Travis", state = state,
            commonName = taxon, scientificName = "", sortOrder = taxon.length.toLong(),
            countsAsSpecies = !taxon.endsWith("sp."), kind = TaxonKind.SPECIES,
        )

    private val records = listOf(
        record(1, 1, "Robin", 3, seen = true, heard = false, state = "TX", day = 100),
        record(2, 2, "Robin", 12, seen = true, heard = true, state = "TX", day = 105),
        record(3, 2, "Owl", null, seen = false, heard = true, state = "TX", day = 105),
        record(4, 3, "Robin", 1, seen = true, heard = false, state = "OK", day = 110),
        record(5, 3, "peep sp.", 40, seen = true, heard = false, state = "OK", day = 110),
    )

    @Test fun tallies() {
        val robin = tallySpecies(records).first { it.taxonId == "Robin" }
        assertEquals(3, robin.lists)
        assertEquals(16, robin.total)
        assertEquals(12, robin.maxCount)
        assertEquals(2L, robin.maxCountChecklistId)
        assertEquals(100L, robin.firstEpochDay)
        val owl = tallySpecies(records).first { it.taxonId == "Owl" }
        assertTrue(owl.heardOnly)
        assertEquals(0, owl.total)
    }

    @Test fun statesCountOnlyRealSpecies() {
        val lists = listOf(Checklist(id = 1, state = "TX"), Checklist(id = 2, state = "TX"), Checklist(id = 3, state = "OK"))
        val states = tallyStates(lists, records)
        assertEquals(2, states.getValue("TX").species)
        assertEquals(2, states.getValue("TX").lists)
        assertEquals(1, states.getValue("OK").species)
        assertEquals(41, states.getValue("OK").birds)
    }
}
