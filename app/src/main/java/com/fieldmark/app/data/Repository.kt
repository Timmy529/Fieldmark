package com.fieldmark.app.data

import androidx.room.withTransaction
import com.fieldmark.app.domain.TaxonIndex
import com.fieldmark.app.util.localMillis
import com.fieldmark.app.util.todayEpochDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToInt

/** Header fields entered when starting or editing a checklist. */
data class ChecklistHeader(
    val dateEpochDay: Long?,
    val startMinuteOfDay: Int?,
    val locationName: String,
    val county: String,
    val state: String,
    val latitude: Double?,
    val longitude: Double?,
    val notes: String,
    val accuracyM: Float? = null,
)

/** A checklist being imported, with its observations. */
data class ImportedList(val checklist: Checklist, val observations: List<Observation>)
data class ImportOutcome(val added: Int, val skipped: Int, val observations: Int)

class Repository(
    private val db: FieldmarkDatabase,
    val prefs: Prefs,
    appScope: CoroutineScope,
) {
    private val taxonDao = db.taxonDao()
    private val checklistDao = db.checklistDao()
    private val observationDao = db.observationDao()

    /** The searchable species index; null until the bundled list has loaded. */
    val taxonIndex: StateFlow<TaxonIndex?> = taxonDao.observeAll()
        .map { if (it.isEmpty()) null else TaxonIndex(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(appScope, SharingStarted.Eagerly, null)

    val summaries: Flow<List<ChecklistSummary>> = checklistDao.observeSummaries()
    val inProgress: Flow<List<Checklist>> = checklistDao.observeInProgress()
    val records: Flow<List<ObservationRecord>> = observationDao.observeRecords()

    fun checklist(id: Long): Flow<Checklist?> = checklistDao.observe(id)
    fun observations(checklistId: Long): Flow<List<ObservationWithTaxon>> =
        observationDao.observeForChecklist(checklistId)
    fun taxon(id: String): Flow<Taxon?> = taxonDao.observe(id)

    suspend fun getTaxon(id: String) = taxonDao.get(id)
    suspend fun allTaxa() = taxonDao.all()
    suspend fun getChecklist(id: Long) = checklistDao.get(id)
    suspend fun findObservation(checklistId: Long, taxonId: String) = observationDao.find(checklistId, taxonId)
    suspend fun getObservation(id: Long) = observationDao.get(id)
    suspend fun observationsFor(checklistId: Long) = observationDao.forChecklist(checklistId)
    suspend fun usedCounties(state: String) = checklistDao.usedCounties(state)
    suspend fun usedLocations() = checklistDao.usedLocations()
    suspend fun checklistsWithCoordinates() = checklistDao.withCoordinates()
    suspend fun recordsNow() = observationDao.records()

    /**
     * Gives lists from before v1.1 the stable ids that backups and the desktop app use, and
     * sorts records of species split since they were logged (see [TaxonomySplits]).
     */
    suspend fun housekeeping() = withContext(Dispatchers.IO) {
        checklistDao.backfillUuids()
        if (prefs.splitsVersion != TaxonomySplits.VERSION) {
            db.withTransaction {
                val lists = checklistDao.all().associateBy { it.id }
                val now = System.currentTimeMillis()
                for (o in observationDao.all()) {
                    val c = lists[o.checklistId] ?: continue
                    val to = TaxonomySplits.migrate(o.taxonId, c.place())
                    if (to != o.taxonId) observationDao.update(o.copy(taxonId = to, updatedAt = now))
                }
            }
            prefs.splitsVersion = TaxonomySplits.VERSION
        }
    }

    /**
     * Changes the species of one record, e.g. a "Prairie/Saltmarsh Willet" you've now placed.
     * If the list already has the new species, the two records are combined.
     */
    suspend fun changeSpecies(checklistId: Long, fromTaxonId: String, toTaxonId: String) {
        if (fromTaxonId == toTaxonId) return
        db.withTransaction {
            val from = observationDao.find(checklistId, fromTaxonId) ?: return@withTransaction
            val now = System.currentTimeMillis()
            val into = observationDao.find(checklistId, toTaxonId)
            if (into == null) {
                observationDao.update(from.copy(taxonId = toTaxonId, updatedAt = now))
            } else {
                observationDao.update(
                    into.copy(
                        count = if (into.count == null || from.count == null) null else into.count + from.count,
                        seen = into.seen || from.seen,
                        heard = into.heard || from.heard,
                        description = listOf(into.description, from.description).filter { it.isNotBlank() }.joinToString("\n"),
                        updatedAt = now,
                    )
                )
                observationDao.delete(from.id)
            }
            checklistDao.get(checklistId)?.let { checklistDao.update(it.copy(updatedAt = now)) }
        }
    }

    /**
     * Starts a new checklist. When [liveTimer] is on, the timer counts from the stated start
     * time if that was earlier today (so a list started late still reflects time in the field),
     * otherwise from now.
     */
    suspend fun startChecklist(header: ChecklistHeader, liveTimer: Boolean): Long {
        val now = System.currentTimeMillis()
        val timerStart = if (liveTimer) {
            val stated = if (header.dateEpochDay == todayEpochDay() && header.startMinuteOfDay != null) {
                localMillis(header.dateEpochDay, header.startMinuteOfDay)
            } else {
                null
            }
            stated?.takeIf { it <= now && now - it < 12 * 3_600_000L } ?: now
        } else {
            null
        }
        if (header.state.isNotBlank()) prefs.lastState = Regions.normalize(header.state)
        return checklistDao.insert(
            Checklist(
                dateEpochDay = header.dateEpochDay,
                startMinuteOfDay = header.startMinuteOfDay,
                locationName = header.locationName.trim(),
                county = header.county.trim(),
                state = Regions.normalize(header.state),
                latitude = header.latitude,
                longitude = header.longitude,
                accuracyM = header.accuracyM,
                notes = header.notes.trim(),
                timerStartMillis = timerStart,
                inProgress = liveTimer,
                createdAt = now,
                updatedAt = now,
                uuid = newUuid(),
            )
        )
    }

    suspend fun updateHeader(id: Long, header: ChecklistHeader, durationMinutes: Int?) {
        val current = checklistDao.get(id) ?: return
        if (header.state.isNotBlank()) prefs.lastState = Regions.normalize(header.state)
        checklistDao.update(
            current.copy(
                dateEpochDay = header.dateEpochDay,
                startMinuteOfDay = header.startMinuteOfDay,
                locationName = header.locationName.trim(),
                county = header.county.trim(),
                state = Regions.normalize(header.state),
                latitude = header.latitude,
                longitude = header.longitude,
                accuracyM = header.accuracyM,
                notes = header.notes.trim(),
                durationMinutes = if (current.inProgress) current.durationMinutes else durationMinutes,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    /** Stops the live timer and records the total time spent. */
    suspend fun finishChecklist(id: Long) {
        val current = checklistDao.get(id) ?: return
        if (!current.inProgress) return
        val now = System.currentTimeMillis()
        val minutes = current.timerStartMillis?.let { ((now - it) / 60_000.0).roundToInt() }
        checklistDao.update(
            current.copy(
                inProgress = false,
                timerEndMillis = now,
                durationMinutes = minutes ?: current.durationMinutes,
                updatedAt = now,
            )
        )
    }

    suspend fun deleteChecklist(id: Long) {
        checklistDao.get(id)?.let { checklistDao.delete(it) }
    }

    suspend fun saveObservation(
        checklistId: Long,
        taxonId: String,
        count: Int?,
        seen: Boolean,
        heard: Boolean,
        description: String,
    ): Long {
        val now = System.currentTimeMillis()
        val existing = observationDao.find(checklistId, taxonId)
        val id = if (existing == null) {
            observationDao.insert(
                Observation(
                    checklistId = checklistId, taxonId = taxonId, count = count, seen = seen,
                    heard = heard, description = description.trim(), createdAt = now, updatedAt = now,
                )
            )
        } else {
            observationDao.update(
                existing.copy(count = count, seen = seen, heard = heard, description = description.trim(), updatedAt = now)
            )
            existing.id
        }
        touch(checklistId)
        return id
    }

    suspend fun incrementObservation(observationId: Long) {
        val obs = observationDao.get(observationId) ?: return
        observationDao.update(obs.copy(count = (obs.count ?: 0) + 1, updatedAt = System.currentTimeMillis()))
        touch(obs.checklistId)
    }

    suspend fun deleteObservation(observationId: Long) {
        val obs = observationDao.get(observationId) ?: return
        observationDao.delete(observationId)
        touch(obs.checklistId)
    }

    private suspend fun touch(checklistId: Long) {
        checklistDao.get(checklistId)?.let { checklistDao.update(it.copy(updatedAt = System.currentTimeMillis())) }
    }

    suspend fun saveCustomTaxon(
        existingId: String?,
        commonName: String,
        scientificName: String,
        note: String,
        countsAsSpecies: Boolean,
    ): String {
        val existing = existingId?.let { taxonDao.get(it) }
        val taxon = Taxon(
            id = existing?.id ?: "custom:${UUID.randomUUID()}",
            sortOrder = existing?.sortOrder ?: (maxOf(taxonDao.maxCustomSortOrder(), CUSTOM_BASE_ORDER) + 1),
            kind = TaxonKind.CUSTOM,
            commonName = commonName.trim(),
            scientificName = scientificName.trim(),
            familyCommon = "Your custom entries",
            note = note.trim(),
            countsAsSpecies = countsAsSpecies,
        )
        taxonDao.upsert(taxon)
        return taxon.id
    }

    suspend fun customTaxonUsage(id: String) = taxonDao.usageCount(id)

    suspend fun deleteCustomTaxon(id: String) = taxonDao.deleteCustom(id)

    // Backup and import support
    suspend fun allChecklists() = checklistDao.all()
    suspend fun allObservations() = observationDao.all()
    suspend fun customTaxa() = taxonDao.customTaxa()
    suspend fun upsertCustomTaxa(taxa: List<Taxon>) = taxonDao.upsertAll(taxa)
    suspend fun existingExternalIds() = checklistDao.allExternalIds().toSet()

    /** Every list with the species on it, for matching imported checklists to lists already here. */
    suspend fun existingLists(): List<EbirdImport.ExistingList> {
        val byList = observationDao.all().groupBy({ it.checklistId }) { it.taxonId }
        return checklistDao.all().map { EbirdImport.ExistingList(it, byList[it.id].orEmpty().toSet()) }
    }

    /**
     * Imports an eBird preview: adds the new checklists, and merges matched ones into the lists
     * they duplicate without overwriting anything you entered (it only fills gaps and adds birds).
     * Returns the outcome and how many lists were merged.
     */
    suspend fun importEbird(preview: EbirdImport.Preview): Pair<ImportOutcome, Int> = db.withTransaction {
        val outcome = importLists(preview.newCustom, preview.lists, replace = false)
        val now = System.currentTimeMillis()
        var merged = 0
        for (m in preview.merges) {
            val current = checklistDao.get(m.existing.id) ?: continue
            val inc = m.incoming.checklist
            if (inc.externalId.isNotBlank() && inc.externalId in checklistDao.allExternalIds()) continue
            checklistDao.update(
                current.copy(
                    externalId = inc.externalId,
                    startMinuteOfDay = current.startMinuteOfDay ?: inc.startMinuteOfDay,
                    durationMinutes = current.durationMinutes ?: inc.durationMinutes,
                    locationName = current.locationName.ifBlank { inc.locationName },
                    county = current.county.ifBlank { inc.county },
                    state = current.state.ifBlank { inc.state },
                    latitude = current.latitude ?: inc.latitude,
                    longitude = if (current.latitude != null) current.longitude else inc.longitude,
                    notes = appendLine(current.notes, inc.notes),
                    updatedAt = now,
                )
            )
            val have = observationDao.forChecklist(current.id).associateBy { it.observation.taxonId }
            for (o in m.incoming.observations) {
                val ex = have[o.taxonId]?.observation
                if (ex == null) {
                    observationDao.insert(o.copy(id = 0, checklistId = current.id, createdAt = now, updatedAt = now))
                } else {
                    observationDao.update(
                        ex.copy(count = ex.count ?: o.count, description = appendLine(ex.description, o.description), updatedAt = now)
                    )
                }
            }
            merged++
        }
        outcome to merged
    }

    private fun appendLine(text: String, addition: String): String = when {
        addition.isBlank() || text.contains(addition) -> text
        text.isBlank() -> addition
        else -> text + "\n" + addition
    }

    /**
     * Adds imported lists. In merge mode, lists already present (same uuid or same eBird
     * submission) are skipped; in replace mode everything is wiped first.
     */
    suspend fun importLists(custom: List<Taxon>, lists: List<ImportedList>, replace: Boolean): ImportOutcome {
        var added = 0
        var skipped = 0
        var obsCount = 0
        db.withTransaction {
            if (replace) {
                checklistDao.deleteAll()
                taxonDao.deleteAllCustom()
            }
            val existingCustom = taxonDao.customTaxa().map { it.id }.toSet()
            taxonDao.upsertAll(custom.filter { replace || it.id !in existingCustom })
            val uuids = checklistDao.allUuids().toMutableSet()
            val externals = checklistDao.allExternalIds().toMutableSet()
            for (item in lists) {
                val c = item.checklist
                if (c.uuid.isNotBlank() && c.uuid in uuids || c.externalId.isNotBlank() && c.externalId in externals) {
                    skipped++
                    continue
                }
                val uuid = c.uuid.ifBlank { newUuid() }
                val newId = checklistDao.insert(c.copy(id = 0, uuid = uuid))
                uuids += uuid
                if (c.externalId.isNotBlank()) externals += c.externalId
                val observations = item.observations.distinctBy { it.taxonId }.map { it.copy(id = 0, checklistId = newId) }
                observationDao.insertAll(observations)
                obsCount += observations.size
                added++
            }
        }
        return ImportOutcome(added, skipped, obsCount)
    }

    companion object {
        const val CUSTOM_BASE_ORDER = 50_000_000L
        fun newUuid(): String = UUID.randomUUID().toString().replace("-", "")
    }
}
