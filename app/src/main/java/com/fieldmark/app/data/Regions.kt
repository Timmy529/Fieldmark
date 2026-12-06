package com.fieldmark.app.data

import android.content.Context

data class Region(val code: String, val name: String, val country: String)

object Regions {
    val usStates = listOf(
        Region("AL", "Alabama", "US"), Region("AK", "Alaska", "US"), Region("AZ", "Arizona", "US"),
        Region("AR", "Arkansas", "US"), Region("CA", "California", "US"), Region("CO", "Colorado", "US"),
        Region("CT", "Connecticut", "US"), Region("DE", "Delaware", "US"),
        Region("DC", "District of Columbia", "US"), Region("FL", "Florida", "US"),
        Region("GA", "Georgia", "US"), Region("HI", "Hawaii", "US"), Region("ID", "Idaho", "US"),
        Region("IL", "Illinois", "US"), Region("IN", "Indiana", "US"), Region("IA", "Iowa", "US"),
        Region("KS", "Kansas", "US"), Region("KY", "Kentucky", "US"), Region("LA", "Louisiana", "US"),
        Region("ME", "Maine", "US"), Region("MD", "Maryland", "US"), Region("MA", "Massachusetts", "US"),
        Region("MI", "Michigan", "US"), Region("MN", "Minnesota", "US"), Region("MS", "Mississippi", "US"),
        Region("MO", "Missouri", "US"), Region("MT", "Montana", "US"), Region("NE", "Nebraska", "US"),
        Region("NV", "Nevada", "US"), Region("NH", "New Hampshire", "US"), Region("NJ", "New Jersey", "US"),
        Region("NM", "New Mexico", "US"), Region("NY", "New York", "US"),
        Region("NC", "North Carolina", "US"), Region("ND", "North Dakota", "US"), Region("OH", "Ohio", "US"),
        Region("OK", "Oklahoma", "US"), Region("OR", "Oregon", "US"), Region("PA", "Pennsylvania", "US"),
        Region("RI", "Rhode Island", "US"), Region("SC", "South Carolina", "US"),
        Region("SD", "South Dakota", "US"), Region("TN", "Tennessee", "US"), Region("TX", "Texas", "US"),
        Region("UT", "Utah", "US"), Region("VT", "Vermont", "US"), Region("VA", "Virginia", "US"),
        Region("WA", "Washington", "US"), Region("WV", "West Virginia", "US"),
        Region("WI", "Wisconsin", "US"), Region("WY", "Wyoming", "US"),
    )

    val provinces = listOf(
        Region("AB", "Alberta", "CA"), Region("BC", "British Columbia", "CA"), Region("MB", "Manitoba", "CA"),
        Region("NB", "New Brunswick", "CA"), Region("NL", "Newfoundland and Labrador", "CA"),
        Region("NS", "Nova Scotia", "CA"), Region("NT", "Northwest Territories", "CA"),
        Region("NU", "Nunavut", "CA"), Region("ON", "Ontario", "CA"), Region("PE", "Prince Edward Island", "CA"),
        Region("QC", "Quebec", "CA"), Region("SK", "Saskatchewan", "CA"), Region("YT", "Yukon", "CA"),
    )

    val all = usStates + provinces
    private val byCode = all.associateBy { it.code }
    private val byName = all.associateBy { it.name.lowercase() }

    /** Maps "TX", "tx", "Texas" to "TX"; anything unrecognized is returned trimmed. */
    fun normalize(input: String): String {
        val t = input.trim()
        if (t.isEmpty()) return ""
        byCode[t.uppercase()]?.let { return it.code }
        byName[t.lowercase()]?.let { return it.code }
        return t
    }

    fun displayName(code: String): String = byCode[code]?.name ?: code

    fun isUsState(code: String) = byCode[code]?.country == "US"

    /**
     * Tile-grid map positions (column, row) for the 50 states + DC: each state is one square,
     * placed to roughly match geography. Readable on a phone where real outlines would make
     * the Northeast too small to tap.
     */
    val tileGrid: Map<String, Pair<Int, Int>> = mapOf(
        "AK" to (0 to 0), "ME" to (10 to 0),
        "WI" to (5 to 1), "VT" to (9 to 1), "NH" to (10 to 1),
        "WA" to (0 to 2), "ID" to (1 to 2), "MT" to (2 to 2), "ND" to (3 to 2), "MN" to (4 to 2),
        "IL" to (5 to 2), "MI" to (6 to 2), "NY" to (8 to 2), "MA" to (9 to 2),
        "OR" to (0 to 3), "NV" to (1 to 3), "WY" to (2 to 3), "SD" to (3 to 3), "IA" to (4 to 3),
        "IN" to (5 to 3), "OH" to (6 to 3), "PA" to (7 to 3), "NJ" to (8 to 3), "CT" to (9 to 3),
        "RI" to (10 to 3),
        "CA" to (0 to 4), "UT" to (1 to 4), "CO" to (2 to 4), "NE" to (3 to 4), "MO" to (4 to 4),
        "KY" to (5 to 4), "WV" to (6 to 4), "VA" to (7 to 4), "MD" to (8 to 4), "DE" to (9 to 4),
        "AZ" to (1 to 5), "NM" to (2 to 5), "KS" to (3 to 5), "AR" to (4 to 5), "TN" to (5 to 5),
        "NC" to (6 to 5), "SC" to (7 to 5), "DC" to (8 to 5),
        "OK" to (3 to 6), "LA" to (4 to 6), "MS" to (5 to 6), "AL" to (6 to 6), "GA" to (7 to 6),
        "HI" to (0 to 7), "TX" to (3 to 7), "FL" to (8 to 7),
    )
    const val TILE_COLUMNS = 11
    const val TILE_ROWS = 8
}

/** Normalized key used to group county names typed in different ways. */
fun countyKey(county: String): String =
    county.trim().lowercase()
        .removeSuffix(" county").removeSuffix(" parish").removeSuffix(" borough")
        .trim()

/** County names by state code, from the US Census list bundled in assets/counties.tsv. */
class Counties(private val context: Context) {
    private val byState: Map<String, List<String>> by lazy {
        context.assets.open("counties.tsv").bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() }
                .map { it.split('\t') }
                .groupBy({ it[0] }, { it[1] })
        }
    }

    fun forState(code: String): List<String> = byState[code].orEmpty()
}
