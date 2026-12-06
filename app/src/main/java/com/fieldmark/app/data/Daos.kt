package com.fieldmark.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

private const val TAXON_COLUMNS = """
    t.id AS t_id, t.sortOrder AS t_sortOrder, t.kind AS t_kind, t.commonName AS t_commonName,
    t.scientificName AS t_scientificName, t.aliases AS t_aliases, t.alphaCode AS t_alphaCode,
    t.familyCommon AS t_familyCommon, t.familyScientific AS t_familyScientific,
    t.abaCode AS t_abaCode, t.hawaiiOnly AS t_hawaiiOnly, t.note AS t_note,
    t.countsAsSpecies AS t_countsAsSpecies, t.ebirdCode AS t_ebirdCode, t.inatId AS t_inatId,
    t.wikiTitle AS t_wikiTitle
"""

@Dao
interface TaxonDao {
    @Query("SELECT * FROM taxa ORDER BY sortOrder")
    fun observeAll(): Flow<List<Taxon>>

    @Query("SELECT * FROM taxa ORDER BY sortOrder")
    suspend fun all(): List<Taxon>

    @Query("SELECT * FROM taxa WHERE id = :id")
    fun observe(id: String): Flow<Taxon?>

    @Query("SELECT * FROM taxa WHERE id = :id")
    suspend fun get(id: String): Taxon?

    @Query("SELECT * FROM taxa WHERE kind = 'CUSTOM' ORDER BY sortOrder")
    suspend fun customTaxa(): List<Taxon>

    @Query("SELECT COALESCE(MAX(sortOrder), 0) FROM taxa WHERE kind = 'CUSTOM'")
    suspend fun maxCustomSortOrder(): Long

    @Upsert
    suspend fun upsertAll(taxa: List<Taxon>)

    @Upsert
    suspend fun upsert(taxon: Taxon)

    @Query("DELETE FROM taxa WHERE id = :id AND kind = 'CUSTOM'")
    suspend fun deleteCustom(id: String)

    @Query("DELETE FROM taxa WHERE kind = 'CUSTOM'")
    suspend fun deleteAllCustom()

    @Query("SELECT COUNT(*) FROM observations WHERE taxonId = :id")
    suspend fun usageCount(id: String): Int
}

@Dao
interface ChecklistDao {
    @Query(
        """
        SELECT c.*,
            COALESCE(SUM(CASE WHEN t.countsAsSpecies = 1 THEN 1 ELSE 0 END), 0) AS speciesCount,
            COUNT(o.id) AS entryCount,
            COALESCE(SUM(o.count), 0) AS totalBirds,
            GROUP_CONCAT(t.commonName || '~' || t.scientificName, '|') AS taxaText
        FROM checklists c
        LEFT JOIN observations o ON o.checklistId = c.id
        LEFT JOIN taxa t ON t.id = o.taxonId
        GROUP BY c.id
        """
    )
    fun observeSummaries(): Flow<List<ChecklistSummary>>

    @Query("SELECT * FROM checklists WHERE id = :id")
    fun observe(id: Long): Flow<Checklist?>

    @Query("SELECT * FROM checklists WHERE id = :id")
    suspend fun get(id: Long): Checklist?

    @Query("SELECT * FROM checklists WHERE inProgress = 1 ORDER BY createdAt DESC")
    fun observeInProgress(): Flow<List<Checklist>>

    @Query("SELECT * FROM checklists ORDER BY id")
    suspend fun all(): List<Checklist>

    @Query("SELECT * FROM checklists ORDER BY id")
    fun observeAll(): Flow<List<Checklist>>

    @Query("SELECT DISTINCT county FROM checklists WHERE state = :state AND county != '' ORDER BY county")
    suspend fun usedCounties(state: String): List<String>

    @Query("SELECT DISTINCT locationName FROM checklists WHERE locationName != '' ORDER BY updatedAt DESC")
    suspend fun usedLocations(): List<String>

    @Query("SELECT * FROM checklists WHERE latitude IS NOT NULL AND locationName != '' ORDER BY updatedAt DESC")
    suspend fun withCoordinates(): List<Checklist>

    @Query("SELECT uuid FROM checklists")
    suspend fun allUuids(): List<String>

    @Query("SELECT externalId FROM checklists WHERE externalId != ''")
    suspend fun allExternalIds(): List<String>

    @Query("UPDATE checklists SET uuid = lower(hex(randomblob(16))) WHERE uuid = ''")
    suspend fun backfillUuids()

    @Insert
    suspend fun insert(checklist: Checklist): Long

    @Update
    suspend fun update(checklist: Checklist)

    @Delete
    suspend fun delete(checklist: Checklist)

    @Query("DELETE FROM checklists")
    suspend fun deleteAll()
}

@Dao
interface ObservationDao {
    @Query(
        "SELECT o.*, $TAXON_COLUMNS " +
            "FROM observations o JOIN taxa t ON t.id = o.taxonId " +
            "WHERE o.checklistId = :checklistId ORDER BY t.sortOrder"
    )
    fun observeForChecklist(checklistId: Long): Flow<List<ObservationWithTaxon>>

    @Query(
        "SELECT o.*, $TAXON_COLUMNS " +
            "FROM observations o JOIN taxa t ON t.id = o.taxonId " +
            "WHERE o.checklistId = :checklistId ORDER BY t.sortOrder"
    )
    suspend fun forChecklist(checklistId: Long): List<ObservationWithTaxon>

    @Query("SELECT * FROM observations WHERE checklistId = :checklistId AND taxonId = :taxonId")
    suspend fun find(checklistId: Long, taxonId: String): Observation?

    @Query("SELECT * FROM observations WHERE id = :id")
    suspend fun get(id: Long): Observation?

    @Query("SELECT * FROM observations ORDER BY checklistId, id")
    suspend fun all(): List<Observation>

    @Query(
        """
        SELECT o.id AS obsId, o.checklistId, o.taxonId, o.count, o.seen, o.heard,
            c.dateEpochDay, c.startMinuteOfDay, c.locationName, c.county, c.state,
            t.commonName, t.scientificName, t.sortOrder, t.countsAsSpecies, t.kind
        FROM observations o
        JOIN checklists c ON c.id = o.checklistId
        JOIN taxa t ON t.id = o.taxonId
        """
    )
    fun observeRecords(): Flow<List<ObservationRecord>>

    @Query(
        """
        SELECT o.id AS obsId, o.checklistId, o.taxonId, o.count, o.seen, o.heard,
            c.dateEpochDay, c.startMinuteOfDay, c.locationName, c.county, c.state,
            t.commonName, t.scientificName, t.sortOrder, t.countsAsSpecies, t.kind
        FROM observations o
        JOIN checklists c ON c.id = o.checklistId
        JOIN taxa t ON t.id = o.taxonId
        """
    )
    suspend fun records(): List<ObservationRecord>

    @Insert
    suspend fun insert(observation: Observation): Long

    @Insert
    suspend fun insertAll(observations: List<Observation>): List<Long>

    @Update
    suspend fun update(observation: Observation)

    @Query("DELETE FROM observations WHERE id = :id")
    suspend fun delete(id: Long)
}
