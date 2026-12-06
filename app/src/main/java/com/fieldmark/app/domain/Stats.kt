package com.fieldmark.app.domain

import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.countyKey

/**
 * What puts a species on your life, year, state and county lists. By default any bird you
 * identified counts, as in ABA and eBird listing. With [heardOnlyCounts] off, a bird you only
 * heard is still logged but doesn't add the species. Entries with neither box ticked (eBird
 * imports, which don't record it) get the benefit of the doubt.
 */
data class LifeListRule(val heardOnlyCounts: Boolean = true) {
    fun counts(seen: Boolean, heard: Boolean) = heardOnlyCounts || seen || !heard
    fun counts(r: ObservationRecord) = r.countsAsSpecies && counts(r.seen, r.heard)
}

/** Everything recorded for one species (or "sp." / custom entry) across a set of observations. */
data class SpeciesTally(
    val taxonId: String,
    val commonName: String,
    val scientificName: String,
    val sortOrder: Long,
    val countsAsSpecies: Boolean,
    /** A species with at least one record that counts under the [LifeListRule]. */
    val onLifeList: Boolean = countsAsSpecies,
    /** Number of checklists it appears on. */
    val lists: Int,
    /** Sum of counted individuals (uncounted "X" entries add nothing). */
    val total: Int,
    val maxCount: Int,
    val maxCountChecklistId: Long?,
    val seenRecords: Int,
    val heardRecords: Int,
    val firstEpochDay: Long?,
    val lastEpochDay: Long?,
) {
    val heardOnly get() = seenRecords == 0 && heardRecords > 0

    /** The total as shown to the user: "X" when it was only ever logged as present, uncounted. */
    val totalLabel get() = if (total == 0) "X" else "%,d".format(total)
}

fun tallySpecies(records: List<ObservationRecord>, rule: LifeListRule = LifeListRule()): List<SpeciesTally> =
    records.groupBy { it.taxonId }.map { (id, rs) ->
        val first = rs.first()
        val maxRecord = rs.filter { it.count != null }.maxByOrNull { it.count!! }
        val dates = rs.mapNotNull { it.dateEpochDay }
        SpeciesTally(
            taxonId = id,
            commonName = first.commonName,
            scientificName = first.scientificName,
            sortOrder = first.sortOrder,
            countsAsSpecies = first.countsAsSpecies,
            onLifeList = first.countsAsSpecies && rs.any { rule.counts(it.seen, it.heard) },
            lists = rs.map { it.checklistId }.distinct().size,
            total = rs.sumOf { it.count ?: 0 },
            maxCount = maxRecord?.count ?: 0,
            maxCountChecklistId = maxRecord?.checklistId,
            seenRecords = rs.count { it.seen },
            heardRecords = rs.count { it.heard },
            firstEpochDay = dates.minOrNull(),
            lastEpochDay = dates.maxOrNull(),
        )
    }.sortedBy { it.sortOrder }

data class Overview(
    val lists: Int,
    val species: Int,
    val otherTaxa: Int,
    val birds: Int,
    val minutes: Int,
    val records: Int,
    val seenRecords: Int,
    val heardRecords: Int,
    val bothRecords: Int,
    val speciesSeen: Int,
    val speciesHeard: Int,
    /** Species left off the totals because they were only heard (when heard-only birds don't count). */
    val heardOnlySpecies: Int,
)

fun overview(checklists: List<Checklist>, records: List<ObservationRecord>, tallies: List<SpeciesTally>) = Overview(
    lists = checklists.size,
    species = tallies.count { it.onLifeList },
    otherTaxa = tallies.count { !it.countsAsSpecies },
    birds = records.sumOf { it.count ?: 0 },
    minutes = checklists.sumOf { it.durationMinutes ?: 0 },
    records = records.size,
    seenRecords = records.count { it.seen },
    heardRecords = records.count { it.heard },
    bothRecords = records.count { it.seen && it.heard },
    speciesSeen = tallies.count { it.countsAsSpecies && it.seenRecords > 0 },
    speciesHeard = tallies.count { it.countsAsSpecies && it.heardRecords > 0 },
    heardOnlySpecies = tallies.count { it.countsAsSpecies && !it.onLifeList },
)

data class AreaTally(
    val key: String,
    val label: String,
    val species: Int,
    val lists: Int,
    val birds: Int,
)

/** Species/list/bird totals per state code. */
fun tallyStates(checklists: List<Checklist>, records: List<ObservationRecord>, rule: LifeListRule = LifeListRule()): Map<String, AreaTally> {
    val listsByState = checklists.filter { it.state.isNotBlank() }.groupBy { it.state }
    val recordsByState = records.groupBy { it.state }
    return listsByState.mapValues { (state, lists) ->
        val rs = recordsByState[state].orEmpty()
        AreaTally(
            key = state,
            label = state,
            species = rs.filter { rule.counts(it) }.map { it.taxonId }.distinct().size,
            lists = lists.size,
            birds = rs.sumOf { it.count ?: 0 },
        )
    }
}

/** Species/list/bird totals per county within one state. */
fun tallyCounties(checklists: List<Checklist>, records: List<ObservationRecord>, rule: LifeListRule = LifeListRule()): List<AreaTally> {
    val lists = checklists.groupBy { countyKey(it.county) }
    val recs = records.groupBy { countyKey(it.county) }
    return lists.map { (key, cls) ->
        val rs = recs[key].orEmpty()
        val label = cls.map { it.county.trim() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        AreaTally(
            key = key,
            label = label.ifBlank { "No county" },
            species = rs.filter { rule.counts(it) }.map { it.taxonId }.distinct().size,
            lists = cls.size,
            birds = rs.sumOf { it.count ?: 0 },
        )
    }.sortedWith(compareByDescending<AreaTally> { it.species }.thenBy { it.label })
}
