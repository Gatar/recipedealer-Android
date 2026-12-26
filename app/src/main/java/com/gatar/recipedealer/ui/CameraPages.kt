package com.gatar.recipedealer.ui

import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.gatar.recipedealer.R
import com.gatar.recipedealer.ui.icons.PhotoCamera
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private const val THUMBNAIL_EDGE = 480

/**
 * The photos taken so far for one recipe, in page order: take the next page, remove one, or go on with all of them.
 * Only the buttons close it, so a stray tap or back gesture does not throw the photos away.
 */
@Composable
internal fun CameraPagesDialog(
    pages: List<String>,
    maxPages: Int,
    onTakeAnother: () -> Unit,
    onRemove: (String) -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
) {
    val full = pages.size >= maxPages
    val row = rememberScrollState()
    // a row that grew has a new photo at its end: show it; a removal keeps the position
    LaunchedEffect(row) {
        var last = 0
        snapshotFlow { row.maxValue }.filter { it != Int.MAX_VALUE }.collectLatest { end ->
            val grew = end > last
            last = end
            if (grew) row.animateScrollTo(end)
        }
    }
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.camera_pages_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    if (full) stringResource(R.string.camera_pages_full, maxPages)
                    else stringResource(R.string.camera_pages_hint),
                )
                // one row, so the button below stays on screen with ten photos too
                Row(Modifier.horizontalScroll(row), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pages.forEachIndexed { i, path -> key(path) { Page(path, i + 1) { onRemove(path) } } }
                }
                OutlinedButton(onClick = onTakeAnother, enabled = !full, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PhotoCamera, null)
                    Text(stringResource(R.string.camera_pages_more), Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.camera_pages_done)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Page(path: String, number: Int, onRemove: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, path) { value = withContext(Dispatchers.IO) { thumbnail(File(path)) } }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(width = 112.dp, height = 144.dp).clip(MaterialTheme.shapes.small).background(colors.surfaceVariant)) {
        image?.let {
            Image(it, stringResource(R.string.camera_pages_photo, number), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(
            "$number",
            Modifier.align(Alignment.BottomStart).padding(4.dp).background(colors.surface, CircleShape)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            color = colors.onSurface,
            style = MaterialTheme.typography.labelMedium,
        )
        IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd)) {
            Icon(
                Icons.Default.Close, stringResource(R.string.camera_pages_remove, number),
                Modifier.background(colors.surface, CircleShape).padding(4.dp),
                tint = colors.onSurface,
            )
        }
    }
}

/** Upright (ImageDecoder applies the EXIF orientation) and small; null when the camera app left no readable photo. */
private fun thumbnail(file: File): ImageBitmap? = runCatching {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        val scale = THUMBNAIL_EDGE.toDouble() / max(info.size.width, info.size.height)
        if (scale < 1) {
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    }.asImageBitmap()
}.getOrNull()
