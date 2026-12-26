package com.gatar.recipedealer.ui

import android.content.ActivityNotFoundException
import android.content.ClipDescription
import android.content.ClipboardManager
import android.view.textclassifier.TextClassifier
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import com.gatar.recipedealer.container
import com.gatar.recipedealer.ui.icons.Description
import androidx.compose.material.icons.filled.Edit
import com.gatar.recipedealer.ui.icons.Link
import com.gatar.recipedealer.ui.icons.Mic
import com.gatar.recipedealer.ui.icons.PhotoCamera
import com.gatar.recipedealer.ui.icons.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.FileProvider
import com.gatar.recipedealer.R
import com.gatar.recipedealer.capture.DocxText
import com.gatar.recipedealer.capture.Limits
import com.gatar.recipedealer.share.CaptureLauncher
import com.gatar.recipedealer.share.ShareRequest
import com.gatar.recipedealer.share.ShareRouter
import com.gatar.recipedealer.share.SharedFile
import kotlinx.coroutines.launch
import java.io.File

/** Most photos one capture takes, from the gallery or the camera (a recipe spread over a few pages or screenshots). */
private const val MAX_PHOTOS = Limits.MAX_IMAGES

/**
 * "Nowy przepis": one dialog with every way to add a recipe (bottom bar button, the "+" on the tablet, the phone's
 * menu). Manual entry opens the form; the other sources feed the same pipeline as a share ([CaptureLauncher]), so
 * the capture screen opens as after a share with background mode off. Returns the function that opens the dialog;
 * call it once, high in the tree (the activity-result launchers live here).
 */
@Composable
fun rememberNewRecipePicker(onManual: () -> Unit, onDictate: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }
    var askUrl by rememberSaveable { mutableStateOf(false) }
    var fullAt by rememberSaveable { mutableStateOf<Int?>(null) }
    var cameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    // photos taken for the recipe so far; saved, because the system may kill the app while the camera is open
    var cameraPages by rememberSaveable { mutableStateOf(emptyList<String>()) }

    fun start(request: ShareRequest, afterwards: () -> Unit = {}) = scope.launch {
        val outcome = CaptureLauncher.launch(context, request, inApp = true)
        afterwards()
        when (outcome) {
            CaptureLauncher.Outcome.NOTHING -> Toast.makeText(context, R.string.new_recipe_nothing, Toast.LENGTH_LONG).show()
            is CaptureLauncher.Outcome.Refused -> Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
            else -> Unit
        }
    }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)) { uris ->
        if (uris.isNotEmpty()) {
            start(CaptureLauncher.inAppRequest("app:gallery", files = uris.map { CaptureLauncher.sharedFile(context, it, "image/jpeg") }))
        }
    }
    val document = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { start(CaptureLauncher.inAppRequest("app:file", files = listOf(CaptureLauncher.sharedFile(context, it)))) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val f = cameraFile?.let(::File) ?: return@rememberLauncherForActivityResult
        cameraFile = null
        if (!taken) {
            f.delete()
            return@rememberLauncherForActivityResult
        }
        cameraPages = cameraPages + f.path
    }

    fun takePhoto() {
        val f = File(context.cacheDir, "photos/capture-${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
        cameraFile = f.path
        try {
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", f))
        } catch (e: ActivityNotFoundException) {
            cameraFile = null
            Toast.makeText(context, R.string.photo_no_camera, Toast.LENGTH_LONG).show()
        }
    }

    fun usePhotos() {
        val photos = cameraPages.map(::File)
        if (photos.isEmpty()) return // a second tap while the dialog closes
        cameraPages = emptyList()
        val files = photos.map {
            SharedFile(FileProvider.getUriForFile(context, "${context.packageName}.files", it).toString(), "image/jpeg", it.name)
        }
        start(CaptureLauncher.inAppRequest("app:camera", files = files)) { photos.forEach(File::delete) }
    }

    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.new_recipe)) },
            text = {
                // large fonts and display size: the six sources do not fit, so the list scrolls (A2-04)
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Source(Icons.Default.Edit, R.string.new_recipe_manual) { open = false; onManual() }
                    Source(Icons.Default.PhotoLibrary, R.string.new_recipe_gallery, R.string.new_recipe_gallery_hint) {
                        open = false
                        gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    Source(Icons.Default.Description, R.string.new_recipe_file) {
                        open = false
                        document.launch(arrayOf("application/pdf", DocxText.MIME))
                    }
                    Source(Icons.Default.PhotoCamera, R.string.new_recipe_camera) {
                        open = false
                        takePhoto()
                    }
                    Source(Icons.Default.Link, R.string.new_recipe_url) { open = false; askUrl = true }
                    Source(Icons.Default.Mic, R.string.new_recipe_dictate) { open = false; onDictate() }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (cameraPages.isNotEmpty()) {
        CameraPagesDialog(
            pages = cameraPages,
            maxPages = MAX_PHOTOS,
            onTakeAnother = { if (cameraFile == null) takePhoto() }, // a double tap must not open two cameras
            onRemove = { path -> cameraPages = cameraPages - path; File(path).delete() },
            onCancel = { cameraPages.forEach { File(it).delete() }; cameraPages = emptyList() },
            onDone = ::usePhotos,
        )
    }
    fullAt?.let { limit ->
        AlertDialog(
            onDismissRequest = { fullAt = null },
            title = { Text(stringResource(R.string.limit_recipes_full_title)) },
            text = { Text(stringResource(R.string.limit_recipes_full, limit)) },
            confirmButton = { TextButton(onClick = { fullAt = null }) { Text(stringResource(R.string.close)) } },
        )
    }
    if (askUrl) {
        UrlDialog(onDismiss = { askUrl = false }) { url ->
            askUrl = false
            start(CaptureLauncher.inAppRequest("app:url", text = url))
        }
    }
    return {
        scope.launch {
            val full = context.container.checkRecipeLimit()
            if (full != null) fullAt = full else open = true
        }
    }
}

@Composable
private fun Source(icon: ImageVector, label: Int, hint: Int? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(label)) },
        supportingContent = hint?.let { { Text(stringResource(it)) } },
        leadingContent = { Icon(icon, null) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** The address of a recipe page; prefilled from the clipboard when it holds one. */
@Composable
private fun UrlDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf(clipboardUrl(context).orEmpty()) }
    val url = remember(text) { normalizeUrl(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_recipe_url)) },
        text = {
            OutlinedTextField(
                text, { text = it },
                placeholder = { Text(stringResource(R.string.new_recipe_url_hint)) },
                singleLine = true,
                isError = text.isNotBlank() && url == null,
                supportingText = if (text.isNotBlank() && url == null) {
                    { Text(stringResource(R.string.new_recipe_url_invalid)) }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            )
        },
        confirmButton = {
            TextButton(onClick = { url?.let(onConfirm) }, enabled = url != null) { Text(stringResource(R.string.new_recipe_url_go)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * The clipboard's address, read only when the system classified the clip as a URL: reading the clip itself shows
 * the "pasted from your clipboard" toast, which must not appear for a clip of other text.
 */
private fun clipboardUrl(context: Context): String? = runCatching {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    // below Android 12 the system does not classify clips, and reading one could show text that is no address
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val description = clipboard.primaryClipDescription ?: return null
    if (description.classificationStatus != ClipDescription.CLASSIFICATION_COMPLETE ||
        description.getConfidenceScore(TextClassifier.TYPE_URL) < 0.5f) return null
    val clip = clipboard.primaryClip ?: return null
    (0 until clip.itemCount).firstNotNullOfOrNull { i -> clip.getItemAt(i).text?.toString()?.trim()?.let(ShareRouter::firstUrl) }
}.getOrNull()

/** A typed address as the router needs it (a single http(s) URL); "kwestiasmaku.com/…" gets https://. */
internal fun normalizeUrl(input: String): String? {
    val t = input.trim()
    if (t.isEmpty() || t.any { it.isWhitespace() }) return null
    val withScheme = if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(t)) t else "https://$t"
    val host = withScheme.substringAfter("://").substringBefore('/').substringBefore('?')
    return withScheme.takeIf { host.contains('.') && !host.startsWith('.') && !host.endsWith('.') }
}
