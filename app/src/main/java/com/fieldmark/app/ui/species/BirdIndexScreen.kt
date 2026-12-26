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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.Region
import com.fieldmark.app.data.Regions
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.domain.SpeciesTally
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.ui.checklist.browseSections
import com.fieldmark.app.ui.components.SearchField
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.TaxonRow
import com.fieldmark.app.ui.components.app
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

enum class IndexFilter { ALL, REGION, TARGETS, MINE, UNIDENTIFIED }

class BirdIndexViewModel(app: FieldmarkApplication) : ViewModel() {
    private val repo = app.repository
    val index = repo.taxonIndex
    val showHawaii = repo.prefs.showHawaii
    val tallies = combine(repo.records, repo.prefs.lifeListRule) { recs, rule -> tallySpecies(recs, rule).associateBy { it.taxonId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    var query by mutableStateOf("")
    var filter by mutableStateOf(IndexFilter.ALL)

    private val guideData = app.guideData
    /** State for the "Birds of" and "Targets" filters; defaults to where you last birded. */
    var region by mutableStateOf(repo.prefs.indexRegion.value.ifBlank { repo.prefs.lastState })
        private set
    val regionChoices: List<Region> = Regions.all.filter { it.code in guideData.regionCodes }

    fun selectRegion(code: String) {
        region = code
        repo.prefs.setIndexRegion(code)
    }

    fun regionSpecies(): Map<String, Int>? = guideData.regionSpecies(region)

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
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IndexFilter.entries.forEach { f ->
                    val label = when (f) {
                        IndexFilter.ALL -> "All birds"
                        IndexFilter.REGION -> "Birds of ${vm.region.ifBlank { "\u2026" }}"
                        IndexFilter.TARGETS -> "Targets"
                        IndexFilter.MINE -> "My life list"
                        IndexFilter.UNIDENTIFIED -> "sp. & custom"
                    }
                    FilterChip(
                        selected = vm.filter == f,
                        onClick = {
                            vm.filter = f
                            if ((f == IndexFilter.REGION || f == IndexFilter.TARGETS) && regionSpecies == null) regionMenuOpen = true
                        },
                        label = { Text(label) },
                    )
                }
            }
            if (vm.filter == IndexFilter.REGION || vm.filter == IndexFilter.TARGETS) {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    TextButton(onClick = { regionMenuOpen = true }) {
                        Icon(Icons.Outlined.Place, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (regionSpecies == null) "Choose a state or province" else "$regionName \u25be")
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
            }
            val idx = index
            if (idx == null) {
                Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }

            val keep: (Taxon) -> Boolean = { t ->
                when (vm.filter) {
                    IndexFilter.ALL -> true
                    IndexFilter.REGION -> regionSpecies?.containsKey(t.id) == true
                    IndexFilter.TARGETS -> regionSpecies?.containsKey(t.id) == true && tallies[t.id]?.onLifeList != true
                    IndexFilter.MINE -> tallies[t.id]?.let { it.onLifeList || !it.countsAsSpecies } == true
                    IndexFilter.UNIDENTIFIED -> t.isUnidentified || t.kind == TaxonKind.CUSTOM
                }
            }
            val trailing: (Taxon) -> (@Composable () -> Unit)? = { t ->
                tallies[t.id]?.let { tally -> { RecordedMark(tally) } }
            }

            if (vm.query.isBlank() && vm.filter == IndexFilter.TARGETS) {
                // Birds recorded in the state that you haven't logged yet, most-recorded first.
                val targets = remember(idx, regionSpecies, tallies) {
                    val counts = regionSpecies.orEmpty()
                    val ranked = counts.entries.sortedByDescending { it.value }.map { it.key }
                    val rank = ranked.withIndex().associate { it.value to it.index + 1 }
                    idx.taxa.filter { keep(it) && it.countsAsSpecies }
                        .sortedBy { rank[it.id] ?: Int.MAX_VALUE }
                        .map { it to (rank[it.id] ?: 0) }
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text(
                            if (regionSpecies == null) "Pick a state to see birds you haven't logged there yet."
                            else "${targets.size} species recorded in $regionName that aren't on your life list, " +
                                "most frequently reported first (iNaturalist records).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(targets, key = { it.first.id }) { (t, rank) ->
                        TaxonRow(
                            taxon = t,
                            onClick = { onOpenSpecies(t.id) },
                            supporting = "#$rank most reported in $regionName \u00b7 ${"%,d".format(regionSpecies?.get(t.id) ?: 0)} records" +
                                if (tallies.containsKey(t.id)) " \u00b7 heard, not yet seen" else "",
                        )
                    }
                }
            } else if (vm.query.isBlank()) {
                val sections = remember(idx, showHawaii, vm.filter, tallies, regionSpecies) {
                    browseSections(
                        idx, showHawaii, includeExtinct = true,
                        only = if (vm.filter == IndexFilter.REGION) regionSpecies?.keys.orEmpty() else null,
                    )
                        .map { (h, ts) -> h to ts.filter(keep) }
                        .filter { it.second.isNotEmpty() }
                }
                val total = sections.sumOf { s -> s.second.count { it.countsAsSpecies } }
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text(
                            when (vm.filter) {
                                IndexFilter.ALL -> "$total species, ABA Checklist order"
                                IndexFilter.REGION -> if (regionSpecies == null) "Pick a state to see the birds recorded there."
                                else "$total species recorded in $regionName (iNaturalist), ABA Checklist order"
                                IndexFilter.TARGETS -> ""
                                IndexFilter.MINE -> "You've recorded $total species" +
                                    sections.sumOf { s -> s.second.count { !it.countsAsSpecies } }
                                        .takeIf { it > 0 }?.let { " (+$it other entries)" }.orEmpty()
                                IndexFilter.UNIDENTIFIED -> "For birds you could only narrow to a group"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    if (vm.filter == IndexFilter.UNIDENTIFIED) {
                        item { NewCustomButton { onNewCustom("") } }
                    }
                    sections.forEach { (family, taxa) ->
                        stickyHeader(key = "h-$family") { SectionHeader(family) }
                        items(taxa, key = { it.id }) { t ->
                            TaxonRow(
                                taxon = t,
                                onClick = { onOpenSpecies(t.id) },
                                supporting = if (t.isUnidentified) t.note else null,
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
