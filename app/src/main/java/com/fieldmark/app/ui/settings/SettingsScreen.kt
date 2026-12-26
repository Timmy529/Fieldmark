@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.fieldmark.app.BuildConfig
import com.fieldmark.app.data.AutoBackup
import com.fieldmark.app.data.Backup
import com.fieldmark.app.data.EbirdImport
import com.fieldmark.app.data.TaxonomySeeder
import com.fieldmark.app.data.Updater
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.species.FieldGuides
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.util.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val app = app()
    val repo = app.repository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val showHawaii by repo.prefs.showHawaii.collectAsState()
    val onlineFeatures by repo.prefs.onlineFeatures.collectAsState()
    val onlinePermitted by app.online.permitted.collectAsState()
    val update by app.updater.state.collectAsState()
    val lifeListRule by repo.prefs.lifeListRule.collectAsState()
    val autoBackupUri by repo.prefs.autoBackupUri.collectAsState()
    val lastBackupAt by repo.prefs.lastBackupAt.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Backup.Parsed?>(null) }
    var pendingEbird by remember { mutableStateOf<EbirdImport.Preview?>(null) }

    /** Runs a file operation and reports its result (the block returns the message to show). */
    fun run(block: suspend () -> String?) {
        scope.launch {
            busy = true
            val message = try {
                block()
            } catch (e: Exception) {
                "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
            }
            busy = false
            message?.let { snackbar.showSnackbar(it) }
        }
    }

    suspend fun <T> write(uri: Uri, block: suspend (java.io.OutputStream) -> T): T = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri, "wt")?.use { block(it) } ?: error("Couldn't open the file for writing")
    }

    suspend fun <T> read(uri: Uri, block: suspend (java.io.InputStream) -> T): T = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { block(it) } ?: error("Couldn't open the file")
    }

    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) run {
            val s = write(uri) { Backup.export(repo, it) }
            "Backed up ${s.lists} lists (${s.observations} birds)"
        }
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) run {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            repo.prefs.setAutoBackupUri(uri.toString())
            when (val r = app.autoBackup.run(force = true)) {
                is AutoBackup.Result.Done -> "Automatic backups on. First backup saved."
                is AutoBackup.Result.Failed -> r.message
                else -> null
            }
        }
    }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            pendingRestore = read(uri) { Backup.read(repo, it) }
            null
        }
    }
    val pickEbird = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            pendingEbird = read(uri) { EbirdImport.read(repo, it) }
            null
        }
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) run { write(uri) { Backup.exportCsv(repo, it) }; "Spreadsheet saved" }
    }
    val exportEbird = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) run { write(uri) { Backup.exportEbird(repo, it) }; "eBird file saved" }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                title = { Text("Settings & backup") },
                actions = { if (busy) CircularProgressIndicator(Modifier.padding(end = 16.dp).size(24.dp)) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            SectionHeader("Online features")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = onlinePermitted) { repo.prefs.setOnlineFeatures(!onlineFeatures) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Wikipedia photos & nearby sightings", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            !onlinePermitted -> "Unavailable: this phone is blocking network access for Fieldmark. To use them, allow it in " +
                                "Android's settings for the app. Everything else works without it."
                            onlineFeatures -> "On: photos of birds throughout the app, and Explore looks up what's been seen near a spot. " +
                                "Photos you've already seen still show with no signal."
                            else -> "Off: Fieldmark works entirely offline, without photos. Explore uses its built-in state lists."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = onlineFeatures && onlinePermitted,
                    enabled = onlinePermitted,
                    onCheckedChange = { repo.prefs.setOnlineFeatures(it) },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Bird Index")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { repo.prefs.setShowHawaii(!showHawaii) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Include Hawaii-only birds", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "The ABA list covers Hawaii, but Sibley doesn't. Off keeps the index to mainland North America.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = showHawaii, onCheckedChange = { repo.prefs.setShowHawaii(it) })
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Life list")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { repo.prefs.setHeardOnlyCounts(!lifeListRule.heardOnlyCounts) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Count birds only heard", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (lifeListRule.heardOnlyCounts) {
                            "On: a bird you identified by sight or by ear adds the species to your life, year, state and county lists (ABA and eBird rules)."
                        } else {
                            "Off: only birds you saw count toward your life, year, state and county lists. Heard-only birds stay on " +
                                "your checklists and in your records. Entries with neither box ticked, like eBird imports, still count."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = lifeListRule.heardOnlyCounts, onCheckedChange = { repo.prefs.setHeardOnlyCounts(it) })
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Backup")
            ActionRow(
                Icons.Outlined.Backup, "Save a backup",
                "Every list, bird and custom entry in one small file. Save it to Drive, Downloads, or anywhere.",
            ) { saveBackup.launch("Fieldmark backup ${LocalDate.now()}.json") }
            val folderName = remember(autoBackupUri) {
                autoBackupUri.takeIf { it.isNotBlank() }?.let {
                    runCatching { DocumentFile.fromTreeUri(context, Uri.parse(it))?.name }.getOrNull() ?: "your folder"
                }
            }
            if (folderName == null) {
                ActionRow(
                    Icons.Outlined.FolderOpen, "Turn on automatic backups",
                    "Pick a folder; Fieldmark keeps “${AutoBackup.FILE_NAME}” there up to date each day and when you finish a list.",
                ) { pickFolder.launch(null) }
            } else {
                ActionRow(
                    Icons.Outlined.FolderOpen, "Automatic backups: on",
                    "Saving to “$folderName”" +
                        (if (lastBackupAt > 0) " · last backup ${Format.timestamp(lastBackupAt)}" else "") +
                        ". Tap to back up now.",
                ) {
                    run {
                        when (val r = app.autoBackup.run(force = true)) {
                            is AutoBackup.Result.Done -> "Backed up ${r.summary.lists} lists"
                            is AutoBackup.Result.Failed -> r.message
                            else -> null
                        }
                    }
                }
                Row(Modifier.padding(start = 56.dp)) {
                    TextButton(onClick = { pickFolder.launch(null) }) { Text("Change folder") }
                    TextButton(onClick = { repo.prefs.setAutoBackupUri("") }) { Text("Turn off") }
                }
            }
            ActionRow(
                Icons.Outlined.Restore, "Restore from a backup",
                "Add lists from a Fieldmark backup file, or replace everything with it",
            ) { pickBackup.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Import & export")
            ActionRow(
                Icons.Outlined.FileDownload, "Import your eBird data",
                "On ebird.org: My eBird → Download My Data. Open the .zip or .csv eBird emails you. " +
                    "Already-imported checklists are skipped.",
            ) { pickEbird.launch(arrayOf("text/csv", "text/comma-separated-values", "application/zip", "application/octet-stream", "text/plain")) }
            ActionRow(
                Icons.Outlined.TableChart, "Export a spreadsheet (CSV)",
                "One row per bird per list, for Excel or Google Sheets",
            ) { exportCsv.launch("Fieldmark observations ${LocalDate.now()}.csv") }
            ActionRow(
                Icons.Outlined.CloudUpload, "Export for eBird",
                "eBird Record Format, in case you ever want to submit some lists (ebird.org/import). Nothing is sent automatically.",
            ) { exportEbird.launch("Fieldmark for eBird ${LocalDate.now()}.csv") }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Fieldmark Desktop")
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Icon(Icons.Outlined.Computer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Text(
                    "Review your lists on a computer, attach your own photos and recordings, and explore maps and " +
                        "charts. Open “Fieldmark Desktop.html” in Chrome, Edge or Firefox and load a backup " +
                        "file from here. Photos and audio stay on the computer, so the phone app stays small.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Updates")
            UpdateRow(update, onlinePermitted, app.updater)
            ActionRow(
                Icons.Outlined.Public, "Releases on GitHub",
                "Opens in your browser, to see what's new or download the app yourself",
            ) { FieldGuides.open(context, RELEASES_URL) }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("Privacy")
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(16.dp))
                Text(
                    "Your lists are stored only on this phone, and Fieldmark never uploads them. The only copies made elsewhere are files you export yourself and, " +
                        "if you have it turned on, Android's own device backup to your private Google account.\n\n" +
                        "Fieldmark goes online only to download: photos from Wikipedia, sightings around a spot you pick in " +
                        "Explore (iNaturalist is sent that spot, rounded to about a kilometre), and updates from GitHub when " +
                        "you check for them. Turn online features off above and it makes no connections except when you " +
                        "check for updates.\n\n" +
                        "County and state are worked out on the phone from built-in maps, so they fill in with no " +
                        "signal. If a data connection is available, Android's location service may also suggest a " +
                        "nearby town name.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionHeader("About the data")
            Text(
                "Species list: ${TaxonomySeeder.SOURCE}, © American Birding Association, used here for personal " +
                    "record-keeping. Names follow the ABA list; older names (such as those in the Sibley Guide, 2nd ed.) " +
                    "still find the current species when you search.\n\n" +
                    "Species descriptions and “Did you know?” facts: Wikipedia, CC BY-SA 4.0.\n\n" +
                    "Photos: Wikipedia and Wikimedia Commons, under the license shown with each photo on its species page.\n\n" +
                    "Which birds occur in each state, and nearby sightings: iNaturalist research-grade observations.\n\n" +
                    "eBird and Macaulay Library species codes: Cornell Lab of Ornithology.\n\n" +
                    "County names and boundaries: U.S. Census Bureau. Province boundaries: Natural Earth.\n\n" +
                    "Fieldmark ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    pendingRestore?.let { parsed ->
        val birds = parsed.lists.sumOf { it.observations.size }
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore backup") },
            text = {
                Text(
                    "This backup has ${parsed.lists.size} lists ($birds birds).\n\n" +
                        "Add missing lists keeps everything already in the app and only adds lists it doesn't have.\n\n" +
                        "Replace everything deletes all lists and custom entries in the app first."
                )
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    TextButton(onClick = {
                        pendingRestore = null
                        run {
                            val r = repo.importLists(parsed.custom, parsed.lists, replace = false)
                            "Added ${r.added} lists" + if (r.skipped > 0) " (${r.skipped} were already here)" else ""
                        }
                    }) { Text("Add missing lists") }
                    TextButton(onClick = {
                        pendingRestore = null
                        run {
                            val r = repo.importLists(parsed.custom, parsed.lists, replace = true)
                            "Restored ${r.added} lists (${r.observations} birds)"
                        }
                    }) { Text("Replace everything", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { pendingRestore = null }) { Text("Cancel") }
                }
            },
        )
    }

    pendingEbird?.let { preview ->
        AlertDialog(
            onDismissRequest = { pendingEbird = null },
            title = { Text("Import from eBird") },
            text = {
                Text(
                    buildString {
                        append("${preview.newLists} new checklists")
                        if (preview.alreadyImported > 0) append(", ${preview.alreadyImported} already imported and skipped")
                        append(".")
                        if (preview.merges.isNotEmpty()) {
                            append("\n\n${preview.merges.size} match lists you already have (same day, same birds) and will be merged into them: ")
                            append(preview.merges.take(3).joinToString(", ") { Format.title(it.existing) + " " + Format.shortDate(it.existing.dateEpochDay) })
                            if (preview.merges.size > 3) append(", \u2026")
                            append(". Merging only fills in missing details and adds birds; nothing you entered is changed.")
                        }
                        if (preview.unmatchedNames.isNotEmpty()) {
                            append("\n\n${preview.unmatchedNames.size} names (slashes, hybrids, domestics…) will become custom entries: ")
                            append(preview.unmatchedNames.take(5).joinToString(", "))
                            if (preview.unmatchedNames.size > 5) append(", …")
                        }
                        append("\n\neBird doesn't record whether a bird was seen or heard, so those boxes are left unticked.")
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = preview.newLists > 0 || preview.merges.isNotEmpty(),
                    onClick = {
                        pendingEbird = null
                        run {
                            val (r, merged) = repo.importEbird(preview)
                            app.autoBackup.run(force = true)
                            "Imported ${r.added} checklists" + if (merged > 0) " and merged $merged into existing lists" else ""
                        }
                    },
                ) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { pendingEbird = null }) { Text("Cancel") } },
        )
    }
}

private const val RELEASES_URL = "https://github.com/Timmy529/Fieldmark/releases/latest"

/** One row that walks through an update: check, download, install. */
@Composable
private fun UpdateRow(state: Updater.State, permitted: Boolean, updater: Updater) {
    val current = "You have Fieldmark ${BuildConfig.VERSION_NAME}."
    val row: @Composable (String, String, (() -> Unit)?) -> Unit = { title, subtitle, onClick ->
        ActionRow(Icons.Outlined.SystemUpdate, title, subtitle, enabled = onClick != null, onClick = onClick ?: {})
    }
    if (!permitted) {
        row("Check for updates", "$current Unavailable because this phone is blocking network access for Fieldmark.", null)
        return
    }
    when (state) {
        Updater.State.Idle -> row("Check for updates", current, updater::check)
        Updater.State.Checking -> row("Checking for updates…", current, null)
        Updater.State.UpToDate -> row("Fieldmark is up to date", "$current Tap to check again.", updater::check)
        is Updater.State.Available -> row(
            "Update to Fieldmark ${state.release.version}",
            "$current Tap to download" + (if (state.release.size > 0) " (${(state.release.size + 524_288) / 1_048_576} MB)" else "") +
                ". Your lists are kept.",
        ) { updater.download(state.release) }
        is Updater.State.Downloading -> row(
            "Downloading Fieldmark ${state.release.version}…", state.percent?.let { "$it%" } ?: "Starting", null,
        )
        is Updater.State.Ready -> row(
            "Install Fieldmark ${state.release.version}",
            "Downloaded. Tap to install; the first time, Android asks you to allow installs from Fieldmark.",
        ) { updater.install(state) }
        is Updater.State.Failed -> row("Couldn't update", "${state.message} Tap to try again.") {
            state.release?.let(updater::download) ?: updater.check()
        }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, subtitle: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.6f)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
