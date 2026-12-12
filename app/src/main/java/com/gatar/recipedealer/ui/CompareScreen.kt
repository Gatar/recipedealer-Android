package com.gatar.recipedealer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.Resolution
import com.gatar.recipedealer.container
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.recipes.CachedRecipe
import com.gatar.recipedealer.recipes.RecipeDiff
import kotlinx.coroutines.launch

/**
 * A new reading next to the recipe an UPDATE would change (user, 2026-12-02): one recipe view on cards, a toggle
 * between "Nowa wersja" and "Obecna" fixed in the top bar (both share one scroll offset; what differs is
 * highlighted, [RecipeDiff]), then "Zastąp" (UPDATE; the old version stays in Historia), "Dodaj jako osobny"
 * (NEW) or "Odrzuć" (delete the capture). The new one comes from `GET /v1/captures/{id}/extracted/{index}`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CompareScreen(
    captureId: String,
    index: Int,
    recipeId: String,
    onBack: () -> Unit,
    onReplaced: (String) -> Unit,
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val recipes by container.recipes.recipes.collectAsStateWithLifecycle()
    val current = recipes.firstOrNull { it.recipeId == recipeId }
    val scope = rememberCoroutineScope()
    var extracted by remember { mutableStateOf<CachedRecipe?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showNew by rememberSaveable { mutableStateOf(true) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val newRecipe = remember(extracted) { extracted?.let { runCatching { it.content() }.getOrNull() } }
    val currentRecipe = remember(current) { current?.let { runCatching { it.content() }.getOrNull() } }
    // what differs, marked in each version against the other (computed on the phone, user 2026-12-02)
    val marks = remember(newRecipe, currentRecipe) {
        if (newRecipe != null && currentRecipe != null) RecipeDiff.marks(newRecipe, currentRecipe) else null
    }
    val currentMarks = remember(newRecipe, currentRecipe) {
        if (newRecipe != null && currentRecipe != null) RecipeDiff.marks(currentRecipe, newRecipe) else null
    }

    LaunchedEffect(captureId, index, recipeId) {
        val client = container.backend() ?: return@LaunchedEffect
        when (val r = client.extracted(captureId, index)) {
            is ApiResult.Ok -> extracted = CachedRecipe(recipeId = "extracted:$captureId:$index", updatedAt = "",
                needsReview = r.value.needsReview, recipe = r.value.recipe)
            else -> error = if (isMissingRoute(r)) resources.getString(R.string.compare_unsupported) else apiErrorText(context, r)
        }
        // the current version as the server has it now (the cache may be behind)
        (client.recipe(recipeId) as? ApiResult.Ok)?.value?.let(container.recipes::putDetail)
    }
    fun decide(resolution: Resolution, after: () -> Unit) = scope.launch {
        busy = true
        val r = decideCandidate(context, captureId, index, resolution)
        error = apiErrorText(context, r)
        busy = false
        if (r is ApiResult.Ok) after()
    }
    fun discard() = scope.launch {
        busy = true
        val r = container.inbox.discard(captureId)
        busy = false
        if (r is ApiResult.Ok) onFinished()
        else error = if (isMissingRoute(r)) resources.getString(R.string.server_too_old) else apiErrorText(context, r)
    }

    Scaffold(
        // the toggle lives in the top bar, so it never scrolls away (most differences are in the steps, at the bottom)
        topBar = {
            Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                TopAppBar(
                    title = { Text(stringResource(R.string.compare_title), maxLines = 1) },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back)) }
                    },
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    SegmentedButton(selected = showNew, onClick = { showNew = true },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.compare_new)) }
                    SegmentedButton(selected = !showNew, onClick = { showNew = false },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.compare_current)) }
                }
                Text(
                    marks?.let { m ->
                        if (m.changedLines == 0) stringResource(R.string.compare_same)
                        else pluralStringResource(R.plurals.compare_changed, m.changedLines, m.changedLines)
                    } ?: "",
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                FlowRow(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { decide(Resolution.update(recipeId)) { onReplaced(recipeId) } },
                        enabled = !busy && extracted != null) { Text(stringResource(R.string.compare_replace)) }
                    OutlinedButton(onClick = { decide(Resolution.new()) { onFinished() } },
                        enabled = !busy && extracted != null) { Text(stringResource(R.string.compare_add_new)) }
                    TextButton(onClick = { confirmDiscard = true }, enabled = !busy) { Text(stringResource(R.string.discard_short)) }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
            val shown = if (showNew) extracted else current
            if (shown == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error == null) Text(stringResource(R.string.loading))
                }
            } else {
                val wide = windowSizeDp().width >= 600.dp
                val recipe = if (showNew) newRecipe else currentRecipe
                if (recipe != null) {
                    // one scroll for both versions: a switch shows the other one at the same offset
                    TabletRecipeView(shown, recipe, settings.detailLayout(wide), settings.detailThemed, banners = {},
                        marks = if (showNew) marks else currentMarks, scroll = scroll)
                }
            }
        }
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            text = { Text(stringResource(R.string.discard_confirm)) },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; discard() }) { Text(stringResource(R.string.discard_ok)) } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The recipe an UPDATE would most likely change: the same URL first, else the best title match. */
fun bestMatch(matches: List<com.gatar.recipedealer.api.RecipeMatch>) =
    matches.firstOrNull { it.matchReason == "URL" } ?: matches.firstOrNull()

