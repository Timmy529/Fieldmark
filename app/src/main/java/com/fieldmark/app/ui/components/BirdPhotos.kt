package com.fieldmark.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.fieldmark.app.data.BirdPhoto
import com.fieldmark.app.data.Taxon
import com.fieldmark.app.ui.species.FieldGuides

/** Whether Wikipedia photos are shown, from Settings and Android's network permission. */
val LocalPhotosOn = staticCompositionLocalOf { false }

/** Crops tall photos mostly from the bottom, since a centred square tends to cut off the bird's head. */
private val HeadFirst = BiasAlignment(horizontalBias = 0f, verticalBias = -0.7f)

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
                alignment = HeadFirst,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Large photo with its credit, for species pages. The whole picture is shown, never cropped: it's as
 * wide as the page unless that would make it taller than [maxHeight]. Takes no space when photos are
 * off, the species has none, or it can't be loaded.
 */
@Composable
fun BirdHero(taxon: Taxon, modifier: Modifier = Modifier, maxHeight: Dp = 420.dp) {
    if (!LocalPhotosOn.current) return
    val app = app()
    val context = LocalContext.current
    val photo = remember(taxon.id) { app.guideData.photo(taxon.id) } ?: return
    var failed by remember(taxon.id) { mutableStateOf(false) }
    if (failed) return
    // The photo's shape is known once it loads; until then a typical 3:2 tile holds its place.
    // Saved, so scrolling back up to the photo doesn't make the page jump.
    var aspect by rememberSaveable(taxon.id) { mutableFloatStateOf(1.5f) }
    val request = remember(photo) {
        // Full size, or a tall photo would be loaded to fit the placeholder and look blurry.
        ImageRequest.Builder(context).data(photo.url(BirdPhoto.LARGE)).size(Size.ORIGINAL).build()
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        AsyncImage(
            model = request,
            contentDescription = "Photo of ${taxon.commonName}",
            contentScale = ContentScale.Fit,
            onSuccess = { with(it.result.image) { if (width > 0 && height > 0) aspect = width.toFloat() / height } },
            onError = { failed = true },
            modifier = Modifier
                .heightIn(max = maxHeight)
                .aspectRatio(aspect)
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
                .fillMaxWidth()
                .clickable { FieldGuides.open(context, photo.pageUrl) }
                .padding(vertical = 4.dp),
        )
    }
}
