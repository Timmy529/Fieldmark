package com.fieldmark.app.domain

import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import java.time.LocalDate

/** Which birds to show by what you've logged. */
enum class Logged {
    ANY,

    /** Not on your life list. */
    NEW_TO_ME,

    /** Not on this year's list. */
    NEW_THIS_YEAR,

    /** On your life list, plus the "sp." and custom entries you've used. */
    MINE,
}

/** Which birds to show by whether they've been recorded in your area. */
enum class Area { ANY, IN, OUT }

data class BirdFilter(
    val logged: Logged = Logged.ANY,
    val area: Area = Area.ANY,
    /** Only "sp." and custom entries; the other filters are about species, so they're off. */
    val unidentified: Boolean = false,
)

/** What you've recorded, as the filters need it. */
class LoggedBirds(tallies: Map<String, SpeciesTally>, private val thisYear: Set<String>) {
    private val life = tallies.values.filter { it.onLifeList }.mapTo(HashSet()) { it.taxonId }
    private val otherEntries = tallies.values.filter { !it.countsAsSpecies }.mapTo(HashSet()) { it.taxonId }

    fun matches(t: Taxon, logged: Logged): Boolean = when (logged) {
        Logged.ANY -> true
        Logged.NEW_TO_ME -> t.isListedSpecies && t.id !in life
        Logged.NEW_THIS_YEAR -> t.isListedSpecies && t.id !in thisYear
        Logged.MINE -> t.id in life || t.id in otherEntries
    }
}

/** Species that count toward [year]'s list. */
fun yearSpecies(records: List<ObservationRecord>, rule: LifeListRule, year: Int): Set<String> =
    records.filter { r -> rule.counts(r) && r.dateEpochDay?.let { LocalDate.ofEpochDay(it).year } == year }
        .mapTo(HashSet()) { it.taxonId }

/** A full species on the bundled list, as opposed to an "sp." or custom entry. */
val Taxon.isListedSpecies: Boolean
    get() = countsAsSpecies && (kind == TaxonKind.SPECIES || kind == TaxonKind.PROVISIONAL)

/** Whether [t] passes the filter. [areaRecords] is null when no area has been chosen; then area filters match nothing. */
fun BirdFilter.keeps(t: Taxon, birds: LoggedBirds, areaRecords: Map<String, Int>?): Boolean {
    if (unidentified) return t.isUnidentified || t.kind == TaxonKind.CUSTOM
    return birds.matches(t, logged) && when (area) {
        Area.ANY -> true
        Area.IN -> areaRecords != null && t.id in areaRecords
        Area.OUT -> areaRecords != null && t.isListedSpecies && t.id !in areaRecords
    }
}

/** Orders for lists of birds. */
enum class BirdSort(val label: String) {
    FAMILY("Bird family"),
    FAMILY_AZ("Bird family (A–Z)"),
    RAREST("Rarest first"),
    COMMONEST("Most common first"),
    REPORTED("Most reported"),
    NAME("Name (A–Z)"),
}

/** A run of birds under a heading, or with none when the order isn't grouped. */
data class BirdSection(val header: String?, val taxa: List<Taxon>)

/** The heading a bird goes under when grouped by family. */
fun familyHeader(t: Taxon): String = when (t.kind) {
    TaxonKind.CUSTOM -> "Your custom entries"
    TaxonKind.PROVISIONAL -> "Exotics & birds of unknown origin"
    else -> t.familyCommon.ifBlank { "Other" }
}

/** Kinds whose heading isn't a family name; they go after the families. */
private val notFamilies = setOf(TaxonKind.PROVISIONAL, TaxonKind.CUSTOM)

private const val NO_CODE = 0
private const val EXTINCT = 6

private fun rarityHeader(code: Int) = when (code) {
    1 -> "Common and widespread (ABA code 1)"
    2 -> "Local or harder to find (ABA code 2)"
    3 -> "Rare, but found every year (ABA code 3)"
    4 -> "Casual, a handful of records (ABA code 4)"
    5 -> "Accidental, very few records (ABA code 5)"
    EXTINCT -> "Extinct or no longer found (ABA code 6)"
    else -> "Exotics & birds without a rarity code"
}

/**
 * Sorts [taxa] and groups them under headings. The rarity orders go by ABA code, then by [records]
 * (how often each bird has been reported) within a code. Birds that can't be ranked come last:
 * extinct ones and those without a code, then "sp." and custom entries.
 */
fun sortBirds(taxa: List<Taxon>, sort: BirdSort, records: Map<String, Int>): List<BirdSection> {
    val inOrder = taxa.sortedBy { it.sortOrder }
    fun reported(t: Taxon) = records[t.id] ?: 0
    return when (sort) {
        BirdSort.FAMILY -> inOrder.sections(::familyHeader)
        BirdSort.FAMILY_AZ -> inOrder.sections(::familyHeader)
            .sortedWith(compareBy({ it.taxa.first().kind in notFamilies }, { it.header }))
        BirdSort.RAREST, BirdSort.COMMONEST -> {
            val rarestFirst = sort == BirdSort.RAREST
            val (species, others) = inOrder.partition { it.isListedSpecies }
            val ranked = species.sortedWith(
                compareBy(
                    { t ->
                        when (val code = t.abaCode ?: NO_CODE) {
                            NO_CODE -> 11
                            EXTINCT -> 10
                            else -> if (rarestFirst) -code else code
                        }
                    },
                    { t -> if (rarestFirst) reported(t) else -reported(t) },
                )
            )
            ranked.sections { rarityHeader(it.abaCode ?: NO_CODE) } + others.sections { "Unidentified & custom entries" }
        }
        BirdSort.REPORTED -> listOf(BirdSection(null, inOrder.sortedByDescending(::reported)))
        BirdSort.NAME -> listOf(BirdSection(null, inOrder.sortedBy { normalizeForSearch(it.commonName) }))
    }.filter { it.taxa.isNotEmpty() }
}

private fun List<Taxon>.sections(header: (Taxon) -> String): List<BirdSection> =
    groupBy(header).map { (h, ts) -> BirdSection(h, ts) }
