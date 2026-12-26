package com.fieldmark.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.fieldmark.app.data.BirdPhoto
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.ui.species.FieldGuides

/** Whether Wikipedia photos are shown, from Settings and Android's network permission. */
val LocalPhotosOn = staticCompositionLocalOf { false }

/** Small square photo for a species row; a plain tile while loading or if there's no photo. */
@Composable
fun BirdThumb(taxonId: String, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val app = app()
    val photo = remember(taxonId) { app.guideData.photo(taxonId) }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        if (photo != null) {
            AsyncImage(
                model = photo.url(BirdPhoto.THUMB),
                contentDescription = null, // the bird's name is always beside it
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Large photo with its credit, for species pages. Takes no space when photos are off, the species
 * has none, or it can't be loaded.
 */
@Composable
fun BirdHero(taxon: Taxon, modifier: Modifier = Modifier, height: Dp = 240.dp) {
    if (!LocalPhotosOn.current) return
    val app = app()
    val context = LocalContext.current
    val photo = remember(taxon.id) { app.guideData.photo(taxon.id) } ?: return
    var failed by remember(taxon.id) { mutableStateOf(false) }
    if (failed) return
    Column(modifier.fillMaxWidth()) {
        AsyncImage(
            model = photo.url(BirdPhoto.LARGE),
            contentDescription = "Photo of ${taxon.commonName}",
            contentScale = ContentScale.Crop,
            onError = { failed = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(onClickLabel = "Open the photo's page") { FieldGuides.open(context, photo.pageUrl) },
        )
        Text(
            "Photo: ${photo.artist}, ${photo.license}, via Wikipedia",
            style = MaterialTheme.typography.labelSmall,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clickable { FieldGuides.open(context, photo.pageUrl) }
                .padding(vertical = 4.dp),
        )
    }
}
