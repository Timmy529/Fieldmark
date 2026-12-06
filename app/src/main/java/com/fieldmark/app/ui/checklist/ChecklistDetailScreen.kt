@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.checklist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.Checklist
import com.fieldmark.app.ui.components.ConfirmDialog
import com.fieldmark.app.ui.components.CountPill
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.SeenHeardIcons
import com.fieldmark.app.ui.components.StatTile
import com.fieldmark.app.ui.components.TaxonRow
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.components.rememberNow
import com.fieldmark.app.util.Format
import com.fieldmark.app.util.elapsedMillis
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChecklistDetailViewModel(app: FieldmarkApplication, val checklistId: Long) : ViewModel() {
    private val repo = app.repository
    private val autoBackup = app.autoBackup
    val checklist = repo.checklist(checklistId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val observations = repo.observations(checklistId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun finish() = viewModelScope.launch {
        repo.finishChecklist(checklistId)
        autoBackup.run(force = true)
    }
    fun delete(then: () -> Unit) = viewModelScope.launch { repo.deleteChecklist(checklistId); then() }
}

@Composable
fun ChecklistDetailScreen(
    checklistId: Long,
    onBack: () -> Unit,
    onAddBirds: () -> Unit,
    onEdit: () -> Unit,
    onOpenObservation: (String) -> Unit,
) {
    val app = app()
    val vm: ChecklistDetailViewModel = viewModel { ChecklistDetailViewModel(app, checklistId) }
    val checklist by vm.checklist.collectAsState()
    val observations by vm.observations.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("Checklist") },
                actions = {
                    IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, "Edit details") }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, "More options") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Delete list") },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                            onClick = { menuOpen = false; confirmDelete = true },
                        )
                    }
                },
            )
        },
    ) { padding ->
        val c = checklist ?: return@Scaffold
        val species = observations.count { it.taxon.countsAsSpecies }
        val others = observations.size - species
        val birds = observations.sumOf { it.observation.count ?: 0 }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item { HeaderCard(c, onFinish = { confirmFinish = true }, onAddBirds = onAddBirds) }
            item {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatTile(species.toString(), "species" + if (others > 0) " (+$others sp.)" else "", Modifier.weight(1f))
                    StatTile(birds.toString(), "birds counted", Modifier.weight(1f))
                    StatTile(
                        "${observations.count { it.observation.seen }}/${observations.count { it.observation.heard }}",
                        "by sight / by ear",
                        Modifier.weight(1f),
                    )
                }
            }
            item { SectionHeader("Birds", trailing = "tap to edit") }
            if (observations.isEmpty()) {
                item {
                    Text(
                        "No birds on this list yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(observations, key = { it.observation.id }) { o ->
                TaxonRow(
                    taxon = o.taxon,
                    onClick = { onOpenObservation(o.taxon.id) },
                    supporting = o.observation.description.takeIf { it.isNotBlank() },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SeenHeardIcons(o.observation.seen, o.observation.heard)
                            Spacer(Modifier.width(8.dp))
                            CountPill(Format.count(o.observation.count))
                        }
                    },
                )
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete this list?",
            text = "This permanently removes the list and all ${observations.size} entries on it.",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(onBack) },
            onDismiss = { confirmDelete = false },
        )
    }
    if (confirmFinish) {
        ConfirmDialog(
            title = "Finish this list?",
            text = "The timer stops now and the total time is saved. You can still add or change birds later.",
            confirmLabel = "Finish",
            onConfirm = { vm.finish() },
            onDismiss = { confirmFinish = false },
        )
    }
}

@Composable
private fun HeaderCard(c: Checklist, onFinish: () -> Unit, onAddBirds: () -> Unit) {
    val now by rememberNow()
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (c.inProgress) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(Format.title(c), style = MaterialTheme.typography.titleLarge)
            val place = Format.place(c)
            if (place.isNotBlank() && c.locationName.isNotBlank()) InfoLine(Icons.Outlined.Place, place)
            if (c.latitude != null && c.longitude != null) {
                val context = LocalContext.current
                Row(
                    Modifier.clickable { openMap(context, c.latitude, c.longitude, c.locationName) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "%.5f, %.5f".format(c.latitude, c.longitude) +
                            (c.accuracyM?.let { "  ±${distanceLabel(it.toDouble())}" }.orEmpty()),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Map", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            InfoLine(
                Icons.Outlined.Event,
                Format.longDate(c.dateEpochDay) + Format.time(c.startMinuteOfDay).takeIf { it.isNotBlank() }
                    ?.let { "  ·  $it" }.orEmpty(),
            )
            val elapsed = c.elapsedMillis(now)
            when {
                c.inProgress -> InfoLine(Icons.Outlined.Timer, "In progress — ${elapsed?.let(Format::elapsed).orEmpty()}")
                c.durationMinutes != null -> InfoLine(Icons.Outlined.Schedule, Format.duration(c.durationMinutes))
            }
            if (c.notes.isNotBlank()) {
                Text(c.notes, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddBirds) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add birds")
                }
                if (c.inProgress) {
                    OutlinedButton(onClick = onFinish) {
                        Icon(Icons.Outlined.Flag, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Finish")
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
