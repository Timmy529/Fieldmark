@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.fieldmark.app.ui.lists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.fieldmark.app.data.ChecklistSummary
import com.fieldmark.app.data.ListSort
import com.fieldmark.app.data.Regions
import com.fieldmark.app.domain.normalizeForSearch
import com.fieldmark.app.ui.components.EmptyState
import com.fieldmark.app.ui.components.SearchField
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.components.rememberNow
import com.fieldmark.app.util.Format
import com.fieldmark.app.util.TimeOfDay
import com.fieldmark.app.util.elapsedMillis
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

class YourListsViewModel(app: FieldmarkApplication) : ViewModel() {
    val repo = app.repository
    val summaries = repo.summaries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val records = repo.records.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val lifeListRule = repo.prefs.lifeListRule
    val sort = repo.prefs.listSort
    val reversed = repo.prefs.sortReversed

    var query by mutableStateOf("")
    var dateFrom by mutableStateOf<Long?>(null)
    var dateTo by mutableStateOf<Long?>(null)
}

/** Everything a list can be found by, flattened to normalized text. */
private fun searchText(s: ChecklistSummary): String {
    val c = s.checklist
    val parts = mutableListOf(c.locationName, c.county, c.state, Regions.displayName(c.state), c.notes)
    c.dateEpochDay?.let { day ->
        val d = LocalDate.ofEpochDay(day)
        parts += d.toString()
        parts += Format.longDate(day)
        parts += d.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
        parts += d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        parts += "${d.monthValue}/${d.dayOfMonth}/${d.year}"
        if (d.dayOfWeek == DayOfWeek.SATURDAY || d.dayOfWeek == DayOfWeek.SUNDAY) parts += "weekend"
    }
    c.startMinuteOfDay?.let { m ->
        parts += Format.time(m)
        parts += "%d:%02d".format(m / 60, m % 60)
        parts += TimeOfDay.of(m).label
    }
    s.taxaText?.split('|')?.forEach { parts += it.replace('~', ' ') }
    return normalizeForSearch(parts.joinToString(" | "))
}

private fun matchedSpecies(s: ChecklistSummary, qTokens: List<String>): List<String> =
    s.taxaText.orEmpty().split('|').filter { it.isNotBlank() }.mapNotNull { pair ->
        val norm = normalizeForSearch(pair.replace('~', ' '))
        if (qTokens.all { norm.contains(it) }) pair.substringBefore('~') else null
    }

private fun groupLabel(sort: ListSort, s: ChecklistSummary): String? {
    val c = s.checklist
    return when (sort) {
        ListSort.DATE -> Format.monthYear(c.dateEpochDay)
        ListSort.LOCATION -> c.locationName.ifBlank { "No location name" }
        ListSort.TIME_OF_DAY -> TimeOfDay.of(c.startMinuteOfDay).label
        ListSort.STATE -> c.state.takeIf { it.isNotBlank() }?.let(Regions::displayName) ?: "No state"
        ListSort.COUNTY -> c.county.takeIf { it.isNotBlank() }?.let { Format.countyLabel(it, c.state) + ", " + c.state }
            ?: "No county"
        ListSort.SPECIES, ListSort.DURATION -> null
    }
}

private fun comparatorFor(sort: ListSort): Comparator<ChecklistSummary> {
    val newestFirst = compareByDescending<ChecklistSummary> { it.checklist.dateEpochDay ?: Long.MIN_VALUE }
        .thenByDescending { it.checklist.startMinuteOfDay ?: -1 }
        .thenByDescending { it.checklist.createdAt }
    val text: (String) -> String = { it.trim().lowercase().ifEmpty { "￿" } }
    return when (sort) {
        ListSort.DATE -> newestFirst
        ListSort.LOCATION -> compareBy<ChecklistSummary> { text(it.checklist.locationName) }.then(newestFirst)
        ListSort.TIME_OF_DAY -> compareBy<ChecklistSummary> { it.checklist.startMinuteOfDay ?: Int.MAX_VALUE }.then(newestFirst)
        ListSort.STATE -> compareBy<ChecklistSummary> { text(Regions.displayName(it.checklist.state)) }.then(newestFirst)
        ListSort.COUNTY -> compareBy<ChecklistSummary> { text(it.checklist.state) }
            .thenBy { text(it.checklist.county) }.then(newestFirst)
        ListSort.SPECIES -> compareByDescending<ChecklistSummary> { it.speciesCount }.then(newestFirst)
        ListSort.DURATION -> compareByDescending<ChecklistSummary> { it.checklist.durationMinutes ?: -1 }.then(newestFirst)
    }
}

@Composable
fun YourListsScreen(
    onOpenChecklist: (Long) -> Unit,
    onResumeChecklist: (Long) -> Unit,
    onNewList: () -> Unit,
    onOpenState: (String) -> Unit,
    onOpenSpecies: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val app = app()
    val vm: YourListsViewModel = viewModel { YourListsViewModel(app) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val summaries by vm.summaries.collectAsState()
    val records by vm.records.collectAsState()
    val rule by vm.lifeListRule.collectAsState()

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Your Lists") },
                    actions = { IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, "Settings & backup") } },
                )
                PrimaryTabRow(selectedTabIndex = tab) {
                    listOf("Checklists", "States", "Stats").forEachIndexed { i, label ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(label) })
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val lists = summaries ?: return@Box
            val recs = records ?: return@Box
            when (tab) {
                0 -> ChecklistsTab(vm, lists, onOpenChecklist, onResumeChecklist, onNewList)
                1 -> StatesTab(lists.map { it.checklist }, recs, rule, onOpenState)
                else -> StatsTab(lists.map { it.checklist }, recs, rule, onOpenSpecies, onOpenChecklist)
            }
        }
    }
}

@Composable
private fun ChecklistsTab(
    vm: YourListsViewModel,
    summaries: List<ChecklistSummary>,
    onOpenChecklist: (Long) -> Unit,
    onResumeChecklist: (Long) -> Unit,
    onNewList: () -> Unit,
) {
    val sort by vm.sort.collectAsState()
    val reversed by vm.reversed.collectAsState()
    var sortMenu by remember { mutableStateOf(false) }
    var showRange by remember { mutableStateOf(false) }

    if (summaries.isEmpty()) {
        EmptyState(
            Icons.AutoMirrored.Outlined.ListAlt,
            "No lists yet",
            "Your checklists stay on this phone — private, just for you. Start one when you head out.",
            action = { Button(onClick = onNewList) { Text("Create a new list") } },
        )
        return
    }

    val haystacks = remember(summaries) { summaries.associate { it.checklist.id to searchText(it) } }
    val qTokens = normalizeForSearch(vm.query).split(' ').filter { it.isNotEmpty() }
    val filtered = remember(summaries, vm.query, vm.dateFrom, vm.dateTo, sort, reversed) {
        val matches = summaries.filter { s ->
            val day = s.checklist.dateEpochDay
            val inRange = (vm.dateFrom == null && vm.dateTo == null) ||
                (day != null && day >= (vm.dateFrom ?: Long.MIN_VALUE) && day <= (vm.dateTo ?: Long.MAX_VALUE))
            inRange && qTokens.all { haystacks[s.checklist.id].orEmpty().contains(it) }
        }
        val sorted = matches.sortedWith(comparatorFor(sort))
        if (reversed) sorted.reversed() else sorted
    }
    val active = summaries.filter { it.checklist.inProgress }

    LazyColumn(Modifier.fillMaxSize().imePadding()) {
        active.forEach { s -> item(key = "active-${s.checklist.id}") { InProgressCard(s) { onResumeChecklist(s.checklist.id) } } }
        item {
            SearchField(
                value = vm.query,
                onValueChange = { vm.query = it },
                placeholder = "Search species, place, date, or time",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        item {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    AssistChip(
                        onClick = { sortMenu = true },
                        label = { Text("Sort: ${sort.label}") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null, Modifier.size(18.dp)) },
                    )
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        ListSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                leadingIcon = { if (option == sort) Icon(Icons.Filled.Check, null) },
                                onClick = { vm.repo.prefs.setListSort(option); sortMenu = false },
                            )
                        }
                    }
                }
                FilterChip(
                    selected = reversed,
                    onClick = { vm.repo.prefs.setSortReversed(!reversed) },
                    label = { Text("Reverse") },
                    leadingIcon = { Icon(Icons.Outlined.SwapVert, null, Modifier.size(18.dp)) },
                )
                val rangeSet = vm.dateFrom != null || vm.dateTo != null
                FilterChip(
                    selected = rangeSet,
                    onClick = { showRange = true },
                    label = {
                        Text(
                            if (rangeSet) "${Format.shortDate(vm.dateFrom)} – ${Format.shortDate(vm.dateTo ?: vm.dateFrom)}"
                            else "Date range"
                        )
                    },
                    leadingIcon = { Icon(Icons.Outlined.DateRange, null, Modifier.size(18.dp)) },
                    trailingIcon = if (rangeSet) {
                        {
                            Icon(
                                Icons.Filled.Close, "Clear date range",
                                Modifier
                                    .size(18.dp)
                                    .then(Modifier),
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
        item {
            Text(
                when {
                    filtered.size != summaries.size -> "${filtered.size} of ${summaries.size} lists"
                    summaries.size == 1 -> "1 list"
                    else -> "${summaries.size} lists"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        var lastGroup: String? = null
        filtered.forEach { s ->
            val group = groupLabel(sort, s)
            if (group != null && group != lastGroup) {
                stickyHeader(key = "g-$group-${s.checklist.id}") { SectionHeader(group) }
                lastGroup = group
            }
            item(key = s.checklist.id) {
                ChecklistCard(
                    s,
                    matched = if (qTokens.isEmpty()) emptyList() else matchedSpecies(s, qTokens),
                    onClick = { onOpenChecklist(s.checklist.id) },
                )
            }
        }
        if (filtered.isEmpty()) {
            item {
                Text(
                    "No lists match.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showRange) {
        val state = rememberDateRangePickerState(
            initialSelectedStartDateMillis = vm.dateFrom?.let { it * 86_400_000L },
            initialSelectedEndDateMillis = vm.dateTo?.let { it * 86_400_000L },
        )
        val toDay: (Long?) -> Long? = { ms -> ms?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() } }
        DatePickerDialog(
            onDismissRequest = { showRange = false },
            confirmButton = {
                TextButton(onClick = {
                    vm.dateFrom = toDay(state.selectedStartDateMillis)
                    vm.dateTo = toDay(state.selectedEndDateMillis) ?: vm.dateFrom
                    showRange = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.dateFrom = null
                    vm.dateTo = null
                    showRange = false
                }) { Text("Clear") }
            },
        ) {
            DateRangePicker(state = state, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun InProgressCard(s: ChecklistSummary, onResume: () -> Unit) {
    val now by rememberNow()
    Card(
        onClick = onResume,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Timer, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("In progress", style = MaterialTheme.typography.labelLarge)
                Text(Format.title(s.checklist), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${s.speciesCount} species so far", style = MaterialTheme.typography.bodySmall)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(s.checklist.elapsedMillis(now)?.let(Format::elapsed).orEmpty(), style = MaterialTheme.typography.titleLarge)
                Text("Resume", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun ChecklistCard(s: ChecklistSummary, matched: List<String>, onClick: () -> Unit) {
    val c = s.checklist
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Format.title(c), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val place = Format.place(c)
                if (c.locationName.isNotBlank() && place.isNotBlank()) {
                    Text(
                        place, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                val whenText = listOf(
                    Format.longDate(c.dateEpochDay),
                    Format.time(c.startMinuteOfDay),
                    Format.duration(c.durationMinutes),
                ).filter { it.isNotBlank() }.joinToString("  ·  ")
                Text(whenText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (c.inProgress) {
                    Text("In progress", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (matched.isNotEmpty()) {
                    Text(
                        "Has: " + matched.take(4).joinToString(", ") + if (matched.size > 4) "…" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.speciesCount.toString(), style = MaterialTheme.typography.headlineSmall)
                Text("species", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
