package com.fieldmark.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.fieldmark.app.FieldmarkApplication
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.domain.BirdSort
import kotlinx.coroutines.delay

@Composable
fun app(): FieldmarkApplication = LocalContext.current.applicationContext as FieldmarkApplication

/** Current wall-clock time, refreshed on each whole second for live timers. */
@Composable
fun rememberNow(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(1000 - System.currentTimeMillis() % 1000)
        value = System.currentTimeMillis()
    }
}

@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Filled.Close, contentDescription = "Clear search")
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
    )
}

/** A text field that suggests matching values as you type but accepts anything. */
@Composable
fun AutocompleteField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    suggestions: List<String>,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    placeholder: String? = null,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Words,
) {
    var focused by remember { mutableStateOf(false) }
    var dismissedFor by remember { mutableStateOf<String?>(null) }
    val matches = remember(value, suggestions) {
        val q = value.trim().lowercase()
        if (q.isEmpty()) suggestions.take(8)
        else suggestions.filter { it.lowercase().startsWith(q) && !it.equals(value.trim(), ignoreCase = true) }
            .plus(suggestions.filter { it.lowercase().contains(q) && !it.lowercase().startsWith(q) })
            .take(8)
    }
    Box(modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(it); dismissedFor = null },
            label = { Text(label) },
            placeholder = placeholder?.let { { Text(it) } },
            leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = capitalization, imeAction = ImeAction.Next),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused },
        )
        DropdownMenu(
            expanded = focused && matches.isNotEmpty() && dismissedFor != value && value.isNotEmpty(),
            onDismissRequest = { dismissedFor = value },
            properties = PopupProperties(focusable = false),
            modifier = Modifier.heightIn(max = 280.dp),
        ) {
            matches.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s) },
                    onClick = { onValueChange(s); dismissedFor = s },
                )
            }
        }
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Badge(text: String, container: Color, content: Color) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(6.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
            maxLines = 1,
        )
    }
}

fun rarityLabel(code: Int?): String? = when (code) {
    3 -> "Rare"
    4 -> "Casual"
    5 -> "Accidental"
    6 -> "Extinct"
    else -> null
}

fun rarityDescription(code: Int?): String = when (code) {
    1 -> "ABA code 1 — regular, widespread"
    2 -> "ABA code 2 — regular, but local or hard to find"
    3 -> "ABA code 3 — rare, but found annually"
    4 -> "ABA code 4 — casual, recorded a handful of times"
    5 -> "ABA code 5 — accidental, very few records"
    6 -> "ABA code 6 — extinct, extirpated, or former exotic population"
    else -> ""
}

@Composable
fun TaxonBadges(taxon: Taxon) {
    val cs = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        when (taxon.kind) {
            TaxonKind.GENUS, TaxonKind.GROUP -> Badge("sp.", cs.secondaryContainer, cs.onSecondaryContainer)
            TaxonKind.CUSTOM -> Badge("Custom", cs.tertiaryContainer, cs.onTertiaryContainer)
            TaxonKind.PROVISIONAL -> Badge("Exotic", cs.surfaceVariant, cs.onSurfaceVariant)
            TaxonKind.SPECIES -> Unit
        }
        rarityLabel(taxon.abaCode)?.let {
            if (taxon.abaCode == 6) Badge(it, cs.surfaceVariant, cs.onSurfaceVariant)
            else Badge(it, cs.tertiaryContainer, cs.onTertiaryContainer)
        }
        if (taxon.hawaiiOnly) Badge("Hawaii", cs.surfaceVariant, cs.onSurfaceVariant)
    }
}

/** A personal note on a species row: a "first" to celebrate, or a heads-up. */
data class Flag(val text: String, val celebrate: Boolean)

@Composable
fun FlagBadge(flag: Flag) {
    val cs = MaterialTheme.colorScheme
    if (flag.celebrate) Badge(flag.text, cs.primary, cs.onPrimary)
    else Badge(flag.text, cs.errorContainer, cs.onErrorContainer)
}

/** Shows the current order of a list of birds and opens a menu to change it. */
@Composable
fun BirdSortButton(sort: BirdSort, onSort: (BirdSort) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        TextButton(onClick = { open = true }) {
            Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "Sort by", modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(sort.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            BirdSort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(s.label) },
                    leadingIcon = { if (s == sort) Icon(Icons.Filled.Check, contentDescription = "Current order") },
                    onClick = { onSort(s); open = false },
                )
            }
        }
    }
}

/** A species row: photo (when they're on), common and scientific name, badges, and an optional trailing slot. */
@Composable
fun TaxonRow(
    taxon: Taxon,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** Extra badge after the name, e.g. "Lifer" or "Unusual in TX". */
    flag: Flag? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (LocalPhotosOn.current) {
            BirdThumb(taxon.id)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    taxon.commonName,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                TaxonBadges(taxon)
                if (flag != null) {
                    Spacer(Modifier.width(4.dp))
                    FlagBadge(flag)
                }
            }
            val sci = taxon.scientificName.takeIf { it.isNotBlank() && it != taxon.commonName }
            if (sci != null) {
                Text(
                    sci,
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (supporting != null) {
                Text(
                    supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun SeenHeardIcons(seen: Boolean, heard: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (seen) {
            Icon(
                Icons.Outlined.Visibility, contentDescription = "Seen",
                modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (heard) {
            Icon(
                Icons.Outlined.Hearing, contentDescription = "Heard",
                modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Count bubble shown next to a species already on a list. */
@Composable
fun CountPill(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .heightIn(min = 28.dp)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(vertical = 4.dp),
        )
    }
}

@Composable
fun StatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

/** A single horizontal bar (one series, so no legend): label on top, bar + value beneath. */
@Composable
fun BarRow(
    label: String,
    value: Float,
    max: Float,
    valueText: String,
    onClick: () -> Unit,
    sublabel: String? = null,
    /** Shows this bird's photo beside the bar. */
    taxonId: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (taxonId != null && LocalPhotosOn.current) {
            BirdThumb(taxonId, size = 40.dp)
            Spacer(Modifier.width(12.dp))
        }
        BarContent(label, value, max, valueText, sublabel, Modifier.weight(1f))
    }
}

@Composable
private fun BarContent(
    label: String,
    value: Float,
    max: Float,
    valueText: String,
    sublabel: String?,
    modifier: Modifier,
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                label, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (sublabel != null) {
                Text(sublabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(10.dp)) {
                val fraction = if (max <= 0f) 0f else (value / max).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .fillMaxWidth(fraction.coerceAtLeast(0.01f))
                        .height(10.dp)
                        .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Text(
                valueText,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 8.dp).width(64.dp),
                maxLines = 1,
            )
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
