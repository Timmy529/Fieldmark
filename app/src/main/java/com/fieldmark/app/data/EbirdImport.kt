package com.fieldmark.app.data

import com.fieldmark.app.domain.normalizeForSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.Reader
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Reads eBird's "Download My Data" export (MyEBirdData.csv, or the .zip eBird emails) into
 * Fieldmark lists. Each eBird checklist becomes one list, tagged with its submission id so
 * importing the same file twice doesn't duplicate anything. A checklist that matches a list
 * already in Fieldmark (same day, mostly the same birds: you logged it here and on eBird) is
 * merged into that list instead of being added again.
 */
object EbirdImport {
    /** eBird appends this to some broad hotspots; it just makes list titles long. */
    private val HOTSPOT_NAG = Regex("""\s*\(please consider using more specific location/hotspot\)""", RegexOption.IGNORE_CASE)

    /** A list already in Fieldmark and the species on it, for spotting outings logged in both places. */
    data class ExistingList(val checklist: Checklist, val taxonIds: Set<String>)

    /** An eBird checklist that matches [existing]; importing fills in what that list is missing. */
    data class Merge(val existing: Checklist, val incoming: ImportedList)

    data class Preview(
        /** New checklists plus already-imported ones (which the import skips). */
        val lists: List<ImportedList>,
        val newCustom: List<Taxon>,
        val alreadyImported: Int,
        val unmatchedNames: List<String>,
        val merges: List<Merge> = emptyList(),
    ) {
        val newLists get() = lists.size - alreadyImported
        val observations get() = lists.sumOf { it.observations.size }
    }

    suspend fun read(repo: Repository, input: InputStream): Preview = withContext(Dispatchers.IO) {
        val stream = BufferedInputStream(input)
        stream.mark(4)
        val head = ByteArray(2)
        val n = stream.read(head)
        stream.reset()
        val rows = if (n == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) {
            var found: List<List<String>>? = null
            ZipInputStream(stream).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (!e.isDirectory && e.name.endsWith(".csv", ignoreCase = true)) {
                        found = parseCsv(zip.bufferedReader())
                        break
                    }
                }
            }
            found ?: throw IllegalArgumentException("No CSV file found in that zip.")
        } else {
            parseCsv(stream.bufferedReader())
        }
        plan(rows, repo.allTaxa(), repo.existingLists())
    }

    /** Works out what importing [rows] would do, given the species list and the lists already in the app. */
    fun plan(rows: List<List<String>>, taxa: List<Taxon>, existingLists: List<ExistingList>): Preview {
        require(rows.isNotEmpty()) { "The file is empty." }
        val header = rows.first().map { it.trim().removePrefix("﻿") }
        fun col(vararg names: String) = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } } ?: -1
        val cSub = col("Submission ID")
        val cCommon = col("Common Name")
        val cSci = col("Scientific Name")
        require(cSub >= 0 && cCommon >= 0) { "This doesn't look like an eBird data export (no Submission ID column)." }
        val cCount = col("Count")
        val cState = col("State/Province", "State")
        val cCounty = col("County")
        val cLoc = col("Location")
        val cLat = col("Latitude")
        val cLon = col("Longitude")
        val cDate = col("Date")
        val cTime = col("Time")
        val cProtocol = col("Protocol")
        val cDuration = col("Duration (Min)")
        val cDistance = col("Distance Traveled (km)")
        val cObservers = col("Number of Observers")
        val cDetails = col("Observation Details")
        val cComments = col("Checklist Comments")
        val cBreeding = col("Breeding Code")
        val cMl = col("ML Catalog Numbers")
        fun List<String>.at(i: Int) = if (i in indices) this[i].trim() else ""

        val bySci = taxa.filter { it.kind != TaxonKind.CUSTOM }.associateBy { it.scientificName.lowercase() }
        val byCommon = taxa.associateBy { normalizeForSearch(it.commonName) }
        val byAlias = taxa.flatMap { t -> t.aliasList.map { normalizeForSearch(it) to t } }.toMap()
        val existingCustom = taxa.filter { it.kind == TaxonKind.CUSTOM }.associateBy { it.id }
        val newCustom = linkedMapOf<String, Taxon>()
        val unmatched = linkedSetOf<String>()
        var nextOrder = maxOf(taxa.filter { it.kind == TaxonKind.CUSTOM }.maxOfOrNull { it.sortOrder } ?: 0, Repository.CUSTOM_BASE_ORDER) + 1

        /** Returns (taxon id, extra note for the description). */
        fun resolve(common: String, sci: String): Pair<String, String> {
            val sciL = sci.lowercase()
            bySci[sciL]?.let { return it.id to "" }
            byCommon[normalizeForSearch(common)]?.let { return it.id to "" }
            // Subspecies groups and forms, e.g. "Setophaga coronata coronata" -> Yellow-rumped Warbler.
            val words = sci.split(' ').filter { it.isNotBlank() }
            val isSpecial = common.contains('/') || common.contains(" x ") || sciL.contains(" x ") ||
                common.contains("Domestic", ignoreCase = true) || sciL.contains(" sp.")
            if (!isSpecial && words.size >= 3) {
                bySci[(words[0] + " " + words[1]).lowercase()]?.let { return it.id to "Form: $common" }
            }
            byAlias[normalizeForSearch(common)]?.let { return it.id to "" }
            if (!isSpecial && common.contains('(')) {
                byCommon[normalizeForSearch(common.substringBefore('(').trim())]?.let { return it.id to "Form: $common" }
            }
            // Slashes, hybrids, domestic types and unmatched spuhs become custom entries.
            val id = "custom:ebird:" + normalizeForSearch(sci.ifBlank { common }).replace(' ', '-')
            if (id !in existingCustom && id !in newCustom) {
                newCustom[id] = Taxon(
                    id = id,
                    sortOrder = nextOrder++,
                    kind = TaxonKind.CUSTOM,
                    commonName = common,
                    scientificName = sci,
                    familyCommon = "Your custom entries",
                    note = "Imported from eBird",
                    countsAsSpecies = false,
                )
                if (!isSpecial) unmatched += common
            }
            return id to ""
        }

        val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE
        val timeFmt = DateTimeFormatter.ofPattern("hh:mm a", Locale.US)
        val existing = existingLists.map { it.checklist.externalId }.filter { it.isNotBlank() }.toSet()
        val lists = rows.drop(1).filter { it.size > 1 }.groupBy { it.at(cSub) }.filterKeys { it.isNotBlank() }.map { (sub, rs) ->
            val first = rs.first()
            val state = first.at(cState).substringAfter('-', first.at(cState))
            val day = runCatching { LocalDate.parse(first.at(cDate), dateFmt).toEpochDay() }.getOrNull()
            val minute = runCatching { LocalTime.parse(first.at(cTime).uppercase(Locale.US), timeFmt) }
                .getOrNull()?.let { it.hour * 60 + it.minute }
            val effort = listOfNotNull(
                first.at(cProtocol).takeIf { it.isNotBlank() }?.removePrefix("eBird - ")?.substringBefore(" Count")?.trim(),
                first.at(cDistance).toDoubleOrNull()?.let { "%.1f km".format(it) },
                first.at(cObservers).toIntOrNull()?.takeIf { it > 1 }?.let { "$it observers" },
            ).joinToString(", ")
            val notes = listOf(first.at(cComments), "Imported from eBird ($sub" + (if (effort.isNotBlank()) " · $effort" else "") + ")")
                .filter { it.isNotBlank() }.joinToString("\n")
            // Older exports (and eBird's single Great Egret) use names since split; sort them by place.
            val place = TaxonomySplits.Place(Regions.normalize(state), first.at(cLat).toDoubleOrNull(), first.at(cLon).toDoubleOrNull(), day)
            val observations = rs.map { r ->
                val (resolved, extra) = resolve(r.at(cCommon), r.at(cSci))
                val taxonId = TaxonomySplits.migrateNamed(resolved, r.at(cCommon), place)
                val description = listOf(
                    r.at(cDetails),
                    extra,
                    r.at(cBreeding).takeIf { it.isNotBlank() }?.let { "Breeding code: $it" }.orEmpty(),
                    r.at(cMl).takeIf { it.isNotBlank() }?.let { "Macaulay Library: $it" }.orEmpty(),
                ).filter { it.isNotBlank() }.joinToString("\n")
                Observation(
                    checklistId = 0,
                    taxonId = taxonId,
                    count = r.at(cCount).toIntOrNull(),
                    // eBird doesn't record how a bird was identified.
                    seen = false,
                    heard = false,
                    description = description,
                )
            }
            // eBird can list the same species twice on one checklist (e.g. two forms); combine them.
            val merged = observations.groupBy { it.taxonId }.map { (_, group) ->
                val o = group.first()
                val total = if (group.any { it.count == null }) null else group.sumOf { it.count ?: 0 }
                o.copy(count = total, description = group.map { it.description }.filter { it.isNotBlank() }.joinToString("\n"))
            }
            ImportedList(
                Checklist(
                    externalId = "ebird:$sub",
                    dateEpochDay = day,
                    startMinuteOfDay = minute,
                    locationName = first.at(cLoc).replace(HOTSPOT_NAG, ""),
                    county = first.at(cCounty),
                    state = Regions.normalize(state),
                    latitude = first.at(cLat).toDoubleOrNull(),
                    longitude = first.at(cLon).toDoubleOrNull(),
                    notes = notes,
                    durationMinutes = first.at(cDuration).toIntOrNull(),
                    inProgress = false,
                ),
                merged,
            )
        }
        val countsAsSpecies = taxa.associate { it.id to it.countsAsSpecies } + newCustom.mapValues { false }
        val (merges, toAdd) = matchExisting(lists.filter { it.checklist.externalId !in existing }, existingLists, countsAsSpecies)
        val already = lists.filter { it.checklist.externalId in existing }
        return Preview(already + toAdd, newCustom.values.toList(), already.size, unmatched.toList(), merges)
    }

    /**
     * Pairs incoming checklists with lists already in Fieldmark that look like the same outing:
     * same date, start times within 90 minutes when both are known, and at least half the
     * species in common. Lists that came from an earlier eBird import are left alone (those are
     * matched by submission id instead).
     */
    private fun matchExisting(
        incoming: List<ImportedList>,
        existing: List<ExistingList>,
        countsAsSpecies: Map<String, Boolean>,
    ): Pair<List<Merge>, List<ImportedList>> {
        fun species(ids: Collection<String>) = ids.filter { countsAsSpecies[it] != false }.toSet()
        val candidates = existing.filter { !it.checklist.externalId.startsWith("ebird:") && !it.checklist.inProgress && it.checklist.dateEpochDay != null }
        val scored = mutableListOf<Triple<Double, ImportedList, ExistingList>>()
        for (l in incoming) {
            val c = l.checklist
            val mine = species(l.observations.map { it.taxonId })
            for (e in candidates) {
                if (e.checklist.dateEpochDay != c.dateEpochDay) continue
                val t1 = e.checklist.startMinuteOfDay
                val t2 = c.startMinuteOfDay
                if (t1 != null && t2 != null && kotlin.math.abs(t1 - t2) > 90) continue
                val theirs = species(e.taxonIds)
                val common = (mine intersect theirs).size
                if (common < 2 || common < 0.5 * minOf(mine.size, theirs.size)) continue
                scored += Triple(2.0 * common / (mine.size + theirs.size), l, e)
            }
        }
        val merges = mutableListOf<Merge>()
        val usedIncoming = mutableSetOf<ImportedList>()
        val usedExisting = mutableSetOf<Long>()
        for ((_, l, e) in scored.sortedByDescending { it.first }) {
            if (l in usedIncoming || e.checklist.id in usedExisting) continue
            merges += Merge(e.checklist, l)
            usedIncoming += l
            usedExisting += e.checklist.id
        }
        return merges to incoming.filter { it !in usedIncoming }
    }

    /** RFC 4180 CSV: quoted fields may contain commas, quotes ("") and line breaks. */
    fun parseCsv(reader: Reader): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var c = reader.read()
        while (c >= 0) {
            val ch = c.toChar()
            if (inQuotes) {
                if (ch == '"') {
                    val next = reader.read()
                    if (next == '"'.code) {
                        field.append('"')
                    } else {
                        inQuotes = false
                        c = next
                        continue
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        row += field.toString()
                        field.setLength(0)
                    }
                    '\r' -> Unit
                    '\n' -> {
                        row += field.toString()
                        field.setLength(0)
                        rows += row
                        row = mutableListOf()
                    }
                    else -> field.append(ch)
                }
            }
            c = reader.read()
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row += field.toString()
            rows += row
        }
        return rows
    }
}
