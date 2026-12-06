@file:OptIn(ExperimentalLayoutApi::class)

package com.fieldmark.app.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.ObservationRecord
import com.fieldmark.app.data.Regions
import com.fieldmark.app.domain.AreaTally
import com.fieldmark.app.domain.LifeListRule
import com.fieldmark.app.domain.tallyStates
import com.fieldmark.app.ui.components.EmptyState
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.theme.LocalMapColors
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Splits 1..max into at most [steps] bins on a square-root scale, so one heavily birded state
 * doesn't push every other state into the lightest color. Bin upper bounds are distinct.
 */
private class Bins(max: Int, steps: Int) {
    val uppers: List<Int> = (1..minOf(steps, max).coerceAtLeast(1))
        .map { i -> ceil(max * (i.toDouble() / minOf(steps, max).coerceAtLeast(1)).let { it * it }).toInt().coerceAtLeast(1) }
        .distinct()
    val count = uppers.size
    val rampIndex = (0 until count).map { i ->
        if (count == 1) steps / 2 else (i * (steps - 1).toDouble() / (count - 1)).roundToInt()
    }

    fun binOf(value: Int): Int = uppers.indexOfFirst { value <= it }.let { if (it < 0) count - 1 else it }
    fun lower(i: Int) = if (i == 0) 1 else uppers[i - 1] + 1
}

@Composable
fun StatesTab(checklists: List<Checklist>, records: List<ObservationRecord>, rule: LifeListRule, onOpenState: (String) -> Unit) {
    val tallies = remember(checklists, records, rule) { tallyStates(checklists, records, rule) }
    if (tallies.isEmpty()) {
        EmptyState(
            Icons.Outlined.Map,
            "No states yet",
            "Lists with a state filled in show up here, with a count of the species you've found in each.",
        )
        return
    }
    val ranked = tallies.values.sortedWith(compareByDescending<AreaTally> { it.species }.thenBy { Regions.displayName(it.key) })
    val maxSpecies = tallies.values.filter { Regions.tileGrid.containsKey(it.key) }.maxOfOrNull { it.species } ?: 0
    val ramp = LocalMapColors.current.ramp
    val bins = remember(maxSpecies, ramp.size) { Bins(maxSpecies, ramp.size) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "Species found in each state",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
        }
        item { TileMap(tallies, bins, onOpenState) }
        if (maxSpecies > 0) item { Legend(bins) }
        item { SectionHeader("States & provinces", trailing = "${ranked.size} birded") }
        items(ranked, key = { it.key }) { t ->
            AreaRow(
                title = Regions.displayName(t.key),
                species = t.species,
                lists = t.lists,
                onClick = { onOpenState(t.key) },
            )
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TileMap(tallies: Map<String, AreaTally>, bins: Bins, onOpenState: (String) -> Unit) {
    val colors = LocalMapColors.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        val gap = 3.dp
        val tile = (maxWidth - gap * (Regions.TILE_COLUMNS - 1)) / Regions.TILE_COLUMNS
        Box(Modifier.height(tile * Regions.TILE_ROWS + gap * (Regions.TILE_ROWS - 1))) {
            Regions.tileGrid.forEach { (code, pos) ->
                val tally = tallies[code]
                val species = tally?.species ?: 0
                val fill: Color = if (species > 0) colors.ramp[bins.rampIndex[bins.binOf(species)]] else colors.empty
                val ink = when {
                    species == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
                    fill.luminance() > 0.35f -> colors.inkOnLight
                    else -> colors.inkOnDark
                }
                Box(
                    Modifier
                        .offset(x = (tile + gap) * pos.first, y = (tile + gap) * pos.second)
                        .size(tile)
                        .clip(RoundedCornerShape(4.dp))
                        .background(fill)
                        .clickable(enabled = tally != null) { onOpenState(code) }
                        .semantics {
                            contentDescription = "${Regions.displayName(code)}: $species species"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(code, color = ink, fontSize = 10.sp, lineHeight = 11.sp, fontWeight = FontWeight.SemiBold)
                        if (species > 0) {
                            Text(species.toString(), color = ink, fontSize = 9.sp, lineHeight = 10.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Legend(bins: Bins) {
    val colors = LocalMapColors.current
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LegendItem(colors.empty, "none")
        for (i in 0 until bins.count) {
            val lo = bins.lower(i)
            val hi = bins.uppers[i]
            LegendItem(colors.ramp[bins.rampIndex[i]], if (lo == hi) "$lo" else "$lo–$hi")
        }
        Text("species", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A row for a state or county: name on the left, species and list counts on the right. */
@Composable
fun AreaRow(title: String, species: Int, lists: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text("$species species", style = MaterialTheme.typography.titleSmall)
            Text(
                if (lists == 1) "1 list" else "$lists lists",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
