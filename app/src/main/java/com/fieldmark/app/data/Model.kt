package com.fieldmark.app.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class TaxonKind {
    /** A full species on the ABA Checklist. */
    SPECIES,

    /** An exotic or unknown-origin species on the ABA provisional list. */
    PROVISIONAL,

    /** "Empidonax sp." style entry covering a whole genus. */
    GENUS,

    /** "peep sp." style entry covering a broader group. */
    GROUP,

    /** Created by the user. */
    CUSTOM,
}

@Entity(tableName = "taxa", indices = [Index("sortOrder")])
data class Taxon(
    @PrimaryKey val id: String,
    val sortOrder: Long,
    val kind: TaxonKind,
    val commonName: String,
    val scientificName: String,
    /** Alternate names, separated by '|'. */
    val aliases: String = "",
    val alphaCode: String = "",
    val familyCommon: String = "",
    val familyScientific: String = "",
    /** ABA rarity code: 1-2 regular, 3 rare, 4 casual, 5 accidental, 6 extinct/extirpated. */
    val abaCode: Int? = null,
    val hawaiiOnly: Boolean = false,
    val note: String = "",
    /** Whether this entry adds to species totals (false for "sp." entries). */
    val countsAsSpecies: Boolean = true,
    /** eBird/Macaulay Library species code (e.g. "amerob"), for links. */
    @ColumnInfo(defaultValue = "") val ebirdCode: String = "",
    /** iNaturalist taxon id, for links. */
    @ColumnInfo(defaultValue = "NULL") val inatId: Long? = null,
    /** English Wikipedia article title. */
    @ColumnInfo(defaultValue = "") val wikiTitle: String = "",
) {
    val isUnidentified get() = kind == TaxonKind.GENUS || kind == TaxonKind.GROUP
    val isExtinct get() = abaCode == 6
    val aliasList get() = aliases.split('|').filter { it.isNotBlank() }
}

@Entity(tableName = "checklists")
data class Checklist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateEpochDay: Long? = null,
    val startMinuteOfDay: Int? = null,
    val locationName: String = "",
    val county: String = "",
    /** Two-letter code for US states and Canadian provinces, otherwise free text. */
    val state: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val notes: String = "",
    /** Wall-clock anchor for the live timer. */
    val timerStartMillis: Long? = null,
    val timerEndMillis: Long? = null,
    val durationMinutes: Int? = null,
    val inProgress: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Stable id used to merge backups without duplicating lists. */
    @ColumnInfo(defaultValue = "") val uuid: String = "",
    /** Where an imported list came from, e.g. "ebird:S123456" (prevents double imports). */
    @ColumnInfo(defaultValue = "") val externalId: String = "",
    /** GPS accuracy in metres when the location was captured. */
    @ColumnInfo(defaultValue = "NULL") val accuracyM: Float? = null,
)

@Entity(
    tableName = "observations",
    foreignKeys = [
        ForeignKey(
            entity = Checklist::class,
            parentColumns = ["id"],
            childColumns = ["checklistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["checklistId", "taxonId"], unique = true), Index("taxonId")],
)
data class Observation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val checklistId: Long,
    val taxonId: String,
    /** Number of individuals; null means present but not counted ("X"). */
    val count: Int?,
    val seen: Boolean,
    val heard: Boolean,
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

data class ChecklistSummary(
    @Embedded val checklist: Checklist,
    val speciesCount: Int,
    val entryCount: Int,
    val totalBirds: Int,
    /** "Common~Scientific" pairs joined by '|', used for searching. */
    val taxaText: String?,
)

data class ObservationWithTaxon(
    @Embedded val observation: Observation,
    @Embedded(prefix = "t_") val taxon: Taxon,
)

/** One observation flattened together with its checklist and taxon, for statistics. */
data class ObservationRecord(
    val obsId: Long,
    val checklistId: Long,
    val taxonId: String,
    val count: Int?,
    val seen: Boolean,
    val heard: Boolean,
    val dateEpochDay: Long?,
    val startMinuteOfDay: Int?,
    val locationName: String,
    val county: String,
    val state: String,
    val commonName: String,
    val scientificName: String,
    val sortOrder: Long,
    val countsAsSpecies: Boolean,
    @ColumnInfo(name = "kind") val kind: TaxonKind,
)
