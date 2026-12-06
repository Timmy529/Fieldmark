@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.species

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.ui.components.ConfirmDialog
import com.fieldmark.app.ui.components.app
import kotlinx.coroutines.launch

class CustomTaxonViewModel(app: FieldmarkApplication, private val taxonId: String?, initialName: String) : ViewModel() {
    private val repo = app.repository
    var name by mutableStateOf(initialName)
    var scientific by mutableStateOf("")
    var note by mutableStateOf("")
    var countsAsSpecies by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    val isNew = taxonId == null

    init {
        // A lowercase single word like "spizella" is probably a genus: offer it as the scientific name.
        if (taxonId == null && initialName.isNotBlank() && !initialName.contains(' ') && initialName.length > 3) {
            scientific = initialName.replaceFirstChar { it.uppercase() } + " sp."
            name = initialName.replaceFirstChar { it.uppercase() } + " sp."
        }
        if (taxonId != null) {
            viewModelScope.launch {
                repo.getTaxon(taxonId)?.let { t ->
                    name = t.commonName
                    scientific = t.scientificName
                    note = t.note
                    countsAsSpecies = t.countsAsSpecies
                }
            }
        }
    }

    fun save(onSaved: (String) -> Unit) = viewModelScope.launch {
        if (name.isBlank()) {
            message = "Give it a name first."
            return@launch
        }
        onSaved(repo.saveCustomTaxon(taxonId, name, scientific, note, countsAsSpecies))
    }

    fun delete(onDeleted: () -> Unit) = viewModelScope.launch {
        val id = taxonId ?: return@launch
        val used = repo.customTaxonUsage(id)
        if (used > 0) {
            message = "It's on $used list(s). Remove it from those lists first."
            return@launch
        }
        repo.deleteCustomTaxon(id)
        onDeleted()
    }
}

@Composable
fun CustomTaxonScreen(
    taxonId: String?,
    initialName: String,
    onBack: () -> Unit,
    onSaved: (String) -> Unit,
    onDeleted: () -> Unit,
) {
    val app = app()
    val vm: CustomTaxonViewModel = viewModel { CustomTaxonViewModel(app, taxonId, initialName) }
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.Close, "Cancel") } },
                title = { Text(if (vm.isNew) "New custom entry" else "Edit custom entry") },
                actions = {
                    if (!vm.isNew) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete entry") }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = { vm.save(onSaved) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(52.dp),
                ) { Text(if (vm.isNew) "Create" else "Save") }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                "Use this for anything not in the index: a bird you could only narrow to a genus " +
                    "(“Spizella sp.”), a hybrid, a subspecies or form you track separately " +
                    "(“Myrtle Warbler”), or an escaped cage bird.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = vm.name,
                onValueChange = { vm.name = it; vm.message = null },
                label = { Text("Name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.scientific,
                onValueChange = { vm.scientific = it },
                label = { Text("Scientific name or genus (optional)") },
                placeholder = { Text("e.g., Empidonax sp.") },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.note,
                onValueChange = { vm.note = it },
                label = { Text("Notes (optional)") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Count as a species", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Turn on for a full species missing from the list. Leave off for unidentified birds, " +
                            "hybrids, and forms, so they don't inflate your species totals.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = vm.countsAsSpecies, onCheckedChange = { vm.countsAsSpecies = it })
            }
            vm.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete “${vm.name}”?",
            text = "This removes the custom entry from your index.",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(onDeleted) },
            onDismiss = { confirmDelete = false },
        )
    }
}
