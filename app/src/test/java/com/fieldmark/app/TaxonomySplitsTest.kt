package com.fieldmark.app

import com.fieldmark.app.data.TaxonomySplits
import com.fieldmark.app.data.TaxonomySplits.AMERICAN_EGRET
import com.fieldmark.app.data.TaxonomySplits.EASTERN_MARSH_WREN
import com.fieldmark.app.data.TaxonomySplits.GREAT_WHITE_EGRET
import com.fieldmark.app.data.TaxonomySplits.MARSH_WREN_SLASH
import com.fieldmark.app.data.TaxonomySplits.PRAIRIE_WILLET
import com.fieldmark.app.data.TaxonomySplits.SALTMARSH_WILLET
import com.fieldmark.app.data.TaxonomySplits.WESTERN_MARSH_WREN
import com.fieldmark.app.data.TaxonomySplits.WILLET_SLASH
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class TaxonomySplitsTest {
    private fun place(state: String, lat: Double? = null, lon: Double? = null, date: String? = null) =
        TaxonomySplits.Place(state, lat, lon, date?.let { LocalDate.parse(it).toEpochDay() })

    @Test
    fun willets() {
        fun w(p: TaxonomySplits.Place) = TaxonomySplits.migrate(SALTMARSH_WILLET, p)
        assertEquals(PRAIRIE_WILLET, w(place("UT", date = "2025-05-10")))                 // inland
        assertEquals(PRAIRIE_WILLET, w(place("CA", date = "2025-07-01")))                 // Pacific coast
        assertEquals(PRAIRIE_WILLET, w(place("FL", date = "2025-01-15")))                 // winter on the Gulf
        assertEquals(PRAIRIE_WILLET, w(place("TX", 30.27, -97.74, "2025-04-20")))         // Austin
        assertEquals(WILLET_SLASH, w(place("TX", 27.8, -97.4, "2025-05-01")))             // Corpus Christi, spring
        assertEquals(WILLET_SLASH, w(place("NJ", date = "2025-06-01")))                   // coast, no coordinates
        assertEquals(WILLET_SLASH, w(place("")))
    }

    @Test
    fun marshWrens() {
        fun m(p: TaxonomySplits.Place) = TaxonomySplits.migrate(EASTERN_MARSH_WREN, p)
        assertEquals(WESTERN_MARSH_WREN, m(place("CA", 38.0, -122.0)))
        assertEquals(EASTERN_MARSH_WREN, m(place("TN", 35.1, -90.0)))
        assertEquals(MARSH_WREN_SLASH, m(place("NE", 41.0, -100.0)))
        assertEquals(WESTERN_MARSH_WREN, m(place("WA")))
        assertEquals(EASTERN_MARSH_WREN, m(place("MS")))
        assertEquals(MARSH_WREN_SLASH, m(place("KS")))
    }

    @Test
    fun greatEgrets() {
        fun e(p: TaxonomySplits.Place) = TaxonomySplits.migrate(GREAT_WHITE_EGRET, p)
        assertEquals(AMERICAN_EGRET, e(place("MS", 32.3, -90.2)))
        assertEquals(AMERICAN_EGRET, e(place("TN")))
        assertEquals(GREAT_WHITE_EGRET, e(place("AK", 52.8, 173.2)))                     // Attu
    }

    @Test
    fun namedRecordsOnlyMoveWhenStillLumped() {
        val tn = place("TN", 35.1, -90.0)
        assertEquals(AMERICAN_EGRET, TaxonomySplits.migrateNamed(GREAT_WHITE_EGRET, "Great Egret", tn))
        assertEquals(GREAT_WHITE_EGRET, TaxonomySplits.migrateNamed(GREAT_WHITE_EGRET, "Great White Egret", tn))
        assertEquals(SALTMARSH_WILLET, TaxonomySplits.migrateNamed(SALTMARSH_WILLET, "Saltmarsh Willet", place("UT")))
        assertEquals("sp:Turdus migratorius", TaxonomySplits.migrate("sp:Turdus migratorius", tn))
        assertEquals(listOf(PRAIRIE_WILLET, SALTMARSH_WILLET), TaxonomySplits.choicesFor(WILLET_SLASH))
    }
}
