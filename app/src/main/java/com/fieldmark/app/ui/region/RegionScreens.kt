@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.region

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.ChecklistSummary
import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.Regions
import com.fieldmark.app.data.countyKey
import com.fieldmark.app.domain.LifeListRule
import com.fieldmark.app.domain.SpeciesTally
import com.fieldmark.app.domain.tallyCounties
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.ui.components.BirdThumb
import com.fieldmark.app.ui.components.LocalPhotosOn
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.StatTile
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.lists.AreaRow
import com.fieldmark.app.util.Format
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Lists and observation records restricted to one state (and optionally one county). */
class AreaViewModel(app: FieldmarkApplication, state: String, county: String?) : ViewModel() {
    data class Data(val lists: List<ChecklistSummary>, val records: List<ObservationRecord>, val rule: LifeListRule)

    val data = combine(app.repository.summaries, app.repository.records, app.repository.prefs.lifeListRule) { summaries, records, rule ->
        val inArea: (String, String) -> Boolean = { s, c -> s == state && (county == null || countyKey(c) == county) }
        Data(
            lists = summaries.filter { inArea(it.checklist.state, it.checklist.county) },
            records = records.filter { inArea(it.state, it.county) },
            rule = rule,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun StateDetailScreen(
    state: String,
    onBack: () -> Unit,
    onOpenCounty: (String) -> Unit,
    onOpenSpecies: (String) -> Unit,
    onOpenChecklist: (Long) -> Unit,
) {
    val app = app()
    val vm: AreaViewModel = viewModel { AreaViewModel(app, state, null) }
    val data by vm.data.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    AreaScaffold(Regions.displayName(state), onBack) {
        val d = data ?: return@AreaScaffold
        val tallies = remember(d) { tallySpecies(d.records, d.rule) }
        val counties = remember(d) { tallyCounties(d.lists.map { it.checklist }, d.records, d.rule) }
        LazyColumn(Modifier.fillMaxSize()) {
            item { Totals(tallies, d) }
            item {
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf("Counties", "Species", "Lists").forEachIndexed { i, label ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                    }
                }
            }
            when (tab) {
                0 -> items(counties, key = { "c-" + it.key }) { c ->
                    AreaRow(
                        title = if (c.key.isEmpty()) c.label else Format.countyLabel(c.label, state),
                        species = c.species,
                        lists = c.lists,
                        onClick = { onOpenCounty(c.key) },
                    )
                }
                1 -> speciesItems(tallies, onOpenSpecies)
                else -> listItems(d.lists, onOpenChecklist)
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun CountyDetailScreen(
    state: String,
    countyKey: String,
    onBack: () -> Unit,
    onOpenSpecies: (String) -> Unit,
    onOpenChecklist: (Long) -> Unit,
) {
    val app = app()
    val vm: AreaViewModel = viewModel { AreaViewModel(app, state, countyKey) }
    val data by vm.data.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val name = data?.lists?.firstOrNull()?.checklist?.county?.takeIf { it.isNotBlank() }
        ?.let { Format.countyLabel(it, state) } ?: "No county"

    AreaScaffold("$name, $state", onBack) {
        val d = data ?: return@AreaScaffold
        val tallies = remember(d) { tallySpecies(d.records, d.rule) }
        LazyColumn(Modifier.fillMaxSize()) {
            item { Totals(tallies, d) }
            item {
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf("Species", "Lists").forEachIndexed { i, label ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                    }
                }
            }
            if (tab == 0) speciesItems(tallies, onOpenSpecies) else listItems(d.lists, onOpenChecklist)
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun AreaScaffold(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) { content() }
    }
}

@Composable
private fun Totals(tallies: List<SpeciesTally>, d: AreaViewModel.Data) {
    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatTile(tallies.count { it.onLifeList }.toString(), "species", Modifier.weight(1f))
        StatTile(d.lists.size.toString(), if (d.lists.size == 1) "list" else "lists", Modifier.weight(1f))
        StatTile("%,d".format(d.records.sumOf { it.count ?: 0 }), "birds counted", Modifier.weight(1f))
    }
}

private fun LazyListScope.speciesItems(tallies: List<SpeciesTally>, onOpenSpecies: (String) -> Unit) {
    val species = tallies.filter { it.onLifeList }
    val heardOnly = tallies.filter { it.countsAsSpecies && !it.onLifeList }
    val others = tallies.filter { !it.countsAsSpecies }
    item { SectionHeader("Species", trailing = "taxonomic order") }
    items(species, key = { "s-" + it.taxonId }) { t -> TallyRow(t) { onOpenSpecies(t.taxonId) } }
    if (heardOnly.isNotEmpty()) {
        item { SectionHeader("Heard only (not counted)") }
        items(heardOnly, key = { "h-" + it.taxonId }) { t -> TallyRow(t) { onOpenSpecies(t.taxonId) } }
    }
    if (others.isNotEmpty()) {
        item { SectionHeader("Unidentified & custom") }
        items(others, key = { "o-" + it.taxonId }) { t -> TallyRow(t) { onOpenSpecies(t.taxonId) } }
    }
}

private fun LazyListScope.listItems(lists: List<ChecklistSummary>, onOpenChecklist: (Long) -> Unit) {
    val sorted = lists.sortedWith(
        compareByDescending<ChecklistSummary> { it.checklist.dateEpochDay ?: Long.MIN_VALUE }
            .thenByDescending { it.checklist.startMinuteOfDay ?: -1 }
    )
    items(sorted, key = { "l-" + it.checklist.id }) { s -> ListRow(s.checklist, s.speciesCount) { onOpenChecklist(s.checklist.id) } }
}

@Composable
private fun TallyRow(t: SpeciesTally, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (LocalPhotosOn.current) {
            BirdThumb(t.taxonId)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(t.commonName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                t.scientificName,
                style = MaterialTheme.typography.bodySmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(t.totalLabel, style = MaterialTheme.typography.titleSmall)
            Text(
                if (t.lists == 1) "1 list" else "${t.lists} lists",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ListRow(c: Checklist, species: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(Format.title(c), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(Format.longDate(c.dateEpochDay), Format.time(c.startMinuteOfDay)).filter { it.isNotBlank() }
                    .joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text("$species species", style = MaterialTheme.typography.titleSmall)
    }
}
