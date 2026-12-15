package com.fieldmark.app.data

import java.time.LocalDate

/**
 * Species split in the 2026 taxonomy (AOS 67th Supplement, eBird/Clements 2026) where one
 * daughter kept the old key, so records made before the split need sorting out by place and
 * season. A record that can't be placed goes to the slash entry (e.g. "Prairie/Saltmarsh
 * Willet"), as eBird does; the observation editor lets you pick the species later.
 */
object TaxonomySplits {
    data class Place(val state: String, val latitude: Double?, val longitude: Double?, val dateEpochDay: Long?) {
        val month: Int? get() = dateEpochDay?.let { LocalDate.ofEpochDay(it).monthValue }
    }

    class Split(
        /** Key the lumped species used, now held by one of the daughters. */
        val fromId: String,
        /** Names the lumped species went by; a record still carrying one of these is pre-split. */
        val lumpedNames: Set<String>,
        /** The slash entry for records that can't be placed (null if every record can be). */
        val slashId: String?,
        /** The daughters, for choosing one by hand. */
        val choices: List<String>,
        val assign: (Place) -> String,
    )

    const val PRAIRIE_WILLET = "sp:Tringa inornata"
    const val SALTMARSH_WILLET = "sp:Tringa semipalmata"
    const val WILLET_SLASH = "group:willet"
    const val WESTERN_MARSH_WREN = "sp:Cistothorus paludicola"
    const val EASTERN_MARSH_WREN = "sp:Cistothorus palustris"
    const val MARSH_WREN_SLASH = "group:marsh-wren"
    const val AMERICAN_EGRET = "sp:Ardea egretta"
    const val GREAT_WHITE_EGRET = "sp:Ardea alba"

    /** Atlantic and Gulf coast states and provinces, where Saltmarsh Willets breed. */
    private val willetCoast = setOf(
        "NL", "NS", "NB", "PE", "QC", "ME", "NH", "MA", "RI", "CT", "NY", "NJ", "DE", "MD", "DC", "VA",
        "NC", "SC", "GA", "FL", "AL", "MS", "LA", "TX",
    )

    /**
     * Rough inland test for coastal states: Saltmarsh Willets stay on the coast, so a willet
     * well inland (Austin, Atlanta, Albany) is a Prairie Willet.
     */
    private fun inland(state: String, lat: Double, lon: Double): Boolean = when (state) {
        "TX" -> lat >= 30.0 || lon <= -98.0
        "LA", "MS", "AL" -> lat >= 31.0
        "GA" -> lon <= -82.5
        "SC" -> lon <= -80.6
        "NC" -> lon <= -78.3
        "VA" -> lon <= -77.6
        "MD" -> lon <= -77.0
        "NY" -> lat >= 41.3
        "NJ" -> lon <= -74.7 && lat >= 40.2
        "QC" -> lon <= -70.0
        else -> false
    }

    private val willet = Split(
        fromId = SALTMARSH_WILLET,
        lumpedNames = setOf("Willet"),
        slashId = WILLET_SLASH,
        choices = listOf(PRAIRIE_WILLET, SALTMARSH_WILLET),
    ) { p ->
        val month = p.month
        when {
            p.state.isNotBlank() && p.state !in willetCoast -> PRAIRIE_WILLET // inland and Pacific
            // Saltmarsh Willets winter in South America.
            month != null && (month >= 11 || month <= 2) -> PRAIRIE_WILLET
            p.state.isNotBlank() && p.latitude != null && p.longitude != null &&
                inland(p.state, p.latitude, p.longitude) -> PRAIRIE_WILLET
            else -> WILLET_SLASH
        }
    }

    private val marshWest = setOf("AK", "WA", "OR", "CA", "NV", "ID", "MT", "UT", "AZ", "NM", "BC", "AB", "YT", "NT")
    private val marshBoth = setOf("WY", "CO", "NE", "KS", "OK", "TX", "SK", "ND", "SD")

    private val marshWren = Split(
        fromId = EASTERN_MARSH_WREN,
        lumpedNames = setOf("Marsh Wren"),
        slashId = MARSH_WREN_SLASH,
        choices = listOf(WESTERN_MARSH_WREN, EASTERN_MARSH_WREN),
    ) { p ->
        val lon = p.longitude
        when {
            // eBird: the western third goes to Western, the eastern third to Eastern; birds in
            // between (Wyoming and Nebraska south through central Texas) can't be placed by map.
            lon != null && lon <= -105.0 -> WESTERN_MARSH_WREN
            lon != null && lon >= -96.0 -> EASTERN_MARSH_WREN
            lon != null -> MARSH_WREN_SLASH
            p.state in marshWest -> WESTERN_MARSH_WREN
            p.state in marshBoth || p.state.isBlank() -> MARSH_WREN_SLASH
            else -> EASTERN_MARSH_WREN
        }
    }

    private val greatEgret = Split(
        fromId = GREAT_WHITE_EGRET,
        lumpedNames = setOf("Great Egret"),
        slashId = null,
        choices = listOf(AMERICAN_EGRET, GREAT_WHITE_EGRET),
    ) { p ->
        // Great White Egret is a casual visitor to the Aleutians; every other North American
        // Great Egret is an American Egret.
        val lon = p.longitude
        if (p.state == "AK" && lon != null && (lon <= -164.0 || lon >= 170.0)) GREAT_WHITE_EGRET else AMERICAN_EGRET
    }

    val all = listOf(willet, marshWren, greatEgret)
    private val byFrom = all.associateBy { it.fromId }
    private val bySlash = all.filter { it.slashId != null }.associateBy { it.slashId!! }

    /** Splits whose old records need moving, keyed by the taxonomy version they arrived in. */
    const val VERSION = "2026"

    /** The species a pre-split record of [taxonId] becomes at [place], or [taxonId] if unaffected. */
    fun migrate(taxonId: String, place: Place): String = byFrom[taxonId]?.assign?.invoke(place) ?: taxonId

    /**
     * For imported records that say which name they were logged under (eBird, backups): a
     * record still named e.g. "Willet" is sorted out by place; "Saltmarsh Willet" is left alone.
     */
    fun migrateNamed(taxonId: String, recordedName: String, place: Place): String {
        val split = byFrom[taxonId] ?: return taxonId
        return if (split.lumpedNames.any { it.equals(recordedName.trim(), ignoreCase = true) }) split.assign(place) else taxonId
    }

    /** The species a slash entry (or a split species) can be changed to by hand. */
    fun choicesFor(taxonId: String): List<String> = bySlash[taxonId]?.choices.orEmpty()
}

fun Checklist.place() = TaxonomySplits.Place(state, latitude, longitude, dateEpochDay)
