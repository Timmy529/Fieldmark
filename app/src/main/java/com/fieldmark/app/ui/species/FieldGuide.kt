@file:OptIn(ExperimentalMaterial3Api::class)

package com.fieldmark.app.ui.species

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.data.TaxonKind
import com.fieldmark.app.data.WikiEntry
import com.fieldmark.app.ui.components.BirdHero
import com.fieldmark.app.ui.components.SectionHeader
import com.fieldmark.app.ui.components.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Outbound field-guide links. Sounds and more photos stay in Merlin, the Macaulay Library and the
 * other guides; Fieldmark just opens the right page so the app stays small.
 */
object FieldGuides {
    const val SIBLEY_PACKAGE = "com.mydigitalearth.sibleybirds"
    const val MERLIN_PACKAGE = "com.labs.merlinbirdid.app"

    data class Link(val title: String, val subtitle: String, val icon: ImageVector, val url: String)

    private fun webName(name: String) = name.replace("'", "").replace("’", "")

    fun links(t: Taxon): List<Link> {
        val sci = t.scientificName.trim()
        val isRealSpecies = t.kind == TaxonKind.SPECIES || t.kind == TaxonKind.PROVISIONAL
        val code = t.ebirdCode
        return buildList {
            if (code.isNotBlank()) {
                add(
                    Link(
                        "Macaulay Library photos", "Cornell Lab's top-rated photos", Icons.Outlined.PhotoLibrary,
                        "https://search.macaulaylibrary.org/catalog?taxonCode=$code&mediaType=photo&sort=rating_rank_desc",
                    )
                )
                add(
                    Link(
                        "Macaulay Library sounds", "Cornell Lab's top-rated songs and calls", Icons.Outlined.GraphicEq,
                        "https://search.macaulaylibrary.org/catalog?taxonCode=$code&mediaType=audio&sort=rating_rank_desc",
                    )
                )
                add(Link("eBird species page", "Range map, abundance, and recent sightings", Icons.Outlined.Public, "https://ebird.org/species/$code"))
            }
            if (isRealSpecies) {
                add(
                    Link(
                        "All About Birds", "Cornell Lab ID guide", Icons.Outlined.TravelExplore,
                        "https://www.allaboutbirds.org/guide/" + Uri.encode(webName(t.commonName).replace(' ', '_'), "_-"),
                    )
                )
                add(
                    Link(
                        "Audubon Field Guide", "Range maps and ID notes", Icons.AutoMirrored.Outlined.MenuBook,
                        "https://www.audubon.org/field-guide/bird/" + Uri.encode(webName(t.commonName).lowercase().replace(' ', '-'), "-"),
                    )
                )
            }
            if (isRealSpecies || t.kind == TaxonKind.GENUS) {
                val query = sci.removeSuffix(" sp.").trim()
                add(Link("Xeno-canto", "Recordings of songs and calls", Icons.Outlined.GraphicEq, "https://xeno-canto.org/explore?query=" + Uri.encode(query)))
                t.inatId?.let { add(Link("iNaturalist", "Photos and observations", Icons.Outlined.PhotoLibrary, "https://www.inaturalist.org/taxa/$it")) }
                val wiki = t.wikiTitle.ifBlank { query }
                add(Link("Wikipedia", "Full article", Icons.Outlined.Public, "https://en.wikipedia.org/wiki/" + Uri.encode(wiki.replace(' ', '_'), "_()")))
            }
        }
    }

    fun isInstalled(context: Context, packageName: String) =
        context.packageManager.getLaunchIntentForPackage(packageName) != null

    /**
     * Sibley Birds 2nd Edition covers the US and Canada (not Hawaii) and only identified species,
     * so the button is hidden for "sp." entries, custom entries and Hawaii-only birds.
     */
    fun inSibley(t: Taxon) =
        (t.kind == TaxonKind.SPECIES || t.kind == TaxonKind.PROVISIONAL) && !t.hawaiiOnly

    /**
     * Opens Sibley or Merlin. Neither app accepts a species link, so the name is copied for
     * pasting into its search; if the app isn't installed, its Play Store page opens instead.
     */
    fun openApp(context: Context, packageName: String, appName: String, t: Taxon) {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("Bird name", t.commonName))
            // Sibley's 2014 edition predates some renames (Gray Jay -> Canada Jay), so offer an older name.
            val older = t.aliasList.firstOrNull { alias -> !Regex("^[A-Z][a-z]+ [a-z]+$").matches(alias) }
                ?.let { ". Not found? Try “$it”" }.orEmpty()
            Toast.makeText(
                context,
                "\u201c${t.commonName}\u201d copied \u2014 paste it into $appName's search$older",
                Toast.LENGTH_LONG,
            ).show()
            context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
            try {
                context.startActivity(market)
            } catch (_: ActivityNotFoundException) {
                open(context, "https://play.google.com/store/apps/details?id=$packageName")
            }
        }
    }

    /** Opens a web page in the phone's browser. */
    fun open(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No browser found to open the link", Toast.LENGTH_SHORT).show()
        }
    }
}

/** The bundled Wikipedia text for a species, or null (loaded off the main thread). */
@Composable
fun rememberWiki(taxon: Taxon): WikiEntry? {
    val app = app()
    val wiki by produceState<WikiEntry?>(null, taxon.id) {
        value = withContext(Dispatchers.IO) { runCatching { app.guideData.wiki(taxon.id) }.getOrNull() }
    }
    return wiki
}

/** Wikipedia summary, key sections (expandable) and "Did you know?". */
@Composable
fun GuideTextSection(wiki: WikiEntry, compact: Boolean = false) {
    val context = LocalContext.current
    var expanded by rememberSaveable(wiki.title) { mutableIntStateOf(-1) }
    Column(Modifier.animateContentSize()) {
        Text(
            wiki.about,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            maxLines = if (compact) 6 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
        )
        val sections = if (compact) wiki.sections.filter { it.first == "Identification" || it.first == "Voice" } else wiki.sections
        sections.forEachIndexed { i, (heading, body) ->
            val open = expanded == i
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = if (open) -1 else i }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(heading, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text(if (open) "Less" else "More", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (open) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (wiki.facts.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lightbulb, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Did you know?", style = MaterialTheme.typography.titleSmall)
                    }
                    (if (compact) wiki.facts.take(1) else wiki.facts).forEach {
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        Text(
            "Text from Wikipedia (\u201c${wiki.title}\u201d), CC BY-SA 4.0",
            style = MaterialTheme.typography.labelSmall,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clickable { FieldGuides.open(context, wiki.url) }
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun FieldGuideLinks(t: Taxon, modifier: Modifier = Modifier, showSibley: Boolean = true) {
    val context = LocalContext.current
    val sibleyInstalled = FieldGuides.isInstalled(context, FieldGuides.SIBLEY_PACKAGE)
    Column(modifier) {
        if (showSibley && FieldGuides.inSibley(t)) {
            GuideRow(
                icon = Icons.AutoMirrored.Outlined.MenuBook,
                title = if (sibleyInstalled) "Open in Sibley Birds" else "Get Sibley Birds 2nd Edition",
                subtitle = if (sibleyInstalled) "Copies the name so you can paste it into Sibley's search"
                else "Sibley's app isn't installed \u2014 opens its Google Play page",
                onClick = { FieldGuides.openApp(context, FieldGuides.SIBLEY_PACKAGE, "Sibley", t) },
            )
        }
        FieldGuides.links(t).forEach { link ->
            GuideRow(link.icon, link.title, link.subtitle) { FieldGuides.open(context, link.url) }
        }
    }
}

/** Big "Sibley ID" button (plus Merlin when installed) for the top of a species page. */
@Composable
fun SibleyButtons(t: Taxon, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sibley = FieldGuides.inSibley(t)
    val merlin = FieldGuides.isInstalled(context, FieldGuides.MERLIN_PACKAGE) && t.kind != TaxonKind.CUSTOM
    if (!sibley && !merlin) return
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sibley) {
            FilledTonalButton(
                onClick = { FieldGuides.openApp(context, FieldGuides.SIBLEY_PACKAGE, "Sibley", t) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Sibley ID")
            }
        }
        if (merlin) {
            OutlinedButton(
                onClick = { FieldGuides.openApp(context, FieldGuides.MERLIN_PACKAGE, "Merlin", t) },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Merlin")
            }
        }
    }
}

@Composable
private fun GuideRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Quick field-guide sheet used while logging: ID notes, voice, a fun fact, and links. */
@Composable
fun FieldGuideSheet(t: Taxon, onDismiss: () -> Unit) {
    val wiki = rememberWiki(t)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
        ) {
            Text(t.commonName, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            if (t.scientificName.isNotBlank()) {
                Text(
                    t.scientificName, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            BirdHero(t, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), maxHeight = 300.dp)
            SibleyButtons(t)
            wiki?.let {
                Spacer(Modifier.height(8.dp))
                GuideTextSection(it, compact = true)
            }
            SectionHeader("More references")
            FieldGuideLinks(t, showSibley = false)
            Spacer(Modifier.height(16.dp))
        }
    }
}
