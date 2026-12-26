@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.species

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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.Regions
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.ui.components.BirdHero
import com.fieldmark.app.ui.components.EmptyState
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.SeenHeardIcons
import com.fieldmark.app.ui.components.StatTile
import com.fieldmark.app.ui.components.TaxonBadges
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.components.rarityDescription
import com.fieldmark.app.util.Format
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class SpeciesDetailViewModel(app: FieldmarkApplication, taxonId: String) : ViewModel() {
    private val repo = app.repository
    val taxon = repo.taxon(taxonId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val records = repo.records.map { all -> all.filter { it.taxonId == taxonId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val inProgress = repo.inProgress.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val homeState = repo.prefs.lastState
    val lifeListRule = repo.prefs.lifeListRule
}

@Composable
fun SpeciesDetailScreen(
    taxonId: String,
    onBack: () -> Unit,
    onOpenChecklist: (Long) -> Unit,
    onEditCustom: (String) -> Unit,
    onAddToList: (Long, String) -> Unit,
) {
    val app = app()
    val vm: SpeciesDetailViewModel = viewModel { SpeciesDetailViewModel(app, taxonId) }
    val taxon by vm.taxon.collectAsState()
    val records by vm.records.collectAsState()
    val inProgress by vm.inProgress.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text(taxon?.commonName ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (taxon?.kind == TaxonKind.CUSTOM) {
                        IconButton(onClick = { onEditCustom(taxonId) }) { Icon(Icons.Outlined.Edit, "Edit custom entry") }
                    }
                },
            )
        },
    ) { padding ->
        val t = taxon
        if (t == null) {
            if (records != null) {
                EmptyState(Icons.Outlined.Edit, "Entry not found", "This custom entry may have been deleted.", Modifier.padding(padding))
            }
            return@Scaffold
        }
        SpeciesContent(t, records.orEmpty(), inProgress.firstOrNull()?.let { it.id to Format.title(it) }, vm, padding, onOpenChecklist, onAddToList)
    }
}

@Composable
private fun SpeciesContent(
    t: Taxon,
    recs: List<ObservationRecord>,
    activeList: Pair<Long, String>?,
    vm: SpeciesDetailViewModel,
    padding: androidx.compose.foundation.layout.PaddingValues,
    onOpenChecklist: (Long) -> Unit,
    onAddToList: (Long, String) -> Unit,
) {
    val app = app()
    val wiki = rememberWiki(t)
    val homeState = vm.homeState
    val sortedRecs = remember(recs) {
        recs.sortedWith(compareByDescending<ObservationRecord> { it.dateEpochDay ?: Long.MIN_VALUE }
            .thenByDescending { it.startMinuteOfDay ?: -1 })
    }
    val rule by vm.lifeListRule.collectAsState()
    val tally = remember(recs, rule) { tallySpecies(recs, rule).firstOrNull() }

    LazyColumn(Modifier.fillMaxSize().padding(padding)) {
        item { BirdHero(t, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) }
        item { Header(t, homeState, app.guideData.regionSpecies(homeState)) }
        item { SibleyButtons(t, Modifier.padding(bottom = 4.dp)) }
        if (activeList != null) {
            item {
                Button(
                    onClick = { onAddToList(activeList.first, t.id) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add to current list (${activeList.second})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        wiki?.let { w ->
            item { SectionHeader("About") }
            item { GuideTextSection(w) }
        }
        item { SectionHeader("Your records") }
        if (tally == null) {
            item {
                Text(
                    "You haven't logged this one yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        } else {
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile(tally.lists.toString(), if (tally.lists == 1) "list" else "lists", Modifier.weight(1f))
                        StatTile(tally.totalLabel, "birds counted", Modifier.weight(1f))
                        StatTile(if (tally.maxCount == 0) "X" else tally.maxCount.toString(), "most on one list", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile(tally.seenRecords.toString(), "times by sight", Modifier.weight(1f))
                        StatTile(tally.heardRecords.toString(), "times by ear", Modifier.weight(1f))
                    }
                    if (tally.countsAsSpecies && !tally.onLifeList) {
                        Text(
                            "Heard but not yet seen, so it isn't on your life list. You can count heard-only birds in Settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    sortedRecs.lastOrNull()?.let { first ->
                        Text(
                            "First recorded ${Format.shortDate(first.dateEpochDay)}" +
                                first.locationName.takeIf { it.isNotBlank() }?.let { " at $it" }.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
            items(sortedRecs, key = { it.obsId }) { r -> RecordRow(r, onClick = { onOpenChecklist(r.checklistId) }) }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        item { SectionHeader("More references") }
        item { FieldGuideLinks(t, showSibley = false) }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun Header(t: Taxon, homeState: String, regionCounts: Map<String, Int>?) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(t.commonName, style = MaterialTheme.typography.headlineSmall)
        if (t.scientificName.isNotBlank() && t.scientificName != t.commonName) {
            Text(
                t.scientificName, style = MaterialTheme.typography.titleMedium, fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TaxonBadges(t)
        val facts = buildList {
            if (t.familyCommon.isNotBlank()) {
                add(t.familyCommon + if (t.familyScientific.isNotBlank()) " (${t.familyScientific})" else "")
            }
            if (t.alphaCode.isNotBlank()) add("Banding code ${t.alphaCode}")
            rarityDescription(t.abaCode).takeIf { it.isNotBlank() }?.let(::add)
            if (regionCounts != null && homeState.isNotBlank() && t.countsAsSpecies && t.kind != TaxonKind.CUSTOM) {
                val n = regionCounts[t.id]
                add(
                    if (n == null) "No iNaturalist records in ${Regions.displayName(homeState)} — unusual there"
                    else "Recorded in ${Regions.displayName(homeState)} (${"%,d".format(n)} iNaturalist records)"
                )
            }
            if (t.aliasList.isNotEmpty()) add("Also known as: " + t.aliasList.joinToString(", "))
            if (t.hawaiiOnly) add("In the ABA Area, found only in Hawaii")
            if (t.note.isNotBlank()) add(t.note)
            if (t.kind == TaxonKind.CUSTOM) {
                add(if (t.countsAsSpecies) "Counts toward your species totals" else "Doesn't count toward species totals")
            } else if (!t.countsAsSpecies) {
                add("Unidentified-bird entry: logged, but not added to species totals")
            }
        }
        facts.forEach {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RecordRow(r: ObservationRecord, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(Format.longDate(r.dateEpochDay), style = MaterialTheme.typography.bodyLarge)
            val place = listOf(r.locationName, r.county, Regions.displayName(r.state)).filter { it.isNotBlank() }
            if (place.isNotEmpty()) {
                Text(
                    place.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        SeenHeardIcons(r.seen, r.heard)
        Spacer(Modifier.width(12.dp))
        Text(Format.count(r.count), style = MaterialTheme.typography.titleMedium)
    }
}
