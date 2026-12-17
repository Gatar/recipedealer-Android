package com.gatar.recipedealer.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import com.gatar.recipedealer.ui.icons.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import com.gatar.recipedealer.ui.icons.Image
import com.gatar.recipedealer.ui.icons.Language
import com.gatar.recipedealer.ui.icons.PictureAsPdf
import com.gatar.recipedealer.ui.icons.Restaurant
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatar.recipedealer.Notifications
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.CaptureStates
import com.gatar.recipedealer.api.RecipeMatch
import com.gatar.recipedealer.api.Resolution
import com.gatar.recipedealer.capture.CaptureService
import com.gatar.recipedealer.capture.ResultNotifier
import com.gatar.recipedealer.container
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.inbox.Shares
import com.gatar.recipedealer.inbox.Shares.Waiting
import com.gatar.recipedealer.model.SourceType
import com.gatar.recipedealer.recipes.RecipeEditSession
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.store.CaptureStatus
import com.gatar.recipedealer.upload.UploadQueue
import com.gatar.recipedealer.web.BrowserActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Where a tap on a share leads. */
class ShareNavigation(
    /** One of this phone's captures: what it became, its decision, or its detail. */
    val share: (CaptureEntry) -> Unit,
    val capture: (String) -> Unit,
    val decision: (String) -> Unit,
    val recipe: (String) -> Unit,
    val editRecipe: (String) -> Unit,
    /** captureId, extracted index, recipeId of the match. */
    val compare: (String, Int, String) -> Unit,
    /** Preview mode: the account gate for a capture waiting for an account. */
    val login: () -> Unit = {},
)

/**
 * "Udostępnienia" (user, 2026-12-02; "Do decyzji" merged into it): "Czeka na Ciebie" – what the household has to
 * decide or fix, hidden when empty – then "Moje udostępnienia", this phone's history.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharesScreen(
    open: ShareNavigation,
    onSettings: (() -> Unit)? = null,
    onNewRecipe: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    val entries by container.store.entries.collectAsStateWithLifecycle()
    val inbox by container.inbox.items.collectAsStateWithLifecycle()
    val recipes by container.recipes.recipes.collectAsStateWithLifecycle()
    val waiting = Shares.waiting(inbox, entries, recipes)
    val mine = Shares.mine(entries, waiting)
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf<String?>(null) }
    fun refresh() = scope.launch {
        refreshing = true
        // preview mode: nothing to fetch, no error either
        error = container.inbox.refresh().takeIf { container.settings.current.signedIn }?.let { apiErrorText(context, it) }
        container.recipeSync.sync()
        refreshing = false
    }
    /** Runs [action] for row [key]: one at a time, its error shown above the list. */
    fun run(key: String, action: suspend () -> ApiResult<*>) = scope.launch {
        busy = key
        val r = action()
        error = if (isMissingRoute(r)) resources.getString(R.string.server_too_old) else apiErrorText(context, r)
        busy = null
    }
    LaunchedEffect(Unit) { refresh() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tab_captures)) },
                actions = {
                    onNewRecipe?.let {
                        IconButton(onClick = it) { Icon(Icons.Default.Add, stringResource(R.string.new_recipe)) }
                    }
                    onSettings?.let {
                        IconButton(onClick = it) { Icon(Icons.Default.Settings, stringResource(R.string.settings)) }
                    }
                },
            )
        },
    ) { padding ->
        PullToRefreshBox(refreshing, onRefresh = { refresh() }, Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(Modifier.fillMaxSize()) {
                error?.let { item { Text(it, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) } }
                if (waiting.isNotEmpty()) {
                    item { SectionHeader(stringResource(R.string.shares_waiting)) }
                    items(waiting, key = { it.key }) { w ->
                        val enabled = busy == null
                        when (w) {
                            is Waiting.Server -> ServerRow(w, enabled, open,
                                onDecide = { index, resolution -> run(w.key) { decideCandidate(context, w.view.captureId, index, resolution) } },
                                onRetry = {
                                    run(w.key) {
                                        container.inbox.forceLlm(w.view.captureId).also {
                                            if (it is ApiResult.Ok) {
                                                Notifications.cancel(context, w.view.captureId)
                                                UploadQueue.scheduleStatus(context, w.view.captureId, delaySeconds = 10)
                                            }
                                        }
                                    }
                                },
                                onDiscard = { confirmDiscard = w.view.captureId })
                            is Waiting.Local -> LocalRow(w, enabled, open)
                            is Waiting.Partial -> PartialRow(w, enabled, open,
                                onAccept = { run(w.key) { acceptUnchanged(context, scope, w.recipe.recipeId) } })
                        }
                        HorizontalDivider()
                    }
                }
                item { SectionHeader(stringResource(R.string.shares_mine)) }
                if (mine.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.list_empty), textAlign = TextAlign.Center)
                        }
                    }
                }
                items(mine, key = { "mine:" + it.id }) { entry ->
                    CaptureRow(entry, onClick = { open.share(entry) })
                    HorizontalDivider()
                }
            }
        }
    }
    confirmDiscard?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDiscard = null },
            text = { Text(stringResource(R.string.discard_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = null
                    run("server:$id") {
                        container.inbox.discard(id).also { if (it is ApiResult.Ok) Notifications.cancel(context, id) }
                    }
                }) { Text(stringResource(R.string.discard_ok)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * "Zaakceptuj" of an incomplete recipe: the unchanged head saved as the user's ("Zatwierdzam bez zmian" without
 * opening the editor), so it no longer needs review.
 */
private suspend fun acceptUnchanged(context: Context, scope: CoroutineScope, recipeId: String): ApiResult<*> {
    val container = context.container
    val client = container.backend() ?: return Inbox.NO_BACKEND
    val session = RecipeEditSession(client, container.recipes, recipeId, scope)
    val started = session.start()
    val initial = session.state.value.initial
    if (started !is ApiResult.Ok || initial == null) {
        session.cancel()
        return started
    }
    val saved = session.save(initial)
    if (saved !is ApiResult.Ok) session.cancel()
    return saved
}

@Composable
private fun SectionHeader(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaitingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    meta: String,
    attention: Boolean,
    note: String?,
    onClick: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Icon(icon, null, Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(meta, style = MaterialTheme.typography.bodySmall,
                color = if (attention) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
        }
    }
}

@Composable
private fun ServerRow(
    w: Waiting.Server,
    enabled: Boolean,
    open: ShareNavigation,
    onDecide: (Int, Resolution) -> Unit,
    onRetry: () -> Unit,
    onDiscard: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val v = w.view
    // a single undecided recipe like one already saved: decide here, or compare first (user, 2026-12-02)
    val candidate = Inbox.singleUndecided(v)
    var match by remember(v.captureId, candidate) { mutableStateOf<RecipeMatch?>(null) }
    LaunchedEffect(v.captureId, candidate) {
        val c = candidate ?: return@LaunchedEffect
        val client = context.container.backend() ?: return@LaunchedEffect
        match = (client.recipeCandidates(c.title, c.urls.firstOrNull()) as? ApiResult.Ok)?.value?.let(::bestMatch)
    }
    val title = v.title ?: w.local?.title ?: v.sourceUrl ?: stringResource(R.string.untitled)
    val meta = listOfNotNull(v.receivedAt?.let(::formatInstant), backendStatusLabel(context, v.status),
        v.candidates.size.takeIf { it > 1 }?.let { resources.getQuantityString(R.plurals.inbox_candidates, it, it) }).joinToString(" · ")
    val note = match?.let { resources.getString(R.string.shares_similar, it.title ?: resources.getString(R.string.untitled)) }
        ?: backendReasonText(context, v.reason, v.noRecipeReason, v.message)
            ?.let { reason ->
                listOfNotNull(reason, v.message.takeIf { replacesMessage(context, v.reason, v.noRecipeReason, v.message) == null })
                    .joinToString(" ")
            }
        ?: v.message
    WaitingRow(sourceIcon(w.local?.type ?: sourceType(v.sourceType)), title, meta, v.status == CaptureStates.NEEDS_ATTENTION, note,
        onClick = { open.decision(v.captureId) }) {
        val c = candidate
        val m = match
        if (c != null && m != null) {
            OutlinedButton(onClick = { open.compare(v.captureId, c.index, m.recipeId) }, enabled = enabled) {
                Text(stringResource(R.string.compare))
            }
            OutlinedButton(onClick = { onDecide(c.index, Resolution.update(m.recipeId)) }, enabled = enabled) {
                Text(stringResource(R.string.compare_replace))
            }
            TextButton(onClick = { onDecide(c.index, Resolution.new()) }, enabled = enabled) {
                Text(stringResource(R.string.compare_add_new))
            }
        }
        if (Inbox.canRetry(v.status, v.reason)) {
            OutlinedButton(onClick = onRetry, enabled = enabled) { Text(stringResource(R.string.retry_ai)) }
        }
        if (Inbox.canDiscard(v.status, v.recipes)) {
            TextButton(onClick = onDiscard, enabled = enabled) { Text(stringResource(R.string.discard_short)) }
        }
    }
}

@Composable
private fun LocalRow(w: Waiting.Local, enabled: Boolean, open: ShareNavigation) {
    val context = LocalContext.current
    val container = context.container
    val e = w.entry
    val note = if (e.state.needsAuth) stringResource(R.string.shares_needs_account)
        else if (e.state.waitingForNetwork) stringResource(R.string.shares_waiting_network)
        else e.state.error ?: stringResource(if (w.usable) R.string.shares_not_sent else R.string.shares_not_read)
    WaitingRow(sourceIcon(e.type), e.title ?: stringResource(R.string.untitled),
        formatInstant(e.capturedAt) + " · " + statusText(e), attention = true, note = note, onClick = { open.capture(e.id) }) {
        if (e.state.needsAuth && !container.settings.current.signedIn) {
            Button(onClick = open.login, enabled = enabled) { Text(stringResource(R.string.login)) }
        } else if (w.usable) {
            OutlinedButton(onClick = { container.send(e.id); Notifications.cancel(context, e.id) }, enabled = enabled) {
                Text(stringResource(R.string.send))
            }
        }
        if (e.type == SourceType.WEB && container.processor.webUrl(e.id) != null) {
            OutlinedButton(onClick = { context.startActivity(BrowserActivity.intent(context, e.id)) }, enabled = enabled) {
                Text(stringResource(R.string.open_page))
            }
        }
        if (e.state.status == CaptureStatus.FAILED && container.processor.loadJob(e.id) != null) {
            TextButton(onClick = { CaptureService.restart(context, e.id) }, enabled = enabled) { Text(stringResource(R.string.reprocess)) }
        }
    }
}

@Composable
private fun PartialRow(w: Waiting.Partial, enabled: Boolean, open: ShareNavigation, onAccept: () -> Unit) {
    val context = LocalContext.current
    WaitingRow(Icons.Default.Restaurant, w.recipe.title ?: stringResource(R.string.untitled),
        stringResource(R.string.shares_partial), attention = true, note = missingText(context, w.missing),
        onClick = { open.recipe(w.recipe.recipeId) }) {
        OutlinedButton(onClick = onAccept, enabled = enabled) { Text(stringResource(R.string.accept)) }
        TextButton(onClick = { open.editRecipe(w.recipe.recipeId) }, enabled = enabled) { Text(stringResource(R.string.edit)) }
    }
}

/** "Brak: składników, kroków przygotowania". */
fun missingText(context: Context, missing: Set<Shares.Missing>): String =
    context.getString(R.string.missing_parts, missing.sorted().joinToString(", ") {
        context.getString(when (it) {
            Shares.Missing.TITLE -> R.string.missing_title
            Shares.Missing.INGREDIENTS -> R.string.missing_ingredients
            Shares.Missing.STEPS -> R.string.missing_steps
        })
    })

private fun sourceType(s: String?): SourceType? = s?.let { runCatching { SourceType.valueOf(it.uppercase()) }.getOrNull() }

@Composable
private fun CaptureRow(entry: CaptureEntry, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(sourceIcon(entry.type), contentDescription = entry.type?.name)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.title ?: stringResource(R.string.untitled), style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                formatInstant(entry.capturedAt) + " · " + statusText(entry),
                style = MaterialTheme.typography.bodySmall,
                color = statusColor(entry.state.status),
            )
        }
    }
}

fun sourceIcon(type: SourceType?) = when (type) {
    SourceType.WEB -> Icons.Default.Language
    SourceType.IMAGE -> Icons.Default.Image
    SourceType.PDF -> Icons.Default.PictureAsPdf
    SourceType.MANUAL -> Icons.Default.Edit
    SourceType.TEXT, null -> Icons.AutoMirrored.Default.Notes
}

@Composable
fun statusText(entry: CaptureEntry): String = when (entry.state.status) {
    CaptureStatus.EXTRACTING -> stringResource(R.string.status_extracting)
    // a draft the phone could not read is never sent (D1-5): not "To send"
    CaptureStatus.DRAFT -> stringResource(when {
        entry.state.waitingForNetwork -> R.string.status_waiting_network
        entry.capture?.let(ResultNotifier::isUsable) == false -> R.string.status_not_read
        else -> R.string.status_draft
    })
    CaptureStatus.QUEUED -> stringResource(if (entry.state.needsAuth) R.string.status_needs_account else R.string.status_queued)
    CaptureStatus.SENT -> if (entry.state.destination == "local") stringResource(R.string.status_sent_local)
        else stringResource(R.string.status_sent) + (entry.state.backendStatus?.let {
            " · " + if (entry.state.backendReason == Inbox.AWAITING_EXTRACTION) stringResource(R.string.backend_awaiting_extraction)
            else backendStatusLabel(LocalContext.current, it)
        } ?: "")
    CaptureStatus.FAILED -> stringResource(R.string.status_failed)
}

@Composable
fun statusColor(status: CaptureStatus) = when (status) {
    CaptureStatus.FAILED -> MaterialTheme.colorScheme.error
    CaptureStatus.SENT -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}
