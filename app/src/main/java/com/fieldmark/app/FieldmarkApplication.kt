package com.fieldmark.app

import android.app.Application
import com.fieldmark.app.data.AutoBackup
import com.fieldmark.app.data.Counties
import com.fieldmark.app.data.FieldGuideData
import com.fieldmark.app.data.FieldmarkDatabase
import com.fieldmark.app.data.Prefs
import com.fieldmark.app.data.Repository
import com.fieldmark.app.data.TaxonomySeeder
import com.fieldmark.app.location.RegionLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FieldmarkApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var repository: Repository
        private set
    lateinit var counties: Counties
        private set
    lateinit var guideData: FieldGuideData
        private set
    lateinit var regionLocator: RegionLocator
        private set
    lateinit var autoBackup: AutoBackup
        private set

    override fun onCreate() {
        super.onCreate()
        val db = FieldmarkDatabase.create(this)
        val prefs = Prefs(this)
        repository = Repository(db, prefs, appScope)
        counties = Counties(this)
        guideData = FieldGuideData(this)
        regionLocator = RegionLocator(this)
        autoBackup = AutoBackup(this, repository)
        appScope.launch {
            TaxonomySeeder.seedIfNeeded(this@FieldmarkApplication, db.taxonDao(), prefs)
            repository.housekeeping()
            autoBackup.run()
        }
        appScope.launch(Dispatchers.IO) { regionLocator.warmUp() }
    }
}
