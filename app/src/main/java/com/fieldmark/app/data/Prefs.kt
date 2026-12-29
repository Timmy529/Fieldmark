package com.fieldmark.app.data

import android.content.Context
import androidx.core.content.edit
import com.fieldmark.app.domain.BirdSort
import com.fieldmark.app.domain.LifeListRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Sort options for Your Lists; each has a natural order that the reverse toggle flips. */
enum class ListSort(val label: String) {
    DATE("Date (newest first)"),
    LOCATION("Location (A–Z)"),
    TIME_OF_DAY("Time of day (earliest first)"),
    STATE("State (A–Z)"),
    COUNTY("County (A–Z)"),
    SPECIES("Most species"),
    DURATION("Longest outing"),
}

/** The app's settings, stored on the phone. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("fieldmark", Context.MODE_PRIVATE)

    private fun bool(key: String, default: Boolean) = MutableStateFlow(sp.getBoolean(key, default))
    private fun string(key: String, default: String) = MutableStateFlow(sp.getString(key, default) ?: default)

    var taxonomyVersion: String?
        get() = sp.getString("taxonomyVersion", null)
        set(value) = sp.edit { putString("taxonomyVersion", value) }

    /** Which taxonomy splits (TaxonomySplits.VERSION) existing records have been sorted into. */
    var splitsVersion: String?
        get() = sp.getString("splitsVersion", null)
        set(value) = sp.edit { putString("splitsVersion", value) }

    private val _showHawaii = bool("showHawaii", false)
    val showHawaii: StateFlow<Boolean> = _showHawaii.asStateFlow()
    fun setShowHawaii(value: Boolean) {
        sp.edit { putBoolean("showHawaii", value) }
        _showHawaii.value = value
    }

    /**
     * Wikipedia photos and Explore's nearby sightings. Off means Fieldmark works entirely offline.
     * Check [Online.enabled] rather than this, since Android can also block network access.
     */
    private val _onlineFeatures = bool("onlineFeatures", true)
    val onlineFeatures: StateFlow<Boolean> = _onlineFeatures.asStateFlow()
    fun setOnlineFeatures(value: Boolean) {
        sp.edit { putBoolean("onlineFeatures", value) }
        _onlineFeatures.value = value
    }

    private val _listSort = MutableStateFlow(
        runCatching { ListSort.valueOf(sp.getString("listSort", null) ?: "") }.getOrDefault(ListSort.DATE)
    )
    val listSort: StateFlow<ListSort> = _listSort.asStateFlow()
    fun setListSort(value: ListSort) {
        sp.edit { putString("listSort", value.name) }
        _listSort.value = value
    }

    /** Flips each sort's natural order (newest first, A to Z, most species first...). */
    private val _sortReversed = bool("sortReversed", false)
    val sortReversed: StateFlow<Boolean> = _sortReversed.asStateFlow()
    fun setSortReversed(value: Boolean) {
        sp.edit { putBoolean("sortReversed", value) }
        _sortReversed.value = value
    }

    /** Order of the Bird Index. */
    private val _birdSort = MutableStateFlow(
        runCatching { BirdSort.valueOf(sp.getString("birdSort", null) ?: "") }.getOrDefault(BirdSort.FAMILY)
    )
    val birdSort: StateFlow<BirdSort> = _birdSort.asStateFlow()
    fun setBirdSort(value: BirdSort) {
        sp.edit { putString("birdSort", value.name) }
        _birdSort.value = value
    }

    var lastState: String
        get() = Regions.normalize(sp.getString("lastState", "") ?: "") // early versions saved "Texas", not "TX"
        set(value) = sp.edit { putString("lastState", value) }

    /** Whether birds you only heard count toward life, year, state and county lists. */
    private val _lifeListRule = MutableStateFlow(LifeListRule(sp.getBoolean("heardOnlyCounts", true)))
    val lifeListRule: StateFlow<LifeListRule> = _lifeListRule.asStateFlow()
    fun setHeardOnlyCounts(value: Boolean) {
        sp.edit { putBoolean("heardOnlyCounts", value) }
        _lifeListRule.value = LifeListRule(value)
    }

    /** Folder (SAF tree URI) that automatic backups are written to, or blank when off. */
    private val _autoBackupUri = string("autoBackupUri", "")
    val autoBackupUri: StateFlow<String> = _autoBackupUri.asStateFlow()
    fun setAutoBackupUri(value: String) {
        sp.edit { putString("autoBackupUri", value) }
        _autoBackupUri.value = value
    }

    private val _lastBackupAt = MutableStateFlow(sp.getLong("lastBackupAt", 0L))
    val lastBackupAt: StateFlow<Long> = _lastBackupAt.asStateFlow()
    fun setLastBackupAt(value: Long) {
        sp.edit { putLong("lastBackupAt", value) }
        _lastBackupAt.value = value
    }

    /** State or province the Bird Index treats as "my area". */
    private val _indexRegion = string("indexRegion", "")
    val indexRegion: StateFlow<String> = _indexRegion.asStateFlow()
    fun setIndexRegion(value: String) {
        sp.edit { putString("indexRegion", value) }
        _indexRegion.value = value
    }
}
