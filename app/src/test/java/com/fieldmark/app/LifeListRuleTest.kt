package com.fieldmark.app

import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.domain.FirstsIndex
import com.fieldmark.app.domain.LifeListRule
import com.fieldmark.app.domain.overview
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.domain.tallyStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LifeListRuleTest {
    private fun record(list: Long, taxon: String, seen: Boolean, heard: Boolean, day: Long, state: String = "TN") =
        ObservationRecord(
            obsId = list * 100 + taxon.length, checklistId = list, taxonId = taxon, count = 1, seen = seen, heard = heard,
            dateEpochDay = day, startMinuteOfDay = 420, locationName = "Park", county = "Shelby", state = state,
            commonName = taxon, scientificName = "", sortOrder = taxon.length.toLong(),
            countsAsSpecies = true, kind = TaxonKind.SPECIES,
        )

    private val seenOnly = LifeListRule(heardOnlyCounts = false)

    private val records = listOf(
        record(1, "Barred Owl", seen = false, heard = true, day = 100),        // only ever heard
        record(1, "Carolina Wren", seen = false, heard = true, day = 100),     // heard first...
        record(2, "Carolina Wren", seen = true, heard = false, day = 200),     // ...seen later
        record(2, "Blue Jay", seen = true, heard = true, day = 200),
        record(3, "Wood Thrush", seen = false, heard = false, day = 300),      // unmarked (e.g. eBird import)
    )

    @Test
    fun defaultCountsEverything() {
        val tallies = tallySpecies(records)
        assertTrue(tallies.all { it.onLifeList })
        assertEquals(4, overview(emptyList(), records, tallies).species)
    }

    @Test
    fun seenOnlyDropsBirdsNeverSeen() {
        val tallies = tallySpecies(records, seenOnly).associateBy { it.taxonId }
        assertFalse(tallies.getValue("Barred Owl").onLifeList)
        assertTrue(tallies.getValue("Carolina Wren").onLifeList)
        assertTrue(tallies.getValue("Wood Thrush").onLifeList) // unmarked gets the benefit of the doubt
        val ov = overview(emptyList(), records, tallies.values.toList())
        assertEquals(3, ov.species)
        assertEquals(1, ov.heardOnlySpecies)
        // Sight/ear stats still see every record.
        assertEquals(3, ov.heardRecords)
    }

    @Test
    fun liferIsTheFirstSighting() {
        val index = FirstsIndex(records, seenOnly)
        // List 2's Carolina Wren is the lifer, since list 1 only heard it.
        assertTrue(index.firsts("Carolina Wren", true, excludeChecklistId = 2, state = "TN", county = "Shelby", year = 1970).lifer)
        assertFalse(index.hasRecorded("Barred Owl"))
        assertEquals(3, index.lifeCount)
        assertEquals(4, FirstsIndex(records).lifeCount)
    }

    @Test
    fun stateTotalsFollowTheRule() {
        val lists = (1L..3L).map { Checklist(id = it, state = "TN") }
        assertEquals(4, tallyStates(lists, records).getValue("TN").species)
        assertEquals(3, tallyStates(lists, records, seenOnly).getValue("TN").species)
    }
}
