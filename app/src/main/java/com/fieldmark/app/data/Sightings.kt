package com.fieldmark.app.data

import com.fieldmark.app.domain.SpeciesCount
import org.json.JSONObject
import java.util.Locale

/** Looks up which birds have been recorded around a point, from iNaturalist's research-grade records. */
class Sightings(private val online: Online) {
    suspend fun near(latitude: Double, longitude: Double, radiusKm: Int, months: List<Int>): List<SpeciesCount> {
        // Two decimals is about a kilometre: plenty for these radii, without sending your exact spot.
        val base = "https://api.inaturalist.org/v1/observations/species_counts?taxon_id=$BIRDS&quality_grade=research" +
            String.format(Locale.ROOT, "&lat=%.2f&lng=%.2f", latitude, longitude) +
            "&radius=$radiusKm&per_page=$PER_PAGE" +
            if (months.isEmpty()) "" else "&month=" + months.joinToString(",")
        val out = mutableListOf<SpeciesCount>()
        var page = 1
        while (true) {
            val json = JSONObject(online.text("$base&page=$page"))
            val results = json.getJSONArray("results")
            for (i in 0 until results.length()) {
                val r = results.getJSONObject(i)
                val taxon = r.getJSONObject("taxon")
                out += SpeciesCount(
                    inatId = taxon.getLong("id"),
                    scientificName = taxon.getString("name"),
                    commonName = taxon.optString("preferred_common_name"),
                    count = r.getInt("count"),
                )
            }
            if (results.length() == 0 || page * PER_PAGE >= json.optInt("total_results") || page == MAX_PAGES) return out
            page++
        }
    }

    private companion object {
        const val BIRDS = 3
        const val PER_PAGE = 500
        const val MAX_PAGES = 3
    }
}
