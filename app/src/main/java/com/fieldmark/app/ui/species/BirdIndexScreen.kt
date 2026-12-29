@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.fieldmark.app.ui.species

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.Region
import com.fieldmark.app.data.Regions
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.domain.Area
import com.fieldmark.app.domain.BirdFilter
import com.fieldmark.app.domain.BirdSection
import com.fieldmark.app.domain.BirdSort
import com.fieldmark.app.domain.Logged
import com.fieldmark.app.domain.LoggedBirds
import com.fieldmark.app.domain.SpeciesTally
import com.fieldmark.app.domain.keeps
import com.fieldmark.app.domain.sortBirds
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.domain.yearSpecies
import com.fieldmark.app.ui.components.BirdSortButton
import com.fieldmark.app.ui.components.SearchField
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.TaxonRow
import com.fieldmark.app.ui.components.app
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

class BirdIndexViewModel(app: FieldmarkApplication) : ViewModel() {
    private val repo = app.repository
    val index = repo.taxonIndex
    val showHawaii = repo.prefs.showHawaii
    val tallies = combine(repo.records, repo.prefs.lifeListRule) { recs, rule -> tallySpecies(recs, rule).associateBy { it.taxonId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    var query by mutableStateOf("")
    var filter by mutableStateOf(BirdFilter())
    val sort = repo.prefs.birdSort
    fun setSort(value: BirdSort) = repo.prefs.setBirdSort(value)

    val year: Int = LocalDate.now().year
    val thisYear = combine(repo.records, repo.prefs.lifeListRule) { recs, rule -> yearSpecies(recs, rule, year) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private val guideData = app.guideData
    /** The state or province that counts as "my area"; defaults to where you last birded. */
    var region by mutableStateOf(repo.prefs.indexRegion.value.ifBlank { repo.prefs.lastState })
        private set
    val regionChoices: List<Region> = Regions.all.filter { it.code in guideData.regionCodes }

    fun selectRegion(code: String) {
        region = code
        repo.prefs.setIndexRegion(code)
    }

    fun regionSpecies(): Map<String, Int>? = guideData.regionSpecies(region)
    fun allRecords(): Map<String, Int> = guideData.allRecords

    fun setShowHawaii(value: Boolean) = repo.prefs.setShowHawaii(value)

    val onlinePermitted = app.online.permitted
    val onlineFeatures = repo.prefs.onlineFeatures
    fun setOnlineFeatures(value: Boolean) = repo.prefs.setOnlineFeatures(value)
}

@Composable
fun BirdIndexScreen(onOpenSpecies: (String) -> Unit, onNewCustom: (String) -> Unit) {
    val app = app()
    val vm: BirdIndexViewModel = viewModel { BirdIndexViewModel(app) }
    val index by vm.index.collectAsState()
    val showHawaii by vm.showHawaii.collectAsState()
    val tallies by vm.tallies.collectAsState()
    val thisYear by vm.thisYear.collectAsState()
    val sort by vm.sort.collectAsState()
    val onlinePermitted by vm.onlinePermitted.collectAsState()
    val onlineFeatures by vm.onlineFeatures.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var regionMenuOpen by remember { mutableStateOf(false) }
    val regionSpecies = remember(vm.region) { vm.regionSpecies() }
    val regionName = Regions.displayName(vm.region).ifBlank { "a state" }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bird Index") },
                actions = {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, "More options") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("New custom entry") },
                            leadingIcon = { Icon(Icons.Outlined.EditNote, null) },
                            onClick = { menuOpen = false; onNewCustom(vm.query.trim()) },
                        )
                        DropdownMenuItem(
                            text = { Text("Include Hawaii-only birds") },
                            leadingIcon = { Checkbox(checked = showHawaii, onCheckedChange = null) },
                            onClick = { vm.setShowHawaii(!showHawaii) },
                        )
                        DropdownMenuItem(
                            text = { Text("Wikipedia photos") },
                            leadingIcon = { Checkbox(checked = onlineFeatures && onlinePermitted, onCheckedChange = null, enabled = onlinePermitted) },
                            enabled = onlinePermitted,
                            onClick = { vm.setOnlineFeatures(!onlineFeatures) },
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            SearchField(
                value = vm.query,
                onValueChange = { vm.query = it },
                placeholder = "Search common or scientific name",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val filter = vm.filter
            val setArea: (Area) -> Unit = { area ->
                val turningOn = filter.area != area
                vm.filter = filter.copy(area = if (turningOn) area else Area.ANY, unidentified = false)
                if (turningOn && regionSpecies == null) regionMenuOpen = true
            }
            val setLogged: (Logged) -> Unit = { logged ->
                vm.filter = filter.copy(logged = if (filter.logged == logged) Logged.ANY else logged, unidentified = false)
            }
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(filter.logged == Logged.NEW_TO_ME, { setLogged(Logged.NEW_TO_ME) }, { Text("New to me") })
                FilterChip(filter.area == Area.IN, { setArea(Area.IN) }, { Text("In my area") })
                FilterChip(filter.area == Area.OUT, { setArea(Area.OUT) }, { Text("Not in my area") })
                FilterChip(filter.logged == Logged.NEW_THIS_YEAR, { setLogged(Logged.NEW_THIS_YEAR) }, { Text("New this year") })
                FilterChip(filter.logged == Logged.MINE, { setLogged(Logged.MINE) }, { Text("My life list") })
                FilterChip(filter.unidentified, { vm.filter = BirdFilter(unidentified = !filter.unidentified) }, { Text("sp. & custom") })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.weight(1f, fill = false)) {
                    TextButton(onClick = { regionMenuOpen = true }) {
                        Icon(Icons.Outlined.Place, contentDescription = "My area", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (regionSpecies == null) "Choose my area" else regionName,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DropdownMenu(expanded = regionMenuOpen, onDismissRequest = { regionMenuOpen = false }) {
                        vm.regionChoices.forEach { r ->
                            DropdownMenuItem(
                                text = { Text(r.name) },
                                onClick = { vm.selectRegion(r.code); regionMenuOpen = false },
                            )
                        }
                    }
                }
                BirdSortButton(sort, vm::setSort)
            }
            val idx = index
            if (idx == null) {
                Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }

            val birds = remember(tallies, thisYear) { LoggedBirds(tallies, thisYear) }
            val keep: (Taxon) -> Boolean = { filter.keeps(it, birds, regionSpecies) }
            val trailing: (Taxon) -> (@Composable () -> Unit)? = { t ->
                tallies[t.id]?.let { tally -> { RecordedMark(tally) } }
            }

            if (vm.query.isBlank()) {
                // Within your area, "common" means common there; otherwise across the US and Canada.
                val areaRecords = regionSpecies?.takeIf { filter.area == Area.IN && !filter.unidentified }
                val records = areaRecords ?: remember { vm.allRecords() }
                val sections = remember(idx, showHawaii, filter, birds, regionSpecies, sort) {
                    val shown = idx.taxa.filter { t ->
                        keep(t) && (!t.hawaiiOnly || showHawaii || filter.area == Area.IN || filter.logged == Logged.MINE)
                    }
                    sortBirds(shown, sort, records)
                }
                val listState = rememberLazyListState()
                // Start at the top of a new order or filter, but keep your place when coming back from a bird.
                var shownFor by rememberSaveable { mutableStateOf("") }
                val order = "$filter $sort ${vm.region}"
                LaunchedEffect(order) {
                    if (shownFor.isNotEmpty() && shownFor != order) listState.scrollToItem(0)
                    shownFor = order
                }
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    item { Hint(summary(filter, sections, regionName, regionSpecies != null, vm.year)) }
                    if (filter.unidentified) {
                        item { NewCustomButton { onNewCustom("") } }
                    }
                    sections.forEach { (header, taxa) ->
                        if (header != null) stickyHeader(key = "h-$header") { SectionHeader(header, trailing = "${taxa.size}") }
                        items(taxa, key = { it.id }) { t ->
                            TaxonRow(
                                taxon = t,
                                onClick = { onOpenSpecies(t.id) },
                                supporting = when {
                                    t.isUnidentified -> t.note
                                    // Say how often it's reported when that decides the order.
                                    sort == BirdSort.REPORTED || sort == BirdSort.RAREST || sort == BirdSort.COMMONEST ->
                                        recordsText(records[t.id] ?: 0, if (areaRecords != null) regionName else "the US and Canada")
                                    else -> null
                                },
                                trailing = trailing(t),
                            )
                        }
                    }
                }
            } else {
                val result = remember(vm.query, idx, showHawaii) { idx.search(vm.query, showHawaii, limit = 200) }
                val shown = result.taxa.filter(keep)
                val searchState = rememberLazyListState()
                LaunchedEffect(vm.query) { searchState.scrollToItem(0) }
                LazyColumn(Modifier.fillMaxSize(), state = searchState) {
                    if (result.fuzzy) {
                        item { Hint("No exact matches — showing close spellings.") }
                    }
                    items(shown, key = { it.id }) { t ->
                        TaxonRow(
                            taxon = t,
                            onClick = { onOpenSpecies(t.id) },
                            supporting = if (t.isUnidentified) t.note else null,
                            trailing = trailing(t),
                        )
                    }
                    if (result.hiddenHawaiiMatches > 0) {
                        item { Hint("${result.hiddenHawaiiMatches} Hawaii-only match(es) hidden — turn them on from the ⋮ menu.") }
                    }
                    item { NewCustomButton(vm.query.trim()) { onNewCustom(vm.query.trim()) } }
                }
            }
        }
    }
}

private fun recordsText(records: Int, where: String) = when (records) {
    0 -> "No records in $where"
    1 -> "1 record in $where"
    else -> "${"%,d".format(records)} records in $where"
}

/** One line saying what the list shows, e.g. "212 species not on your life list, recorded in Texas". */
private fun summary(filter: BirdFilter, sections: List<BirdSection>, regionName: String, hasRegion: Boolean, year: Int): String {
    if (filter.unidentified) return "For birds you could only narrow to a group"
    if (filter.area != Area.ANY && !hasRegion) return "Choose your state or province to see which birds are found there."
    val taxa = sections.flatMap { it.taxa }
    val species = taxa.count { it.countsAsSpecies }
    val others = (taxa.size - species).takeIf { it > 0 && filter.logged == Logged.MINE }?.let { " (+$it other entries)" }.orEmpty()
    val parts = listOfNotNull(
        when (filter.logged) {
            Logged.ANY -> null
            Logged.NEW_TO_ME -> "not on your life list"
            Logged.NEW_THIS_YEAR -> "not on your $year list yet"
            Logged.MINE -> "on your life list"
        },
        when (filter.area) {
            Area.ANY -> null
            Area.IN -> "recorded in $regionName (iNaturalist)"
            Area.OUT -> "with no records in $regionName (iNaturalist)"
        },
    )
    return "$species species$others" + if (parts.isEmpty()) " on the ABA Checklist" else " " + parts.joinToString(", ")
}

@Composable
internal fun RecordedMark(tally: SpeciesTally) {
    val counted = tally.onLifeList || !tally.countsAsSpecies
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${tally.lists}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            if (counted) Icons.Filled.CheckCircle else Icons.Outlined.Hearing,
            contentDescription = if (counted) "Recorded on ${tally.lists} list(s)" else "Heard only, not on your life list",
            tint = if (counted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun NewCustomButton(name: String = "", onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        Icon(Icons.Outlined.EditNote, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(if (name.isBlank()) "Create a custom entry" else "Create custom entry “$name”")
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
