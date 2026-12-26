package com.fieldmark.app.ui.lists

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.domain.LifeListRule
import com.fieldmark.app.domain.SpeciesTally
import com.fieldmark.app.domain.overview
import com.fieldmark.app.domain.tallySpecies
import com.fieldmark.app.ui.components.BarRow
import com.fieldmark.app.ui.components.EmptyState
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.StatTile
import com.fieldmark.app.util.Format
import java.time.LocalDate

private const val TOP_N = 10

@Composable
fun StatsTab(
    checklists: List<Checklist>,
    records: List<ObservationRecord>,
    rule: LifeListRule,
    onOpenSpecies: (String) -> Unit,
    onOpenChecklist: (Long) -> Unit,
) {
    val thisYear = LocalDate.now().year
    val years = remember(checklists) {
        checklists.mapNotNull { c -> c.dateEpochDay?.let { LocalDate.ofEpochDay(it).year } }.distinct().sortedDescending()
    }
    // null = all time
    var year by rememberSaveable { mutableStateOf<Int?>(null) }

    val inYear: (Long?) -> Boolean = { day -> year == null || (day != null && LocalDate.ofEpochDay(day).year == year) }
    val lists = remember(checklists, year) { checklists.filter { inYear(it.dateEpochDay) } }
    val recs = remember(records, year) { records.filter { inYear(it.dateEpochDay) } }
    val tallies = remember(recs, rule) { tallySpecies(recs, rule) }
    val species = remember(tallies) { tallies.filter { it.countsAsSpecies } }
    val ov = remember(lists, recs, tallies) { overview(lists, recs, tallies) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = year == null, onClick = { year = null }, label = { Text("All time") })
                (listOf(thisYear) + years).distinct().forEach { y ->
                    FilterChip(selected = year == y, onClick = { year = y }, label = { Text(y.toString()) })
                }
            }
        }
        if (recs.isEmpty()) {
            item {
                EmptyState(
                    Icons.Outlined.Insights,
                    "No birds logged${year?.let { " in $it" }.orEmpty()}",
                    "Once you add birds to your lists, your top species, biggest counts, and sight-vs-ear totals show up here.",
                )
            }
            return@LazyColumn
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(ov.species.toString(), "species", Modifier.weight(1f))
                    StatTile(ov.lists.toString(), if (ov.lists == 1) "list" else "lists", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("%,d".format(ov.birds), "birds counted", Modifier.weight(1f))
                    StatTile(
                        if (ov.minutes >= 60) "%.1f h".format(ov.minutes / 60.0) else "${ov.minutes} min",
                        "in the field",
                        Modifier.weight(1f),
                    )
                }
                if (ov.otherTaxa > 0) {
                    Text(
                        "Plus ${ov.otherTaxa} unidentified (sp.) or custom entries, not counted as species.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (ov.heardOnlySpecies > 0) {
                    Text(
                        "${ov.heardOnlySpecies} species you've only heard aren't counted (Settings \u2192 Life list).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item { SectionHeader("By eye vs. by ear", Modifier.padding(top = 8.dp)) }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile(ov.seenRecords.toString(), "IDs by sight", Modifier.weight(1f))
                    StatTile(ov.heardRecords.toString(), "IDs by ear", Modifier.weight(1f))
                    StatTile(ov.bothRecords.toString(), "both", Modifier.weight(1f))
                }
                Text(
                    "${ov.speciesSeen} species identified by sight and ${ov.speciesHeard} by ear. " +
                        "An entry marked both seen and heard counts toward each.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        rankedSection(
            title = "Most often recorded",
            caption = "Species on the most lists",
            rows = species.sortedWith(compareByDescending<SpeciesTally> { it.lists }.thenBy { it.sortOrder }).take(TOP_N),
            value = { it.lists },
            valueText = { if (it.lists == 1) "1 list" else "${it.lists} lists" },
            onClick = { onOpenSpecies(it.taxonId) },
        )
        rankedSection(
            title = "Highest total count",
            caption = "Most individuals across all lists",
            rows = species.filter { it.total > 0 }
                .sortedWith(compareByDescending<SpeciesTally> { it.total }.thenBy { it.sortOrder }).take(TOP_N),
            value = { it.total },
            valueText = { "%,d".format(it.total) },
            onClick = { onOpenSpecies(it.taxonId) },
        )
        rankedSection(
            title = "Biggest single count",
            caption = "Most on one list — tap to open that list",
            rows = species.filter { it.maxCount > 0 }
                .sortedWith(compareByDescending<SpeciesTally> { it.maxCount }.thenBy { it.sortOrder }).take(5),
            value = { it.maxCount },
            valueText = { "%,d".format(it.maxCount) },
            onClick = { t -> t.maxCountChecklistId?.let(onOpenChecklist) ?: onOpenSpecies(t.taxonId) },
        )
        rankedSection(
            title = "Lowest total count",
            caption = "Your scarcest birds (uncounted “X” entries excluded)",
            rows = species.filter { it.total > 0 }
                .sortedWith(compareBy<SpeciesTally> { it.total }.thenBy { it.lists }.thenBy { it.sortOrder }).take(TOP_N),
            value = { it.total },
            valueText = { "%,d".format(it.total) },
            onClick = { onOpenSpecies(it.taxonId) },
        )

        val heardOnly = species.filter { it.heardOnly }
        if (heardOnly.isNotEmpty()) {
            item { SectionHeader("Heard only", Modifier.padding(top = 8.dp), trailing = "${heardOnly.size} species") }
            item {
                Text(
                    "Identified by ear but never seen — targets for a better look.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            items(heardOnly, key = { "ho-" + it.taxonId }) { t ->
                BarRow(
                    taxonId = t.taxonId,
                    label = t.commonName,
                    value = t.heardRecords.toFloat(),
                    max = heardOnly.maxOf { it.heardRecords }.toFloat(),
                    valueText = "${t.heardRecords}×",
                    sublabel = "last ${Format.shortDate(t.lastEpochDay)}",
                    onClick = { onOpenSpecies(t.taxonId) },
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun LazyListScope.rankedSection(
    title: String,
    caption: String,
    rows: List<SpeciesTally>,
    value: (SpeciesTally) -> Int,
    valueText: (SpeciesTally) -> String,
    onClick: (SpeciesTally) -> Unit,
) {
    if (rows.isEmpty()) return
    val max = rows.maxOf(value).toFloat()
    item(key = "h-$title") { SectionHeader(title, Modifier.padding(top = 8.dp)) }
    item(key = "c-$title") {
        Text(
            caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
    }
    items(rows, key = { "$title-${it.taxonId}" }) { t ->
        BarRow(
            taxonId = t.taxonId,
            label = t.commonName,
            value = value(t).toFloat(),
            max = max,
            valueText = valueText(t),
            onClick = { onClick(t) },
        )
    }
}
