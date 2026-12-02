package com.gatar.recipedealer.ui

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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.Resolution
import com.gatar.recipedealer.container
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.recipes.CachedRecipe
import kotlinx.coroutines.launch

/**
 * A new reading next to the recipe an UPDATE would change (user, 2026-12-02): one recipe view on cards, a toggle
 * between "Nowa wersja" and "Obecna", then "Zastąp" (UPDATE; the old version stays in Historia), "Dodaj jako osobny"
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

    LaunchedEffect(captureId, index, recipeId) {
        val client = container.backend() ?: return@LaunchedEffect
        when (val r = client.extracted(captureId, index)) {
            is ApiResult.Ok -> extracted = CachedRecipe(recipeId = "extracted:$captureId:$index", updatedAt = "",
                needsReview = r.value.needsReview, recipe = r.value.recipe)
            else -> error = if (isMissingRoute(r)) context.getString(R.string.compare_unsupported) else apiErrorText(context, r)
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
        else error = if (isMissingRoute(r)) context.getString(R.string.server_too_old) else apiErrorText(context, r)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.compare_title), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back)) }
                },
            )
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
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                SegmentedButton(selected = showNew, onClick = { showNew = true },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.compare_new)) }
                SegmentedButton(selected = !showNew, onClick = { showNew = false },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.compare_current)) }
            }
            error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
            val shown = if (showNew) extracted else current
            if (shown == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error == null) Text(stringResource(R.string.loading))
                }
            } else {
                val wide = LocalConfiguration.current.screenWidthDp >= 600
                val recipe = remember(shown) { runCatching { shown.content() }.getOrNull() }
                if (recipe != null) {
                    TabletRecipeView(shown, recipe, settings.detailLayout(wide), settings.detailThemed, banners = {})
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

