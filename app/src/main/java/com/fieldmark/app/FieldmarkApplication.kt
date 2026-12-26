package com.fieldmark.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.fieldmark.app.data.AutoBackup
import com.fieldmark.app.data.Counties
import com.fieldmark.app.data.FieldGuideData
import com.fieldmark.app.data.FieldmarkDatabase
import com.fieldmark.app.data.Online
import com.fieldmark.app.data.Prefs
import com.fieldmark.app.data.Repository
import com.fieldmark.app.data.TaxonomySeeder
import com.fieldmark.app.data.Updater
import com.fieldmark.app.location.RegionLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okio.Path.Companion.toOkioPath

class FieldmarkApplication : Application(), SingletonImageLoader.Factory {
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
    lateinit var online: Online
        private set
    lateinit var updater: Updater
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
        online = Online(this, prefs, appScope)
        updater = Updater(this, online, appScope)
        appScope.launch {
            TaxonomySeeder.seedIfNeeded(this@FieldmarkApplication, db.taxonDao(), prefs)
            repository.housekeeping()
            autoBackup.run()
        }
        appScope.launch(Dispatchers.IO) { regionLocator.warmUp() }
        appScope.launch(Dispatchers.IO) { guideData.warmUp() }
    }

    /** Loads Wikipedia photos. Ones you've seen are kept on the phone, so they still show with no signal. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { online.client })) }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("photos").toOkioPath())
                .maxSizeBytes(150L * 1024 * 1024)
                .build()
        }
        .build()
}
