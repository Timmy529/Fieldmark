@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.fieldmark.app.ui.checklist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.ObservationWithTaxon
import com.fieldmark.app.data.Regions
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.domain.FirstsIndex
import com.fieldmark.app.domain.TaxonIndex
import com.fieldmark.app.ui.components.CountPill
import com.fieldmark.app.ui.components.Flag
import com.fieldmark.app.ui.components.SearchField
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.SeenHeardIcons
import com.fieldmark.app.ui.components.TaxonRow
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.components.rememberNow
import com.fieldmark.app.util.Format
import com.fieldmark.app.util.elapsedMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class AddBirdsViewModel(app: FieldmarkApplication, val checklistId: Long) : ViewModel() {
    private val repo = app.repository
    val checklist = repo.checklist(checklistId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val observations = repo.observations(checklistId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val index = repo.taxonIndex
    val showHawaii = repo.prefs.showHawaii
    /** Every past record, for "Lifer" / "New for TX" badges. */
    val lifeListRule = repo.prefs.lifeListRule
    val firsts = combine(repo.records, lifeListRule) { recs, rule -> FirstsIndex(recs, rule) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val guideData = app.guideData
    private val autoBackup = app.autoBackup

    var query by mutableStateOf("")
    /** Browse every bird instead of just those recorded in the list's state. */
    var showAllBirds by mutableStateOf(false)

    /** Species recorded in [state] on iNaturalist (taxon id -> record count), or null if unknown. */
    fun stateSpecies(state: String): Map<String, Int>? = if (state.isBlank()) null else guideData.regionSpecies(state)

    fun increment(observationId: Long) = viewModelScope.launch { repo.incrementObservation(observationId) }
    fun finish(then: () -> Unit) = viewModelScope.launch {
        repo.finishChecklist(checklistId)
        then()
        autoBackup.run(force = true)
    }
}

/** True for full species that should be filtered by where they occur. */
private fun Taxon.isRegional() = kind == TaxonKind.SPECIES || kind == TaxonKind.PROVISIONAL

/** Taxa grouped under family headers in taxonomic order, for browsing the whole index. */
fun browseSections(
    index: TaxonIndex,
    showHawaii: Boolean,
    includeExtinct: Boolean,
    only: Set<String>? = null,
): List<Pair<String, List<Taxon>>> {
    val sections = mutableListOf<Pair<String, MutableList<Taxon>>>()
    for (t in index.taxa) {
        if (t.hawaiiOnly && !showHawaii && only == null) continue
        if (t.isExtinct && !includeExtinct) continue
        if (only != null && t.kind != TaxonKind.CUSTOM && t.id !in only) continue
        val header = when (t.kind) {
            TaxonKind.CUSTOM -> "Your custom entries"
            TaxonKind.PROVISIONAL -> "Exotics & birds of unknown origin"
            else -> t.familyCommon.ifBlank { "Other" }
        }
        if (sections.lastOrNull()?.first != header) sections += header to mutableListOf()
        sections.last().second += t
    }
    return sections
}

@Composable
fun AddBirdsScreen(
    checklistId: Long,
    onBack: () -> Unit,
    onPickTaxon: (String) -> Unit,
    onCreateCustom: (String) -> Unit,
) {
    val app = app()
    val vm: AddBirdsViewModel = viewModel { AddBirdsViewModel(app, checklistId) }
    val checklist by vm.checklist.collectAsState()
    val observations by vm.observations.collectAsState()
    val index by vm.index.collectAsState()
    val showHawaii by vm.showHawaii.collectAsState()
    val firstsIndex by vm.firsts.collectAsState()
    val rule by vm.lifeListRule.collectAsState()
    val now by rememberNow()
    val listState = checklist?.state.orEmpty()
    val stateSpecies = remember(listState) { vm.stateSpecies(listState) }
    val year = checklist?.dateEpochDay?.let { LocalDate.ofEpochDay(it).year }
    val flagFor: (Taxon) -> Flag? = { t ->
        if (stateSpecies != null && t.isRegional() && t.countsAsSpecies && t.id !in stateSpecies) {
            Flag("Unusual in $listState", celebrate = false)
        } else {
            null
        }
    }
    val focus = LocalFocusManager.current
    var confirmFinish by remember { mutableStateOf(false) }

    val byTaxon = remember(observations) { observations.associateBy { it.taxon.id } }
    val speciesCount = observations.count { it.taxon.countsAsSpecies }
    val pick: (String) -> Unit = { id ->
        focus.clearFocus()
        vm.query = ""
        onPickTaxon(id)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = {
                    Column {
                        Text(
                            checklist?.let(Format::title) ?: "",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val c = checklist
                            if (c?.inProgress == true) {
                                Icon(
                                    Icons.Outlined.Timer, contentDescription = "Timer",
                                    modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    c.elapsedMillis(now)?.let(Format::elapsed).orEmpty() + "  ·  ",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                "$speciesCount species",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (checklist?.inProgress == true) {
                        TextButton(onClick = { confirmFinish = true }) { Text("Finish") }
                    } else {
                        TextButton(onClick = onBack) { Text("Done") }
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
                placeholder = "Find a bird (name or code)",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            val idx = index
            if (idx == null) {
                Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }
            val browseState = rememberLazyListState()
            val searchState = rememberLazyListState()
            LaunchedEffect(vm.query) { searchState.scrollToItem(0) }
            if (vm.query.isBlank()) {
                val regionFilter = stateSpecies?.takeIf { !vm.showAllBirds }?.let { species ->
                    // Keep "sp." entries and anything already on the list visible.
                    species.keys + idx.taxa.filter { !it.isRegional() }.map { it.id } + byTaxon.keys
                }
                val sections = remember(idx, showHawaii, regionFilter) {
                    browseSections(idx, showHawaii, includeExtinct = false, only = regionFilter)
                }
                LazyColumn(state = browseState, modifier = Modifier.fillMaxSize()) {
                    if (stateSpecies != null) {
                        item(key = "region-filter") {
                            Row(
                                Modifier.padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = !vm.showAllBirds,
                                    onClick = { vm.showAllBirds = false },
                                    label = { Text("Birds of ${Regions.displayName(listState)}") },
                                )
                                FilterChip(
                                    selected = vm.showAllBirds,
                                    onClick = { vm.showAllBirds = true },
                                    label = { Text("All birds") },
                                )
                            }
                        }
                    }
                    if (observations.isEmpty()) {
                        item { FirstBirdHint() }
                    } else {
                        stickyHeader { SectionHeader("On this list", trailing = "$speciesCount species") }
                        items(observations, key = { "obs-" + it.observation.id }) { o ->
                            val first = firstsIndex
                                ?.firsts(o.taxon.id, o.taxon.countsAsSpecies && rule.counts(o.observation.seen, o.observation.heard), checklistId, listState, checklist?.county.orEmpty(), year)
                                ?.headline(listState, year)
                            OnListRow(
                                o,
                                flag = first?.let { Flag(it, celebrate = true) } ?: flagFor(o.taxon),
                                onClick = { pick(o.taxon.id) },
                                onIncrement = { vm.increment(o.observation.id) },
                            )
                        }
                        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
                    }
                    sections.forEach { (family, taxa) ->
                        stickyHeader(key = "h-$family") { SectionHeader(family) }
                        items(taxa, key = { "t-" + it.id }) { t ->
                            TaxonRow(
                                taxon = t,
                                onClick = { pick(t.id) },
                                supporting = if (t.isUnidentified) t.note else null,
                                trailing = byTaxon[t.id]?.let { o -> { CountPill(Format.count(o.observation.count)) } },
                                flag = flagFor(t),
                            )
                        }
                    }
                }
            } else {
                val result = remember(vm.query, idx, showHawaii, stateSpecies) {
                    idx.search(vm.query, showHawaii, preferred = stateSpecies?.keys)
                }
                LazyColumn(state = searchState, modifier = Modifier.fillMaxSize()) {
                    if (result.fuzzy) {
                        item { Hint("No exact matches — showing close spellings.") }
                    }
                    items(result.taxa, key = { "r-" + it.id }) { t ->
                        TaxonRow(
                            taxon = t,
                            onClick = { pick(t.id) },
                            supporting = if (t.isUnidentified) t.note else null,
                            trailing = byTaxon[t.id]?.let { o -> { CountPill(Format.count(o.observation.count)) } },
                            flag = flagFor(t),
                        )
                    }
                    if (result.hiddenHawaiiMatches > 0) {
                        item {
                            Hint("${result.hiddenHawaiiMatches} Hawaii-only match(es) hidden. Turn them on in Settings.")
                        }
                    }
                    item {
                        TextButton(
                            onClick = { focus.clearFocus(); onCreateCustom(vm.query.trim()) },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Outlined.EditNote, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Not listed? Create custom entry “${vm.query.trim()}”")
                        }
                    }
                }
            }
        }
    }

    if (confirmFinish) {
        val c = checklist
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Finish this list?") },
            text = {
                Text(
                    "The timer stops at ${c?.elapsedMillis(now)?.let(Format::elapsed).orEmpty()} and the time is saved " +
                        "with the list. You can still add or change birds later."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmFinish = false
                    vm.finish(onBack)
                }) { Text("Finish") }
            },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Keep birding") } },
        )
    }
}

@Composable
private fun OnListRow(o: ObservationWithTaxon, flag: Flag?, onClick: () -> Unit, onIncrement: () -> Unit) {
    TaxonRow(
        taxon = o.taxon,
        onClick = onClick,
        flag = flag,
        supporting = o.observation.description.takeIf { it.isNotBlank() },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeenHeardIcons(o.observation.seen, o.observation.heard)
                Spacer(Modifier.width(8.dp))
                CountPill(Format.count(o.observation.count))
                Spacer(Modifier.width(4.dp))
                FilledTonalIconButton(onClick = onIncrement, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Add, contentDescription = "Add one ${o.taxon.commonName}")
                }
            }
        },
    )
}

@Composable
private fun FirstBirdHint() {
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Add your first bird", style = MaterialTheme.typography.titleSmall)
            Text(
                "Search above, or scroll the index below. Try a name (“cardinal”), a banding code " +
                    "(“NOCA”), a scientific name (“Spizella”), or an unidentified group " +
                    "(“peep”, “Empidonax sp.”).",
                style = MaterialTheme.typography.bodySmall,
            )
        }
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
