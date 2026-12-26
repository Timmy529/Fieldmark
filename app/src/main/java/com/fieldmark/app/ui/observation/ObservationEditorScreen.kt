@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.observation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonomySplits
import com.fieldmark.app.ui.components.BirdThumb
import com.fieldmark.app.ui.components.ConfirmDialog
import com.fieldmark.app.ui.components.LocalPhotosOn
import com.fieldmark.app.ui.components.TaxonBadges
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.species.FieldGuideSheet
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ObservationEditorViewModel(app: FieldmarkApplication, val checklistId: Long, val taxonId: String) : ViewModel() {
    private val repo = app.repository
    val taxon = repo.taxon(taxonId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var existingId by mutableStateOf<Long?>(null)
    var countText by mutableStateOf("1")
    var uncounted by mutableStateOf(false)
    var seen by mutableStateOf(true)
    var heard by mutableStateOf(false)
    var description by mutableStateOf("")
    var loaded by mutableStateOf(false)
    /** For a slash entry like "Prairie/Saltmarsh Willet": the species it can be changed to. */
    var choices by mutableStateOf<List<Taxon>>(emptyList())

    init {
        viewModelScope.launch {
            choices = TaxonomySplits.choicesFor(taxonId).mapNotNull { repo.getTaxon(it) }
            repo.findObservation(checklistId, taxonId)?.let { o ->
                existingId = o.id
                countText = o.count?.toString() ?: ""
                uncounted = o.count == null
                seen = o.seen
                heard = o.heard
                description = o.description
            }
            loaded = true
        }
    }

    fun step(delta: Int) {
        uncounted = false
        countText = ((countText.toIntOrNull() ?: 0) + delta).coerceAtLeast(1).toString()
    }

    fun save(onDone: () -> Unit) = viewModelScope.launch {
        val count = if (uncounted) null else (countText.toIntOrNull() ?: 1).coerceAtLeast(1)
        repo.saveObservation(checklistId, taxonId, count, seen, heard, description)
        onDone()
    }

    /** Saves the edits, then moves the record to [to]. */
    fun changeTo(to: Taxon, onDone: () -> Unit) = viewModelScope.launch {
        val count = if (uncounted) null else (countText.toIntOrNull() ?: 1).coerceAtLeast(1)
        repo.saveObservation(checklistId, taxonId, count, seen, heard, description)
        repo.changeSpecies(checklistId, taxonId, to.id)
        onDone()
    }

    fun delete(onDone: () -> Unit) = viewModelScope.launch {
        existingId?.let { repo.deleteObservation(it) }
        onDone()
    }
}

@Composable
fun ObservationEditorScreen(
    checklistId: Long,
    taxonId: String,
    onDone: () -> Unit,
    onOpenSpecies: () -> Unit,
) {
    val app = app()
    val vm: ObservationEditorViewModel = viewModel { ObservationEditorViewModel(app, checklistId, taxonId) }
    val taxon by vm.taxon.collectAsState()
    var showGuide by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.Filled.Close, "Cancel") } },
                title = { Text(if (vm.existingId == null) "Add bird" else "Edit entry") },
                actions = {
                    if (vm.existingId != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Outlined.Delete, "Remove from list")
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = { vm.save(onDone) },
                    enabled = vm.loaded && taxon != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(52.dp),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (vm.existingId == null) "Add to list" else "Save")
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            taxon?.let { t ->
                SpeciesHeader(t, onGuide = { showGuide = true }, onRecords = onOpenSpecies)
            }

            if (vm.existingId != null && vm.choices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Which one was it?", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "This species was split in 2026. If you know which one you had, pick it so it counts on your lists.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        vm.choices.forEach { c ->
                            OutlinedButton(onClick = { vm.changeTo(c, onDone) }, modifier = Modifier.weight(1f)) {
                                Text(c.commonName, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("How many?", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = { vm.step(-1) }, enabled = !vm.uncounted) {
                        Icon(Icons.Filled.Remove, "One fewer")
                    }
                    OutlinedTextField(
                        value = if (vm.uncounted) "X" else vm.countText,
                        onValueChange = { v -> vm.countText = v.filter(Char::isDigit).take(6) },
                        enabled = !vm.uncounted,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .width(120.dp)
                            .padding(horizontal = 12.dp),
                    )
                    FilledTonalIconButton(onClick = { vm.step(1) }) { Icon(Icons.Filled.Add, "One more") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = vm.uncounted, onCheckedChange = { vm.uncounted = it })
                    Text(
                        "Present, didn't count (shows as X)",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("How did you identify it?", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilterChip(
                        selected = vm.seen,
                        onClick = { vm.seen = !vm.seen },
                        label = { Text("By sight") },
                        leadingIcon = {
                            Icon(
                                if (vm.seen) Icons.Filled.Check else Icons.Outlined.Visibility, null,
                                Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                    )
                    FilterChip(
                        selected = vm.heard,
                        onClick = { vm.heard = !vm.heard },
                        label = { Text("By ear") },
                        leadingIcon = {
                            Icon(
                                if (vm.heard) Icons.Filled.Check else Icons.Outlined.Hearing, null,
                                Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                    )
                }
                if (!vm.seen && !vm.heard) {
                    Text(
                        "Tip: pick at least one so your sight/ear stats stay accurate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = vm.description,
                onValueChange = { vm.description = it },
                label = { Text("ID description") },
                placeholder = { Text("Field marks, song or call, behavior, habitat…") },
                minLines = 4,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    if (showGuide) {
        taxon?.let { FieldGuideSheet(it, onDismiss = { showGuide = false }) }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Remove from list?",
            text = "This deletes this ${taxon?.commonName ?: "bird"} entry from the list.",
            confirmLabel = "Remove",
            onConfirm = { vm.delete(onDone) },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun SpeciesHeader(t: Taxon, onGuide: () -> Unit, onRecords: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (LocalPhotosOn.current) {
                BirdThumb(t.id, size = 72.dp)
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t.commonName, style = MaterialTheme.typography.headlineSmall)
                if (t.scientificName.isNotBlank() && t.scientificName != t.commonName) {
                    Text(
                        t.scientificName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (t.familyCommon.isNotBlank()) {
                Text(
                    t.familyCommon,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
            }
            TaxonBadges(t)
        }
        if (t.note.isNotBlank()) {
            Text(t.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onGuide) {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Field guide")
            }
            OutlinedButton(onClick = onRecords) {
                Icon(Icons.Outlined.Insights, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Your records")
            }
        }
    }
}
