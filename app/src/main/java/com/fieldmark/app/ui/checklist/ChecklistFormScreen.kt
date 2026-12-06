@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.checklist

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.ChecklistHeader
import com.fieldmark.app.data.Regions
import com.fieldmark.app.location.GpsFix
import com.fieldmark.app.location.LocationHelper
import com.fieldmark.app.ui.components.AutocompleteField
import com.fieldmark.app.ui.components.app
import com.fieldmark.app.ui.components.rememberNow
import com.fieldmark.app.ui.species.FieldGuides
import com.fieldmark.app.util.Format
import com.fieldmark.app.util.elapsedMillis
import com.fieldmark.app.util.nowMinuteOfDay
import com.fieldmark.app.util.todayEpochDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.roundToInt

class ChecklistFormViewModel(private val app: FieldmarkApplication, val checklistId: Long?) : ViewModel() {
    private val repo = app.repository

    var date by mutableStateOf<Long?>(todayEpochDay())
    var startMinute by mutableStateOf<Int?>(nowMinuteOfDay())
    var locationName by mutableStateOf("")
    var county by mutableStateOf("")
    var stateText by mutableStateOf(Regions.displayName(repo.prefs.lastState))
    var latitude by mutableStateOf<Double?>(null)
    var longitude by mutableStateOf<Double?>(null)
    var accuracyM by mutableStateOf<Float?>(null)
    var notes by mutableStateOf("")
    var liveTimer by mutableStateOf(true)
    var durationText by mutableStateOf("")
    var editingInProgress by mutableStateOf(false)
    var loaded by mutableStateOf(checklistId == null)

    var locating by mutableStateOf(false)
    var locationMessage by mutableStateOf<String?>(null)
    /** A caution about the county (near a county line, offshore...), shown highlighted. */
    var locationWarning by mutableStateOf<String?>(null)
    var nearbySpots by mutableStateOf<List<NearbySpot>>(emptyList())
    var usedLocations by mutableStateOf<List<String>>(emptyList())
    var usedCounties by mutableStateOf<List<String>>(emptyList())
    private var saving = false

    val inProgress = repo.inProgress.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            usedLocations = repo.usedLocations()
            if (checklistId != null) {
                repo.getChecklist(checklistId)?.let(::fill)
                loaded = true
            }
        }
    }

    private fun fill(c: Checklist) {
        date = c.dateEpochDay
        startMinute = c.startMinuteOfDay
        locationName = c.locationName
        county = c.county
        stateText = Regions.displayName(c.state)
        latitude = c.latitude
        longitude = c.longitude
        accuracyM = c.accuracyM
        notes = c.notes
        durationText = c.durationMinutes?.toString().orEmpty()
        editingInProgress = c.inProgress
    }

    val stateCode get() = Regions.normalize(stateText)

    fun countySuggestions(): List<String> =
        (usedCounties + app.counties.forState(stateCode)).distinctBy { it.lowercase() }

    fun refreshUsedCounties() {
        val code = stateCode
        viewModelScope.launch { usedCounties = if (code.isBlank()) emptyList() else repo.usedCounties(code) }
    }

    fun updateDate(epochDay: Long?) {
        date = epochDay
        if (checklistId == null) liveTimer = epochDay == todayEpochDay()
    }

    fun locate(context: Context, fresh: Boolean = false, onNeedPermission: () -> Unit) {
        if (locating) return
        viewModelScope.launch {
            locating = true
            locationMessage = null
            locationWarning = null
            when (val result = LocationHelper.locate(context, maxAgeMs = if (fresh) 5_000L else 60_000L)) {
                LocationHelper.Result.NoPermission -> onNeedPermission()
                LocationHelper.Result.LocationOff ->
                    locationMessage = "Location is turned off on this phone. Turn it on in quick settings, or type the place in."
                LocationHelper.Result.NoFix ->
                    locationMessage = "Couldn't get a position fix. Step out from under cover and try again, or type the place in."
                is LocationHelper.Result.Found -> applyFix(context, result.fix)
            }
            locating = false
        }
    }

    private suspend fun applyFix(context: Context, fix: GpsFix) {
        latitude = fix.latitude
        longitude = fix.longitude
        accuracyM = fix.accuracyM
        // County and state come from boundaries bundled with the app, so this works with no signal.
        val match = withContext(Dispatchers.Default) { app.regionLocator.locate(fix.latitude, fix.longitude) }
        if (match == null) {
            locationWarning = "These coordinates are outside the US and Canada boundaries Fieldmark knows, so fill in the county and state yourself."
        } else {
            stateText = Regions.displayName(match.state)
            county = match.county
            val accuracy = fix.accuracyM ?: 0f
            locationWarning = when {
                match.nearestOnly && match.county.isNotBlank() ->
                    "You look to be offshore or right on the edge of the map. Filled in the nearest county (${Format.countyLabel(match.county, match.state)}); change it if that's wrong."
                match.nearestOnly ->
                    "You look to be offshore. Filled in the nearest province; change it if that's wrong."
                match.nearbyCounty != null ->
                    "You're about ${distanceLabel(match.edgeDistanceM)} from the ${Format.countyLabel(match.nearbyCounty, match.state)} line" +
                        (if (accuracy > match.edgeDistanceM) ", closer than your GPS accuracy" else "") +
                        ". Double-check which side you're birding."
                accuracy > 1_000f ->
                    "Only an approximate position (\u00b1${distanceLabel(accuracy.toDouble())}). Allow precise location for Fieldmark in Android settings for a reliable county."
                else -> null
            }
        }
        refreshUsedCounties()

        nearbySpots = nearbySpots(fix)
        if (locationName.isBlank()) {
            val closest = nearbySpots.firstOrNull()?.takeIf { it.distanceM <= 150 }
            if (closest != null) {
                locationName = closest.name
            } else {
                // Optional nicety: needs Google's geocoder and a data connection, so it's fine if it fails.
                LocationHelper.townName(context, fix.latitude, fix.longitude)?.let { town ->
                    if (locationName.isBlank()) locationName = town
                }
            }
        }
    }

    /** Places you've birded before within about a kilometre, nearest first. */
    private suspend fun nearbySpots(fix: GpsFix): List<NearbySpot> {
        val lists = repo.checklistsWithCoordinates()
        return withContext(Dispatchers.Default) {
            lists.filter { it.id != checklistId && it.locationName.isNotBlank() && it.latitude != null && it.longitude != null }
                .map { c ->
                    NearbySpot(c.locationName.trim(), LocationHelper.distanceM(fix.latitude, fix.longitude, c.latitude!!, c.longitude!!))
                }
                .groupBy { it.name.lowercase() }
                .map { (_, spots) -> spots.minBy { it.distanceM } }
                .filter { it.distanceM <= 1_000 }
                .sortedBy { it.distanceM }
                .take(4)
        }
    }

    fun clearCoordinates() {
        latitude = null
        longitude = null
        accuracyM = null
        locationWarning = null
        locationMessage = null
        nearbySpots = emptyList()
    }

    fun save(onDone: (Long) -> Unit) {
        if (saving) return
        saving = true
        val header = ChecklistHeader(
            dateEpochDay = date,
            startMinuteOfDay = startMinute,
            locationName = locationName,
            county = county,
            state = stateText,
            latitude = latitude,
            longitude = longitude,
            notes = notes,
            accuracyM = accuracyM,
        )
        viewModelScope.launch {
            val id = if (checklistId == null) {
                repo.startChecklist(header, liveTimer)
            } else {
                repo.updateHeader(checklistId, header, durationText.trim().toIntOrNull())
                checklistId
            }
            onDone(id)
            saving = false
        }
    }
}

@Composable
fun ChecklistFormScreen(
    checklistId: Long?,
    onBack: (() -> Unit)?,
    onStarted: (Long) -> Unit,
    onResume: (Long) -> Unit,
) {
    val app = app()
    val vm: ChecklistFormViewModel = viewModel { ChecklistFormViewModel(app, checklistId) }
    val context = LocalContext.current
    val inProgress by vm.inProgress.collectAsState()
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { it }) vm.locate(context) {}
        else vm.locationMessage = "Location permission denied — you can still type the place in."
    }
    val requestLocation = { vm.locate(context) { permissionLauncher.launch(LocationHelper.permissions) } }
    val refreshLocation = { vm.locate(context, fresh = true) { permissionLauncher.launch(LocationHelper.permissions) } }

    // Like eBird: when starting a list and location is already allowed, fill in the place automatically.
    LaunchedEffect(Unit) {
        if (checklistId == null && LocationHelper.hasPermission(context) && vm.county.isBlank()) {
            vm.locate(context) {}
        }
    }
    LaunchedEffect(vm.stateText) { vm.refreshUsedCounties() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (checklistId == null) "New List" else "Edit list details") },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Button(
                    onClick = { vm.save(onStarted) },
                    enabled = vm.loaded,
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(52.dp),
                ) {
                    Text(if (checklistId == null) "Start list & add birds" else "Save changes")
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (checklistId == null) {
                inProgress.firstOrNull()?.let { active -> ResumeCard(active, onResume = { onResume(active.id) }) }
                Text(
                    "Every field is optional — fill in what you know.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PickerField(
                    label = "Date",
                    value = vm.date?.let { Format.shortDate(it) } ?: "",
                    onClick = { showDatePicker = true },
                    onClear = { vm.updateDate(null) },
                    modifier = Modifier.weight(1.1f),
                )
                PickerField(
                    label = "Start time",
                    value = Format.time(vm.startMinute),
                    onClick = { showTimePicker = true },
                    onClear = { vm.startMinute = null },
                    modifier = Modifier.weight(1f),
                )
            }

            LocationSection(vm, onLocate = requestLocation, onRefresh = refreshLocation)

            AutocompleteField(
                label = "Location name",
                value = vm.locationName,
                onValueChange = { vm.locationName = it },
                suggestions = vm.usedLocations,
                leadingIcon = Icons.Outlined.Place,
                placeholder = "e.g., Riverside Park trail",
            )
            val otherSpots = vm.nearbySpots.filter { !it.name.equals(vm.locationName.trim(), ignoreCase = true) }
            if (otherSpots.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "Spots you've birded near here",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        otherSpots.forEach { spot ->
                            SuggestionChip(
                                onClick = { vm.locationName = spot.name },
                                label = {
                                    Text(
                                        "${spot.name} \u00b7 ${distanceLabel(spot.distanceM)}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            AutocompleteField(
                label = "State / province",
                value = vm.stateText,
                onValueChange = { vm.stateText = it },
                suggestions = Regions.all.map { it.name },
                leadingIcon = Icons.Outlined.Map,
            )
            AutocompleteField(
                label = "County",
                value = vm.county,
                onValueChange = { vm.county = it },
                suggestions = vm.countySuggestions(),
                placeholder = if (vm.stateCode == "LA") "Parish" else "e.g., Travis",
            )

            OutlinedTextField(
                value = vm.notes,
                onValueChange = { vm.notes = it },
                label = { Text("Notes (weather, habitat, companions…)") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            if (checklistId == null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Live timer", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (vm.liveTimer) "Tracks how long you're out. Tap Finish when you're done."
                                else "Off — for lists you're entering after the fact.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = vm.liveTimer, onCheckedChange = { vm.liveTimer = it })
                    }
                }
            } else if (!vm.editingInProgress) {
                OutlinedTextField(
                    value = vm.durationText,
                    onValueChange = { v -> vm.durationText = v.filter(Char::isDigit).take(4) },
                    label = { Text("Time spent (minutes)") },
                    leadingIcon = { Icon(Icons.Outlined.Timer, contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showDatePicker) {
        val initial = (vm.date ?: todayEpochDay()) * 86_400_000L
        val state = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        vm.updateDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay())
                    }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.updateDate(LocalDate.now().toEpochDay())
                    showDatePicker = false
                }) { Text("Today") }
            },
        ) { DatePicker(state = state) }
    }

    if (showTimePicker) {
        val m = vm.startMinute ?: nowMinuteOfDay()
        val state = rememberTimePickerState(initialHour = m / 60, initialMinute = m % 60)
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Start time") },
            text = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state = state) } },
            confirmButton = {
                TextButton(onClick = {
                    vm.startMinute = state.hour * 60 + state.minute
                    showTimePicker = false
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.startMinute = nowMinuteOfDay()
                    showTimePicker = false
                }) { Text("Now") }
            },
        )
    }
}

data class NearbySpot(val name: String, val distanceM: Double)

fun distanceLabel(m: Double): String = when {
    m < 1_000 -> "${((m / 10).roundToInt() * 10).coerceAtLeast(5)} m"
    m < 10_000 -> "%.1f km".format(m / 1_000)
    else -> "${(m / 1_000).roundToInt()} km"
}

/** "Use my location" plus the coordinates it found, so they're visible and can be checked on a map. */
@Composable
private fun LocationSection(vm: ChecklistFormViewModel, onLocate: () -> Unit, onRefresh: () -> Unit) {
    val context = LocalContext.current
    val lat = vm.latitude
    val lon = vm.longitude
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (lat != null && lon != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Row(
                    Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.MyLocation, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("%.5f, %.5f".format(lat, lon), style = MaterialTheme.typography.titleSmall)
                        Text(
                            vm.accuracyM?.let { "GPS accuracy \u00b1${distanceLabel(it.toDouble())}" } ?: "Saved with this list",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { openMap(context, lat, lon, vm.locationName) }) {
                        Icon(Icons.Outlined.Map, "Show on map")
                    }
                    IconButton(onClick = onRefresh, enabled = !vm.locating) {
                        if (vm.locating) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.Refresh, "Update location")
                        }
                    }
                    IconButton(onClick = vm::clearCoordinates) { Icon(Icons.Filled.Close, "Remove coordinates") }
                }
            }
        } else {
            OutlinedButton(onClick = onLocate, enabled = !vm.locating) {
                if (vm.locating) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(if (vm.locating) "Finding you\u2026" else "Use my current location")
            }
        }
        vm.locationWarning?.let {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.tertiary,
                )
                Spacer(Modifier.width(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            }
        }
        vm.locationMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Opens a point in the phone's maps app, or OpenStreetMap if there isn't one. */
fun openMap(context: Context, lat: Double, lon: Double, label: String) {
    val name = label.ifBlank { "Checklist location" }
    val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(" + Uri.encode(name) + ")")
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        FieldGuides.open(context, "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=15/$lat/$lon")
    }
}

@Composable
private fun PickerField(
    label: String,
    value: String,
    onClick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = if (value.isNotEmpty()) {
                { IconButton(onClick = onClear) { Icon(Icons.Filled.Close, "Clear $label") } }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // Transparent overlay so a tap anywhere (except the clear button) opens the picker.
        Box(
            Modifier
                .matchParentSize()
                .padding(end = if (value.isNotEmpty()) 48.dp else 0.dp)
                .clickable(onClick = onClick)
        )
    }
}

@Composable
private fun ResumeCard(active: Checklist, onResume: () -> Unit) {
    val now by rememberNow()
    Card(
        onClick = onResume,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Timer, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("List in progress", style = MaterialTheme.typography.titleSmall)
                Text(
                    Format.title(active),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(active.elapsedMillis(now)?.let(Format::elapsed).orEmpty(), style = MaterialTheme.typography.titleMedium)
                Text("Resume", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
