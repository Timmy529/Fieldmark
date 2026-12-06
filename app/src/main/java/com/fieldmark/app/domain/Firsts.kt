package com.fieldmark.app.domain

import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.countyKey
import java.time.LocalDate

/** Which personal "firsts" adding a species to a list would be. */
data class Firsts(val lifer: Boolean, val state: Boolean, val county: Boolean, val year: Boolean) {
    val any get() = lifer || state || county || year

    /** The single most notable first, for compact badges. */
    fun headline(stateCode: String, listYear: Int?): String? = when {
        lifer -> "Lifer"
        state && stateCode.isNotBlank() -> "New for $stateCode"
        county -> "New county bird"
        year && listYear != null -> "First of $listYear"
        else -> null
    }
}

/** Answers "have I recorded this species before?" questions, ignoring one checklist. */
class FirstsIndex(records: List<ObservationRecord>, rule: LifeListRule = LifeListRule()) {
    private class Seen(val checklistId: Long, val state: String, val county: String, val year: Int?)

    private val byTaxon: Map<String, List<Seen>> = records.filter { rule.counts(it) }.groupBy({ it.taxonId }) {
        Seen(it.checklistId, it.state, countyKey(it.county), it.dateEpochDay?.let { d -> LocalDate.ofEpochDay(d).year })
    }

    /** Number of species recorded anywhere, for "Lifer #382" messages. */
    val lifeCount: Int get() = byTaxon.size

    fun firsts(taxonId: String, countsAsSpecies: Boolean, excludeChecklistId: Long, state: String, county: String, year: Int?): Firsts {
        if (!countsAsSpecies) return Firsts(false, false, false, false)
        val seen = byTaxon[taxonId].orEmpty().filter { it.checklistId != excludeChecklistId }
        val key = countyKey(county)
        return Firsts(
            lifer = seen.isEmpty(),
            state = state.isNotBlank() && seen.none { it.state == state },
            county = key.isNotBlank() && seen.none { it.state == state && it.county == key },
            year = year != null && seen.none { it.year == year },
        )
    }

    fun hasRecorded(taxonId: String) = byTaxon.containsKey(taxonId)
}
