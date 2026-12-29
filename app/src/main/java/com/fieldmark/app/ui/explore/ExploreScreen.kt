@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.explore

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.Online
import com.fieldmark.app.data.Regions
import com.fieldmark.app.data.Sightings
import com.fieldmark.app.data.TaxonomySplits
import com.fieldmark.app.domain.BirdSort
import com.fieldmark.app.domain.Logged
import com.fieldmark.app.domain.LoggedBirds
import com.fieldmark.app.domain.NearbyBird
import com.fieldmark.app.domain.Season
import com.fieldmark.app.domain.matchNearby
import com.fieldmark.app.domain.sortBirds
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.domain.yearSpecies
import com.fieldmark.app.location.LocationHelper
import com.fieldmark.app.ui.components.BirdSortButton
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.TaxonRow
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.species.RecordedMark
import com.fieldmark.app.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.time.LocalDate

/** The place being explored. */
data class Spot(val latitude: Double, val longitude: Double)

/** Birds found for a spot: recorded nearby (online), or in the whole state (from the bundled lists). */
data class ExploreResult(
    val birds: List<NearbyBird>,
    /** What the birds are recorded in, e.g. "within 50 km of Travis County, TX, spring". */
    val where: String,
    /** Why this is the state's list and not a nearby search, if one was wanted. */
    val problem: String? = null,
)

class ExploreViewModel(private val app: FieldmarkApplication) : ViewModel() {
    private val repo = app.repository
    private val sightings = Sightings(app.online)
    val online = app.online.enabled
    val tallies = combine(repo.records, repo.prefs.lifeListRule) { recs, rule -> tallySpecies(recs, rule).associateBy { it.taxonId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val year: Int = LocalDate.now().year
    val thisYear = combine(repo.records, repo.prefs.lifeListRule) { recs, rule -> yearSpecies(recs, rule, year) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    var logged by mutableStateOf(Logged.ANY)
    var sort by mutableStateOf(BirdSort.REPORTED)

    var camera by mutableStateOf<MapCamera?>(null)
    private var mapSize = 0 to 0
    var spot by mutableStateOf<Spot?>(null)
        private set
    var radiusKm by mutableStateOf(50)
        private set
    var season by mutableStateOf(Season.ANY)
        private set
    var result by mutableStateOf<ExploreResult?>(null)
        private set
    /** Shown in place of results, e.g. when there's nothing for this spot. */
    var message by mutableStateOf<String?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    var locating by mutableStateOf(false)
        private set
    private var job: Job? = null

    init {
        // Switching photos and sightings on or off changes what a search can do.
        viewModelScope.launch { online.drop(1).collect { search() } }
    }

    fun mapSized(width: Int, height: Int) {
        mapSize = width to height
        if (camera == null && width > 0 && height > 0) camera = MapCamera.lower48(width, height)
    }

    fun pick(latitude: Double, longitude: Double) {
        spot = Spot(latitude, longitude)
        search()
    }

    fun selectRadius(km: Int) {
        radiusKm = km
        search()
    }

    fun selectSeason(value: Season) {
        season = value
        search()
    }

    fun locationDenied() {
        message = "Location permission denied. You can still tap a spot on the map."
    }

    fun nearMe(context: Context, onNeedPermission: () -> Unit) {
        if (locating) return
        viewModelScope.launch {
            locating = true
            when (val found = LocationHelper.locate(context)) {
                LocationHelper.Result.NoPermission -> onNeedPermission()
                LocationHelper.Result.LocationOff -> message = "Location is turned off on this phone. You can still tap a spot on the map."
                LocationHelper.Result.NoFix -> message = "Couldn't get a position fix. You can still tap a spot on the map."
                is LocationHelper.Result.Found -> {
                    val (w, h) = mapSize
                    if (w > 0 && h > 0) camera = MapCamera.around(found.fix.latitude, found.fix.longitude, radiusKm, w, h)
                    pick(found.fix.latitude, found.fix.longitude)
                }
            }
            locating = false
        }
    }

    fun search() {
        val at = spot ?: return
        val km = radiusKm
        val time = season
        job?.cancel()
        message = null
        result = null
        searching = true
        job = viewModelScope.launch {
            val region = withContext(Dispatchers.Default) { app.regionLocator.locate(at.latitude, at.longitude) }
            val taxa = repo.taxonIndex.filterNotNull().first().taxa
            var problem: String? = null
            if (online.value) {
                try {
                    val counts = sightings.near(at.latitude, at.longitude, km, time.months)
                    // The middle month stands for the season when placing birds of split species.
                    val day = time.months.getOrNull(time.months.size / 2)?.let { LocalDate.of(2026, it, 15).toEpochDay() }
                    val place = TaxonomySplits.Place(region?.state.orEmpty(), at.latitude, at.longitude, day)
                    val birds = withContext(Dispatchers.Default) { matchNearby(taxa, counts, place) }
                    val name = when {
                        region == null -> "this spot"
                        region.county.isBlank() -> "this spot in ${Regions.displayName(region.state)}"
                        else -> "this spot in ${Format.countyLabel(region.county, region.state)}, ${region.state}"
                    }
                    result = ExploreResult(birds, "within $km km of $name" + if (time == Season.ANY) "" else ", ${timeText(time)}")
                    searching = false
                    return@launch
                } catch (e: IOException) {
                    ensureActive() // a cancelled search also lands here
                    problem = if (e is Online.HttpError && e.code == 429) "iNaturalist is busy; try again in a minute."
                    else "Couldn't reach iNaturalist."
                } catch (_: JSONException) {
                    problem = "iNaturalist sent an answer Fieldmark didn't understand."
                }
            }
            val counts = region?.let { app.guideData.regionSpecies(it.state) }
            if (counts == null) {
                message = listOfNotNull(problem, "There's no built-in bird list for this spot.").joinToString(" ")
            } else {
                val birds = taxa.mapNotNull { t -> counts[t.id]?.let { NearbyBird(t, it) } }.sortedByDescending { it.records }
                result = ExploreResult(birds, "anywhere in ${Regions.displayName(region.state)}, any time of year", problem)
            }
            searching = false
        }
    }

    private fun timeText(s: Season) = when (s.months.size) {
        1 -> LocalDate.of(2026, s.months[0], 1).month.name.lowercase().replaceFirstChar(Char::uppercase)
        else -> s.label.lowercase()
    }
}

@Composable
fun ExploreScreen(onOpenSpecies: (String) -> Unit, onOpenSettings: () -> Unit) {
    val app = app()
    val vm: ExploreViewModel = viewModel { ExploreViewModel(app) }
    val context = LocalContext.current
    val online by vm.online.collectAsState()
    val tallies by vm.tallies.collectAsState()
    val thisYear by vm.thisYear.collectAsState()
    val records = remember(vm.result) { vm.result?.birds.orEmpty().associate { it.taxon.id to it.records } }
    val sections = remember(vm.result, vm.logged, vm.sort, tallies, thisYear) {
        val birds = LoggedBirds(tallies, thisYear)
        sortBirds(vm.result?.birds.orEmpty().map { it.taxon }.filter { birds.matches(it, vm.logged) }, vm.sort, records)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) vm.nearMe(context) {} else vm.locationDenied()
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Explore") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ExploreMap(
                camera = vm.camera,
                onCameraChange = { vm.camera = it },
                onSize = vm::mapSized,
                spot = vm.spot,
                radiusKm = vm.radiusKm.takeIf { online },
                onTap = vm::pick,
                modifier = Modifier.fillMaxWidth().weight(0.42f),
            )
            LazyColumn(Modifier.fillMaxWidth().weight(0.58f)) {
                item(key = "place") {
                    ChipRow {
                        AssistChip(
                            onClick = { vm.nearMe(context) { permissionLauncher.launch(LocationHelper.permissions) } },
                            label = { Text(if (vm.locating) "Finding you…" else "Near me") },
                            leadingIcon = { Icon(Icons.Outlined.MyLocation, contentDescription = null, Modifier.size(18.dp)) },
                        )
                        if (online) {
                            listOf(25, 50, 100).forEach { km ->
                                FilterChip(selected = vm.radiusKm == km, onClick = { vm.selectRadius(km) }, label = { Text("$km km") })
                            }
                        }
                    }
                }
                if (online) {
                    item(key = "time") {
                        ChipRow {
                            (listOf(Season.ANY, Season.thisMonth()) + Season.all.drop(1)).forEach { s ->
                                FilterChip(selected = vm.season == s, onClick = { vm.selectSeason(s) }, label = { Text(s.label) })
                            }
                        }
                    }
                } else {
                    item(key = "offline") {
                        Note("Working offline, so this shows birds recorded anywhere in the state. For birds near a spot by time of year, turn on online features.")
                        TextButton(onClick = onOpenSettings, modifier = Modifier.padding(horizontal = 4.dp)) { Text("Open settings") }
                    }
                }
                val result = vm.result
                val message = vm.message
                when {
                    vm.searching -> item(key = "searching") {
                        Row(
                            Modifier.fillMaxWidth().padding(24.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(24.dp))
                            Text("Looking up birds…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    message != null -> item(key = "message") { Note(message) }
                    result == null -> item(key = "hint") { Note("Tap anywhere on the map to see which birds have been recorded there.") }
                    else -> {
                        if (result.problem != null) {
                            item(key = "problem") {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Note("${result.problem} Showing the built-in state list instead.", Modifier.weight(1f))
                                    TextButton(onClick = vm::search) { Text("Try again") }
                                }
                            }
                        }
                        if (result.birds.isNotEmpty()) {
                            item(key = "filter") {
                                ChipRow {
                                    listOf(Logged.NEW_TO_ME to "New to me", Logged.NEW_THIS_YEAR to "New this year").forEach { (logged, label) ->
                                        FilterChip(
                                            selected = vm.logged == logged,
                                            onClick = { vm.logged = if (vm.logged == logged) Logged.ANY else logged },
                                            label = { Text(label) },
                                        )
                                    }
                                    BirdSortButton(vm.sort, { vm.sort = it })
                                }
                            }
                        }
                        item(key = "summary") {
                            val shown = sections.sumOf { it.taxa.size }
                            val which = when (vm.logged) {
                                Logged.NEW_TO_ME -> ", $shown not on your life list"
                                Logged.NEW_THIS_YEAR -> ", $shown not on your ${vm.year} list yet"
                                else -> ""
                            }
                            Note(
                                if (result.birds.isEmpty()) "No birds recorded ${result.where}. Try a wider radius or Any time."
                                else "${result.birds.size} birds recorded ${result.where} (iNaturalist)$which."
                            )
                        }
                        sections.forEach { (header, taxa) ->
                            if (header != null) stickyHeader(key = "h-$header") { SectionHeader(header, trailing = "${taxa.size}") }
                            items(taxa, key = { it.id }) { t ->
                                val n = records[t.id] ?: 0
                                TaxonRow(
                                    taxon = t,
                                    onClick = { onOpenSpecies(t.id) },
                                    supporting = if (n == 1) "1 record" else "${"%,d".format(n)} records",
                                    trailing = tallies[t.id]?.let { tally -> { RecordedMark(tally) } },
                                )
                            }
                        }
                    }
                }
                item(key = "end") { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
