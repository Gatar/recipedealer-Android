package com.gatar.recipedealer.ui

import androidx.core.net.toUri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.gatar.recipedealer.ui.icons.Label
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatar.recipedealer.Notifications
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.CaptureStates
import com.gatar.recipedealer.api.CaptureView
import com.gatar.recipedealer.api.ExtractedCandidate
import com.gatar.recipedealer.api.RecipeMatch
import com.gatar.recipedealer.api.Resolution
import com.gatar.recipedealer.container
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.upload.UploadQueue
import kotlinx.coroutines.launch

/** NEW / UPDATE per extracted candidate of one capture (this phone's or another one's). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecisionScreen(
    captureId: String,
    onBack: () -> Unit,
    onOpenRecipe: ((String) -> Unit)? = null,
    onDiscarded: () -> Unit = onBack,
    /** Extracted index, recipeId of the chosen UPDATE target. */
    onCompare: ((Int, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    val entries by container.store.entries.collectAsStateWithLifecycle()
    val local = entries.firstOrNull { it.id == captureId }
    val scope = rememberCoroutineScope()
    var view by remember { mutableStateOf(local?.let(::cachedView)) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun load() = scope.launch {
        busy = true
        val r = container.inbox.load(captureId)
        if (r is ApiResult.Ok) view = r.value
        error = apiErrorText(context, r)
        busy = false
    }
    fun decide(index: Int, resolution: Resolution) = scope.launch {
        busy = true
        val r = decideCandidate(context, captureId, index, resolution)
        error = apiErrorText(context, r)
        // after recipe_gone / already_resolved the inbox reloaded the capture
        view = (r as? ApiResult.Ok)?.value ?: container.inbox.items.value.firstOrNull { it.captureId == captureId }
            ?: container.store.get(captureId)?.let(::cachedView) ?: view
        busy = false
    }
    var rereadNote by remember { mutableStateOf<String?>(null) }
    /** Forces the LLM extraction, then polls while the screen is open; the StatusWorker notifies if the user leaves. */
    fun reread() = scope.launch {
        busy = true
        rereadNote = null
        val r = container.inbox.rereadAndWait(captureId) {
            Notifications.cancel(context, captureId)
            UploadQueue.scheduleStatus(context, captureId)
            rereadNote = resources.getString(R.string.reread_running)
            view = it
        }
        error = if (isMissingRoute(r)) resources.getString(R.string.reread_unsupported) else apiErrorText(context, r)
        if (r is ApiResult.Ok) {
            val v = r.value
            view = v
            rereadNote = rereadResultText(context, v)
            if (!Inbox.isPending(v.status)) Notifications.cancel(context, captureId)
            if (v.status == CaptureStates.DONE) container.recipeSync.sync()
        }
        busy = false
    }
    var confirmDiscard by remember { mutableStateOf(false) }
    fun discard() = scope.launch {
        busy = true
        val r = container.inbox.discard(captureId)
        busy = false
        if (r is ApiResult.Ok) {
            Notifications.cancel(context, captureId)
            onDiscarded()
        } else {
            error = if (isMissingRoute(r)) resources.getString(R.string.server_too_old) else apiErrorText(context, r)
        }
    }
    LaunchedEffect(captureId) { load() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (view?.let { Inbox.canDecide(it.status, it.reason) } != false) R.string.decision_title else R.string.decision_title_other), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val v = view
            Text(v?.title ?: local?.title ?: v?.sourceUrl ?: stringResource(R.string.untitled), style = MaterialTheme.typography.headlineSmall)
            if (v != null) {
                Text(backendStatusLabel(context, v.status), style = MaterialTheme.typography.labelLarge,
                    color = if (v.status == CaptureStates.NEEDS_ATTENTION) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                backendReasonText(context, v.reason, v.noRecipeReason, v.message)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (replacesMessage(context, v.reason, v.noRecipeReason, v.message) == null) {
                    v.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
                v.noRecipeLink?.takeIf { v.reason == Inbox.AWAITING_EXTRACTION }?.let { NoRecipeLink(it) }
            }
            rereadNote?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
            if (busy && rereadNote == null) Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (v == null) return@Column
            if (Inbox.canRetry(v.status, v.reason)) {
                Button(onClick = { reread() }, enabled = !busy) { Text(stringResource(R.string.retry_ai)) }
            }
            if (Inbox.isPending(v.status)) {
                TextButton(onClick = { load() }, enabled = !busy) { Text(stringResource(R.string.refresh_status)) }
            }
            if (Inbox.canDecide(v.status, v.reason)) {
                v.candidates.forEach { c ->
                    CandidateCard(captureId, c, enabled = !busy, onCompare = onCompare?.let { f -> { id: String -> f(c.index, id) } }) {
                        decide(c.index, it)
                    }
                }
            }
            if (v.recipes.isNotEmpty()) {
                Text(stringResource(R.string.decision_result), style = MaterialTheme.typography.titleMedium)
                v.recipes.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.title ?: stringResource(R.string.untitled), Modifier.weight(1f))
                        onOpenRecipe?.let { open -> TextButton(onClick = { open(r.recipeId) }) { Text(stringResource(R.string.open_recipe)) } }
                    }
                }
            }
            if (Inbox.canDiscard(v.status, v.recipes)) {
                OutlinedButton(onClick = { confirmDiscard = true }, enabled = !busy) { Text(stringResource(R.string.discard)) }
            }
        }
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            text = { Text(stringResource(R.string.discard_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; discard() }) { Text(stringResource(R.string.discard_ok)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * Stores one NEW / UPDATE decision and pulls in what it made; shared by the decision screen, the comparison and the
 * "Czeka na Ciebie" row.
 */
internal suspend fun decideCandidate(
    context: android.content.Context, captureId: String, index: Int, resolution: Resolution,
): ApiResult<CaptureView> {
    val container = context.container
    val r = container.inbox.resolve(captureId, index, resolution)
    if (r is ApiResult.Ok) {
        Notifications.cancel(context, captureId)
        container.recipeSync.sync()
        // the server tags a new recipe before `done`: the StatusWorker syncs again then
        if (Inbox.isPending(r.value.status)) UploadQueue.scheduleStatus(context, captureId, delaySeconds = 5)
    }
    return r
}

private const val NEW = "\u0000new"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CandidateCard(
    captureId: String,
    c: ExtractedCandidate,
    enabled: Boolean,
    onCompare: ((String) -> Unit)?,
    onDecide: (Resolution) -> Unit,
) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var options by remember { mutableStateOf<List<RecipeMatch>>(emptyList()) }
    var matchError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(captureId, c.index, c.title, c.urls) {
        val client = context.container.backend() ?: return@LaunchedEffect
        val r = client.recipeCandidates(c.title, c.urls.firstOrNull())
        options = (r as? ApiResult.Ok)?.value.orEmpty()
        matchError = apiErrorText(context, r)
    }
    // A stored decision wins; else a URL match (score 1.0) is almost certainly the same recipe; else a new one.
    // New recipes get their tags from the server (Claude), like every other new recipe (user, 2026-12-02).
    var choice by remember(c, options) {
        mutableStateOf(c.targetRecipeId ?: if (c.resolution == Resolution.NEW) NEW
            else options.firstOrNull { it.matchReason == "URL" }?.recipeId ?: NEW)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(c.title ?: stringResource(R.string.untitled), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.decision_counts, c.ingredientCount, c.stepCount), style = MaterialTheme.typography.bodySmall)
            if (c.needsReview) AssistChip(onClick = {}, label = { Text(stringResource(R.string.needs_review)) })
            c.urls.firstOrNull()?.let { url ->
                Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { runCatching { uri.openUri(url) } })
            }
            c.resolution?.let { Text(stringResource(R.string.decision_stored, it), style = MaterialTheme.typography.bodySmall) }
            matchError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            options.forEach { m ->
                val extra = listOfNotNull(m.sourceSummary, stringResource(R.string.decision_same_url).takeIf { m.matchReason == "URL" })
                val label = stringResource(R.string.decision_update, m.title ?: m.recipeId) + extra.joinToString("") { " · $it" }
                OptionRow(label, choice == m.recipeId) { choice = m.recipeId }
            }
            OptionRow(stringResource(R.string.decision_new), choice == NEW) { choice = NEW }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = enabled,
                    onClick = { onDecide(if (choice == NEW) Resolution.new() else Resolution.update(choice)) },
                ) { Text(stringResource(R.string.decision_confirm)) }
                if (choice != NEW && onCompare != null) {
                    OutlinedButton(onClick = { onCompare(choice) }, enabled = enabled) { Text(stringResource(R.string.compare)) }
                }
            }
        }
    }
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, onClick = onSelect, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** What the local capture knows from the last status poll (offline fallback). */
private fun cachedView(e: CaptureEntry): CaptureView? = e.state.backendStatus?.let { status ->
    CaptureView(captureId = e.id, status = status, reason = e.state.backendReason, message = e.state.backendMessage,
        recipes = e.state.backendRecipes, candidates = e.state.candidates, title = e.title, sourceUrl = e.capture?.source?.url,
        noRecipeReason = e.state.backendNoRecipeReason, noRecipeLink = e.state.backendNoRecipeLink)
}

/**
 * The address the source names as the recipe's place (`noRecipeLink`, reason `elsewhere`): read it as a new capture
 * through the app's own share entry, or open it in the browser.
 */
@Composable
internal fun NoRecipeLink(link: String) {
    if (!link.startsWith("http://") && !link.startsWith("https://")) return
    val context = LocalContext.current
    Text(stringResource(R.string.no_recipe_link, link), style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            context.startActivity(android.content.Intent(context, com.gatar.recipedealer.share.ShareActivity::class.java)
                .setAction(android.content.Intent.ACTION_SEND).setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, link))
        }) { Text(stringResource(R.string.no_recipe_read_link)) }
        OutlinedButton(onClick = {
            runCatching {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, link.toUri()))
            }
        }) { Text(stringResource(R.string.no_recipe_open_link)) }
    }
}
