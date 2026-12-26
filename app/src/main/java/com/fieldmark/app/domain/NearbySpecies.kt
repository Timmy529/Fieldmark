package com.fieldmark.app.domain

import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.data.TaxonomySplits
import java.time.LocalDate

/** Time-of-year choices in Explore: seasons and single months. */
data class Season(val label: String, val months: List<Int>) {
    companion object {
        private val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val ANY = Season("Any time", emptyList())
        val all = listOf(
            ANY,
            Season("Spring", listOf(3, 4, 5)),
            Season("Summer", listOf(6, 7, 8)),
            Season("Fall", listOf(9, 10, 11)),
            Season("Winter", listOf(12, 1, 2)),
        ) + monthNames.mapIndexed { i, name -> Season(name, listOf(i + 1)) }

        fun thisMonth(today: LocalDate = LocalDate.now()) = Season("This month", listOf(today.monthValue))
    }
}

/** A species as iNaturalist names it, with its number of records in the searched area. */
data class SpeciesCount(val inatId: Long, val scientificName: String, val commonName: String, val count: Int)

data class NearbyBird(val taxon: Taxon, val records: Int)

/**
 * Matches iNaturalist's [counts] to Fieldmark's species, most-recorded first. Species iNaturalist
 * still lumps ("Willet") are placed by [place] the way imported records are; birds that aren't on
 * the ABA list are left out.
 */
fun matchNearby(taxa: List<Taxon>, counts: List<SpeciesCount>, place: TaxonomySplits.Place): List<NearbyBird> {
    val species = taxa.filter { it.kind == TaxonKind.SPECIES || it.kind == TaxonKind.PROVISIONAL }
    val byId = taxa.associateBy { it.id }
    val byScientific = species.associateBy { it.scientificName.lowercase() }
    val byAlias = buildMap { species.forEach { t -> t.aliasList.forEach { putIfAbsent(it.lowercase(), t) } } }
    // Species split in 2026 share their parent's iNaturalist id, so names are tried first.
    val byInat = buildMap { species.forEach { t -> t.inatId?.let { putIfAbsent(it, t) } } }
    return counts.mapNotNull { c ->
        val match = byScientific[c.scientificName.lowercase()]
            ?: byAlias[c.scientificName.lowercase()]
            ?: byInat[c.inatId]
            ?: return@mapNotNull null
        val id = TaxonomySplits.migrateNamed(match.id, c.commonName, place)
        (byId[id] ?: match) to c.count
    }
        .groupBy({ it.first }, { it.second })
        .map { (taxon, records) -> NearbyBird(taxon, records.sum()) }
        .sortedWith(compareByDescending<NearbyBird> { it.records }.thenBy { it.taxon.sortOrder })
}
