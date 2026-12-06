package com.fieldmark.app.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [Taxon::class, Checklist::class, Observation::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class FieldmarkDatabase : RoomDatabase() {
    abstract fun taxonDao(): TaxonDao
    abstract fun checklistDao(): ChecklistDao
    abstract fun observationDao(): ObservationDao

    companion object {
        fun create(context: Context): FieldmarkDatabase =
            Room.databaseBuilder(context, FieldmarkDatabase::class.java, "fieldmark.db").build()
    }
}
