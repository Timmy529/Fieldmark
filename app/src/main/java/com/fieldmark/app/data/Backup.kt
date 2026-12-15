package com.fieldmark.app.data

import com.fieldmark.app.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Backups are one JSON file holding every list, observation and custom species, plus names for
 * the species used, so the Fieldmark desktop page can read it on its own. Restoring accepts
 * both this and the older v1 backups.
 */
object Backup {
    private const val FORMAT = "fieldmark-backup"
    private const val VERSION = 2

    data class Summary(val lists: Int, val observations: Int)

    /** Writes a full backup to [out]. */
    suspend fun export(repo: Repository, out: OutputStream): Summary = withContext(Dispatchers.IO) {
        val taxa = repo.allTaxa().associateBy { it.id }
        val observations = repo.allObservations()
        val byList = observations.groupBy { it.checklistId }
        val checklists = repo.allChecklists()
        val used = observations.map { it.taxonId }.toSet()
        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("exportedAt", System.currentTimeMillis())
            .put("taxonomy", TaxonomySplits.VERSION)
            .put("settings", JSONObject().put("heardOnlyCounts", repo.prefs.lifeListRule.value.heardOnlyCounts))
            .put("customTaxa", JSONArray().apply { repo.customTaxa().forEach { put(taxonJson(it)) } })
            .put("taxa", JSONArray().apply {
                taxa.values.filter { it.id in used }.sortedBy { it.sortOrder }.forEach { put(referenceJson(it)) }
            })
            .put("checklists", JSONArray().apply {
                checklists.forEach { c ->
                    put(checklistJson(c).put("observations", JSONArray().apply {
                        byList[c.id].orEmpty().forEach { o -> put(observationJson(o, taxa[o.taxonId])) }
                    }))
                }
            })
        val w = out.bufferedWriter()
        w.write(root.toString())
        w.flush()
        Summary(checklists.size, observations.size)
    }

    /** Names and grouping for a species used in the backup (read by the desktop page). */
    private fun referenceJson(t: Taxon) = JSONObject()
        .put("id", t.id).put("sortOrder", t.sortOrder).put("kind", t.kind.name)
        .put("commonName", t.commonName).put("scientificName", t.scientificName)
        .put("familyCommon", t.familyCommon).put("familyScientific", t.familyScientific)
        .put("countsAsSpecies", t.countsAsSpecies)
        .put("ebirdCode", t.ebirdCode)
        .putOpt("abaCode", t.abaCode)

    private fun taxonJson(t: Taxon) = JSONObject()
        .put("id", t.id).put("sortOrder", t.sortOrder)
        .put("commonName", t.commonName).put("scientificName", t.scientificName)
        .put("note", t.note).put("countsAsSpecies", t.countsAsSpecies)

    private fun checklistJson(c: Checklist) = JSONObject()
        .put("uuid", c.uuid).put("externalId", c.externalId)
        .putOpt("dateEpochDay", c.dateEpochDay)
        .putOpt("startMinuteOfDay", c.startMinuteOfDay)
        .put("locationName", c.locationName).put("county", c.county).put("state", c.state)
        .putOpt("latitude", c.latitude).putOpt("longitude", c.longitude).putOpt("accuracyM", c.accuracyM?.toDouble())
        .put("notes", c.notes)
        .putOpt("timerStartMillis", c.timerStartMillis)
        .putOpt("timerEndMillis", c.timerEndMillis)
        .putOpt("durationMinutes", c.durationMinutes)
        .put("inProgress", c.inProgress)
        .put("createdAt", c.createdAt).put("updatedAt", c.updatedAt)

    private fun observationJson(o: Observation, t: Taxon?) = JSONObject()
        .put("taxonId", o.taxonId)
        .put("commonName", t?.commonName.orEmpty()).put("scientificName", t?.scientificName.orEmpty())
        .putOpt("count", o.count)
        .put("seen", o.seen).put("heard", o.heard)
        .put("description", o.description)
        .put("createdAt", o.createdAt).put("updatedAt", o.updatedAt)

    data class Parsed(val custom: List<Taxon>, val lists: List<ImportedList>)

    /** Reads a backup file. */
    suspend fun read(repo: Repository, input: InputStream): Parsed = withContext(Dispatchers.IO) {
        val text = input.bufferedReader().readText()
        val root = runCatching { JSONObject(text) }.getOrNull()
        require(root != null && root.optString("format") == FORMAT) { "This file isn't a Fieldmark backup." }
        parse(repo, root)
    }

    private suspend fun parse(repo: Repository, root: JSONObject): Parsed {
        val known = repo.allTaxa()
        val byId = known.associateBy { it.id }
        val bySci = known.filter { it.kind != TaxonKind.CUSTOM }.associateBy { it.scientificName.lowercase() }
        val custom = root.optJSONArray("customTaxa").objects().map { o ->
            Taxon(
                id = o.getString("id"),
                sortOrder = o.optLong("sortOrder", Repository.CUSTOM_BASE_ORDER + 1),
                kind = TaxonKind.CUSTOM,
                commonName = o.getString("commonName"),
                scientificName = o.optString("scientificName"),
                familyCommon = "Your custom entries",
                note = o.optString("note"),
                countsAsSpecies = o.optBoolean("countsAsSpecies", false),
            )
        }
        val customIds = custom.map { it.id }.toSet()
        // Backups from before the 2026 splits hold e.g. "Willet" under the key Saltmarsh Willet now uses.
        val preSplit = root.optString("taxonomy") < TaxonomySplits.VERSION
        val lists = root.optJSONArray("checklists").objects().map { o ->
            val checklist = Checklist(
                uuid = o.optString("uuid"),
                externalId = o.optString("externalId"),
                dateEpochDay = o.optLongOrNull("dateEpochDay"),
                startMinuteOfDay = o.optLongOrNull("startMinuteOfDay")?.toInt(),
                locationName = o.optString("locationName"),
                county = o.optString("county"),
                state = o.optString("state"),
                latitude = o.optDoubleOrNull("latitude"),
                longitude = o.optDoubleOrNull("longitude"),
                accuracyM = o.optDoubleOrNull("accuracyM")?.toFloat(),
                notes = o.optString("notes"),
                timerStartMillis = o.optLongOrNull("timerStartMillis"),
                timerEndMillis = o.optLongOrNull("timerEndMillis"),
                durationMinutes = o.optLongOrNull("durationMinutes")?.toInt(),
                inProgress = o.optBoolean("inProgress", false),
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
            )
            val place = checklist.place()
            val observations = o.optJSONArray("observations").objects().mapNotNull { ob ->
                var taxonId = ob.getString("taxonId")
                if (taxonId !in byId && taxonId !in customIds) {
                    // The species list changed since the backup; match by scientific name.
                    taxonId = bySci[ob.optString("scientificName").lowercase()]?.id ?: return@mapNotNull null
                }
                taxonId = if (preSplit) TaxonomySplits.migrate(taxonId, place)
                else TaxonomySplits.migrateNamed(taxonId, ob.optString("commonName"), place)
                Observation(
                    checklistId = 0,
                    taxonId = taxonId,
                    count = ob.optLongOrNull("count")?.toInt(),
                    seen = ob.optBoolean("seen", true),
                    heard = ob.optBoolean("heard", false),
                    description = ob.optString("description"),
                    createdAt = ob.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = ob.optLong("updatedAt", System.currentTimeMillis()),
                )
            }
            ImportedList(checklist, observations)
        }
        return Parsed(custom, lists)
    }

    /** One row per observation, for opening in a spreadsheet. */
    suspend fun exportCsv(repo: Repository, out: OutputStream) = withContext(Dispatchers.IO) {
        val taxa = repo.allTaxa().associateBy { it.id }
        val observations = repo.allObservations().groupBy { it.checklistId }
        val rows = mutableListOf(
            listOf(
                "Checklist ID", "Date", "Start Time", "Duration (min)", "Location", "County", "State",
                "Latitude", "Longitude", "Checklist Notes", "Common Name", "Scientific Name", "Count",
                "Seen", "Heard", "Description",
            )
        )
        val checklists = repo.allChecklists().sortedWith(
            compareBy<Checklist> { it.dateEpochDay ?: Long.MAX_VALUE }.thenBy { it.startMinuteOfDay ?: 0 }
        )
        for (c in checklists) {
            val obs = observations[c.id].orEmpty().sortedBy { taxa[it.taxonId]?.sortOrder ?: Long.MAX_VALUE }
            for (o in obs.ifEmpty { listOf(null) }) {
                val t = o?.let { taxa[it.taxonId] }
                rows += listOf(
                    c.id.toString(),
                    c.dateEpochDay?.let { LocalDate.ofEpochDay(it).toString() } ?: "",
                    c.startMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "",
                    c.durationMinutes?.toString() ?: "",
                    c.locationName, c.county, c.state,
                    c.latitude?.toString() ?: "", c.longitude?.toString() ?: "",
                    c.notes,
                    t?.commonName ?: o?.taxonId ?: "",
                    t?.scientificName ?: "",
                    o?.let { Format.count(it.count) } ?: "",
                    o?.let { if (it.seen) "Y" else "N" } ?: "",
                    o?.let { if (it.heard) "Y" else "N" } ?: "",
                    o?.description ?: "",
                )
            }
        }
        writeCsv(rows, out)
    }

    /**
     * eBird "Record Format (Extended)" CSV, so lists can be uploaded to eBird later if ever wanted.
     * Only real species and eBird-recognized entries are included.
     */
    suspend fun exportEbird(repo: Repository, out: OutputStream) = withContext(Dispatchers.IO) {
        val taxa = repo.allTaxa().associateBy { it.id }
        val observations = repo.allObservations().groupBy { it.checklistId }
        val date = DateTimeFormatter.ofPattern("MM/dd/yyyy")
        val rows = mutableListOf<List<String>>()
        for (c in repo.allChecklists()) {
            val day = c.dateEpochDay ?: continue
            for (o in observations[c.id].orEmpty()) {
                val t = taxa[o.taxonId] ?: continue
                if (t.kind == TaxonKind.CUSTOM) continue
                val sci = t.scientificName.split(' ')
                val details = listOfNotNull(
                    o.description.takeIf { it.isNotBlank() },
                    when {
                        o.seen && o.heard -> "Seen and heard."
                        o.heard -> "Heard only."
                        else -> null
                    },
                ).joinToString(" ")
                rows += listOf(
                    t.commonName,
                    if (t.isUnidentified) "" else sci.getOrElse(0) { "" },
                    if (t.isUnidentified) "" else sci.getOrElse(1) { "" },
                    Format.count(o.count),
                    details,
                    c.locationName.ifBlank { Format.place(c).ifBlank { "Unnamed location" } },
                    c.latitude?.let { "%.6f".format(it) } ?: "",
                    c.longitude?.let { "%.6f".format(it) } ?: "",
                    LocalDate.ofEpochDay(day).format(date),
                    c.startMinuteOfDay?.let { "%02d:%02d".format(it / 60, it % 60) } ?: "",
                    c.state.takeIf { it.length == 2 }.orEmpty(),
                    if (Regions.isUsState(c.state)) "US" else if (c.state.length == 2) "CA" else "",
                    if (c.durationMinutes != null) "Stationary" else "Incidental",
                    "1",
                    c.durationMinutes?.toString() ?: "",
                    "Y",
                    "",
                    "",
                    c.notes,
                )
            }
        }
        writeCsv(rows, out)
    }

    fun writeCsv(rows: List<List<String>>, out: OutputStream) {
        val w = out.bufferedWriter()
        for (cells in rows) {
            cells.forEachIndexed { i, cell ->
                if (i > 0) w.write(",")
                if (cell.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                    w.write("\"" + cell.replace("\"", "\"\"") + "\"")
                } else {
                    w.write(cell)
                }
            }
            w.write("\r\n")
        }
        w.flush()
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private fun JSONObject.optLongOrNull(name: String): Long? =
        if (has(name) && !isNull(name)) getLong(name) else null

    private fun JSONObject.optDoubleOrNull(name: String): Double? =
        if (has(name) && !isNull(name)) getDouble(name) else null
}
