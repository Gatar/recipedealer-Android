package com.gatar.recipedealer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.gatar.recipedealer.Notifications
import com.gatar.recipedealer.capture.RecipeDraft
import com.gatar.recipedealer.capture.RecipeEdits
import com.gatar.recipedealer.inbox.Inbox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatar.recipedealer.R
import com.gatar.recipedealer.capture.CaptureService
import com.gatar.recipedealer.capture.ResultNotifier
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.gatar.recipedealer.container
import com.gatar.recipedealer.model.Capture
import com.gatar.recipedealer.model.CaptureJson
import com.gatar.recipedealer.model.Group
import com.gatar.recipedealer.model.Recipe
import com.gatar.recipedealer.model.SourceType
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.upload.LocalCaptureSender
import com.gatar.recipedealer.upload.UploadQueue
import com.gatar.recipedealer.web.BrowserActivity
import com.gatar.recipedealer.store.CaptureStatus

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CaptureDetailScreen(id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val entries by container.store.entries.collectAsStateWithLifecycle()
    val entry = entries.firstOrNull { it.id == id }
    var confirmDelete by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(entry?.title ?: stringResource(R.string.untitled), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    if (entry != null) {
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
                    }
                },
            )
        },
    ) { padding ->
        if (entry == null) return@Scaffold
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusBlock(entry)
            // what still helps a capture on this phone; the server's side is on the decision screen
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val c = entry.capture
                val stuck = entry.state.status in setOf(CaptureStatus.DRAFT, CaptureStatus.FAILED)
                if (c != null && stuck && ResultNotifier.isUsable(c)) {
                    Button(onClick = { container.send(id); Notifications.cancel(context, id) }) { Text(stringResource(R.string.send)) }
                }
                if (entry.state.status == CaptureStatus.FAILED && container.processor.loadJob(id) != null) {
                    OutlinedButton(onClick = { CaptureService.restart(context, id) }) { Text(stringResource(R.string.reprocess)) }
                }
                if (entry.type == SourceType.WEB && entry.state.status != CaptureStatus.EXTRACTING &&
                    container.processor.webUrl(id) != null) {
                    OutlinedButton(onClick = { context.startActivity(BrowserActivity.intent(context, id)) }) {
                        Text(stringResource(R.string.open_page))
                    }
                }
            }
            entry.capture?.let { RecipeView(it, container.store.filesDir(id)) }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(stringResource(R.string.delete_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; container.store.delete(id); onBack() }) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun StatusBlock(entry: CaptureEntry) {
    val context = LocalContext.current
    val c = entry.capture
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(statusText(entry), color = statusColor(entry.state.status), style = MaterialTheme.typography.labelLarge)
        entry.state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        entry.state.backendStatus?.let { st ->
            val titles = entry.state.backendTitles.takeIf { it.isNotEmpty() }?.joinToString(prefix = " · ") ?: ""
            Text(stringResource(R.string.backend_status, backendStatusLabel(context, st)) + titles, style = MaterialTheme.typography.bodySmall)
        }
        val st = entry.state
        backendReasonText(context, st.backendReason, st.backendNoRecipeReason, st.backendMessage)?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (replacesMessage(context, st.backendReason, st.backendNoRecipeReason, st.backendMessage) == null) {
            st.backendMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        st.backendNoRecipeLink?.takeIf { st.backendReason == Inbox.AWAITING_EXTRACTION }?.let { NoRecipeLink(it) }
        if (c != null) {
            val source = listOfNotNull(c.source.type.name, c.source.siteName, c.share.sourceApp).joinToString(" · ")
            Text(source, style = MaterialTheme.typography.bodySmall)
            c.source.url?.let { SelectionContainer { Text(it, style = MaterialTheme.typography.bodySmall) } }
            val cc = c.completeness
            Text(
                stringResource(R.string.detail_completeness, (cc.score * 100).toInt(), cc.bestStage.toString()) +
                    (c.provenance.takeIf { it.isNotEmpty() }?.entries?.joinToString(prefix = "\n", separator = ", ") { "${it.key}: ${it.value}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            if (c.diagnostics.errors.isNotEmpty()) {
                Text(c.diagnostics.errors.joinToString("\n"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
fun RecipeView(c: Capture, filesDir: File? = null) {
    val r = c.recipe
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RecipeContent(r)
        c.raw.text?.takeIf { !r.hasIngredients && !r.hasSteps }?.let { Section(stringResource(R.string.detail_text)) { Text(it) } }
        c.raw.ocr?.text?.takeIf { it.isNotBlank() }?.let { Section(stringResource(R.string.detail_ocr_text)) { Text(it, style = MaterialTheme.typography.bodySmall) } }
        c.raw.pdfText?.takeIf { it.isNotBlank() }?.let { Section(stringResource(R.string.detail_pdf_text)) { Text(it, style = MaterialTheme.typography.bodySmall) } }
        if (c.attachments.isNotEmpty()) {
            Section(stringResource(R.string.detail_attachments)) {
                c.attachments.forEach { a ->
                    Text("${a.name} · ${a.role} · ${a.width ?: "?"}×${a.height ?: "?"} · ${(a.bytes ?: 0) / 1024} KB",
                        style = MaterialTheme.typography.bodySmall)
                    if (filesDir != null && a.mimeType.startsWith("image/")) Thumbnail(File(filesDir, a.name))
                }
            }
        }
    }
}

/** Title, servings / times, ingredient and step groups, notes: the capture preview and the recipe detail. */
@Composable
fun RecipeContent(r: Recipe, showTitle: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showTitle) r.title?.let { Text(it, style = MaterialTheme.typography.headlineSmall) }
        val meta = listOfNotNull(
            r.servings?.text?.let { stringResource(R.string.meta_servings, it) },
            r.times.prepMinutes?.let { stringResource(R.string.meta_prep, it) },
            r.times.cookMinutes?.let { stringResource(R.string.meta_cook, it) },
            r.times.totalMinutes?.let { stringResource(R.string.meta_total, it) },
            r.language?.let { stringResource(R.string.meta_language, it) },
        )
        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        if (r.ingredientGroups.isNotEmpty()) Section(stringResource(R.string.section_ingredients)) { Groups(r.ingredientGroups, numbered = false) }
        if (r.stepGroups.isNotEmpty()) Section(stringResource(R.string.section_steps)) { Groups(r.stepGroups, numbered = true) }
        if (r.notes.isNotEmpty()) Section(stringResource(R.string.notes_title)) { r.notes.forEach { Text("• $it") } }
    }
}

@Composable
private fun Thumbnail(file: File) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { decodeSampled(file, 400) }
    }
    bitmap?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 360.dp), contentScale = ContentScale.Fit, alignment = Alignment.TopStart) }
}

internal val NullableDraftSaver = Saver<RecipeDraft?, String>(
    save = { d -> d?.let { CaptureJson.encodeToString(RecipeDraft.serializer(), it) } ?: "" },
    restore = { s -> s.takeIf { it.isNotEmpty() }?.let { CaptureJson.decodeFromString(RecipeDraft.serializer(), it) } },
)

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun Groups(groups: List<Group>, numbered: Boolean) {
    groups.forEach { g ->
        g.name?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        g.items.forEachIndexed { i, item -> Text(if (numbered) "${i + 1}. $item" else "• $item") }
    }
}
