package com.gatar.recipedealer.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import com.gatar.recipedealer.ui.icons.ViewList
import com.gatar.recipedealer.ui.icons.GridView
import com.gatar.recipedealer.ui.icons.ViewAgenda
import com.gatar.recipedealer.ui.icons.ViewModule
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.gatar.recipedealer.ui.icons.Label
import com.gatar.recipedealer.ui.icons.Sort
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.ColumnScope
import com.gatar.recipedealer.ui.icons.OpenInBrowser
import com.gatar.recipedealer.ui.icons.ViewQuilt
import com.gatar.recipedealer.ui.icons.ViewStream
import androidx.compose.ui.text.style.TextDecoration
import com.gatar.recipedealer.settings.DetailLayout
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import com.gatar.recipedealer.ui.icons.Feedback
import com.gatar.recipedealer.ui.icons.PersonAdd
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import com.gatar.recipedealer.ui.icons.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiErrors
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.PairingCode
import com.gatar.recipedealer.container
import com.gatar.recipedealer.api.SearchHit
import com.gatar.recipedealer.recipes.CachedRecipe
import com.gatar.recipedealer.recipes.ImageCache
import com.gatar.recipedealer.recipes.LocalSearch
import com.gatar.recipedealer.recipes.RecipePhoto
import com.gatar.recipedealer.recipes.TagFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.util.Locale

/** From this screen width on the recipe list keeps the tablet's top bar and tag column. */
private const val WIDE_SCREEN_DP = 600

/**
 * ADDED: newest first by date added. The sync feed has no creation time, but `recipeId` is the server's UUIDv7, made
 * when the recipe is created, so its text order is the creation order (`updatedAt` also moves on tag changes, late
 * thumbnails and translations).
 */
private enum class RecipeSort { ADDED, TITLE }

/** "Przepisy": the offline recipe cache (sync feed), pull-to-refresh syncs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeListScreen(
    onOpen: (String) -> Unit,
    onSettings: () -> Unit,
    onNewRecipe: () -> Unit,
    onTags: () -> Unit,
    onLogin: () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    val account by container.settings.settings.collectAsStateWithLifecycle()
    val recipes by container.recipes.recipes.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var sort by rememberSaveable { mutableStateOf(RecipeSort.ADDED) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // "Dodaj domownika/urządzenie" from the phone's menu: the same pairing code dialog as in "Mój dom"
    var pairing by remember { mutableStateOf<PairingCode?>(null) }
    var pairingBusy by remember { mutableStateOf(false) }
    // "Wyślij opinię" under it, while the server's switch is on (docs/feedback.md)
    var feedbackOn by remember { mutableStateOf(container.clientSwitches.feedbackCached) }
    var feedbackOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { feedbackOn = container.clientSwitches.feedback() }
    fun addDevice() {
        val client = container.backend() ?: return
        if (pairingBusy) return
        pairingBusy = true
        scope.launch {
            when (val r = client.createPairingCode()) {
                is ApiResult.Ok -> { error = null; pairing = r.value }
                else -> error = apiErrorText(context, r)
            }
            pairingBusy = false
        }
    }
    fun refresh() = scope.launch {
        refreshing = true
        error = container.recipeSync.sync().takeIf { container.settings.current.signedIn }?.let { apiErrorText(context, it) }
        container.inbox.refresh()
        refreshing = false
    }
    val collator = remember { Collator.getInstance(Locale.getDefault()) }
    val sorted = remember(recipes, sort) {
        when (sort) {
            RecipeSort.TITLE -> recipes.sortedWith(compareBy(collator) { it.title.orEmpty() })
            RecipeSort.ADDED -> recipes.sortedByDescending { it.recipeId.lowercase() }
        }
    }
    // Search: the server (diacritics, typos, ingredients); meanwhile and offline a local filter over the cache.
    var query by rememberSaveable { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>?>(null) }
    var searchNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        hits = null
        searchNote = null
        if (query.isBlank()) return@LaunchedEffect
        delay(300)
        val r = container.backend()?.search(query.trim()) ?: return@LaunchedEffect
        if (r is ApiResult.Ok) hits = r.value else searchNote = resources.getString(R.string.search_local)
    }
    val local = remember(recipes, query) { LocalSearch.filter(recipes, query) }
    val byId = remember(recipes) { recipes.associateBy { it.recipeId } }
    // Tag column: AND across categories, OR inside one; selections of tags no recipe carries any more are ignored.
    val catalog by container.tags.catalog.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val used = remember(catalog, recipes) { TagFilter.used(catalog, recipes) }
    var selectedTags by rememberSaveable { mutableStateOf(setOf<String>()) }
    // only the first two categories start unfolded; the user's taps flip that default per category
    var flippedCategories by rememberSaveable { mutableStateOf(setOf<String>()) }
    val foldedCategories = remember(used, flippedCategories) {
        used.filterIndexed { i, uc -> (i >= 2) != (uc.category.name in flippedCategories) }.map { it.category.name }.toSet()
    }
    // A wide screen (tablet) keeps the full top bar and the tag column; a phone has no title, a "⋮" menu and the tags
    // in a popup (user, 2026-12-02). By screen width, not by the "tablet view" setting (that one is the recipe's look).
    val wide = windowSizeDp().width.value >= WIDE_SCREEN_DP
    var tagPopup by rememberSaveable { mutableStateOf(false) }
    val showColumn = wide && settings.tagColumn && used.isNotEmpty()
    /** 0 = list, else the grid's column count. */
    val columns = settings.effectiveListColumns(wide)
    // a hidden column does not filter (tablet); on the phone the popup's choice filters until cleared
    val filtering = if (wide) showColumn else used.isNotEmpty()
    val activeTags = remember(selectedTags, used, filtering) {
        if (!filtering) emptySet()
        else selectedTags.filter { id -> used.any { uc -> uc.tags.any { it.first.id == id } } }.toSet()
    }
    val unfiltered: List<ListRow> = when {
        query.isBlank() -> sorted.map(::ListRow)
        hits != null -> hits!!.map { h -> ListRow(h, byId[h.recipeId]) }
        else -> local.map(::ListRow)
    }
    val shown = if (activeTags.isEmpty()) unfiltered
        else unfiltered.filter { TagFilter.matches(byId[it.recipeId]?.tags.orEmpty(), activeTags) }
    pairing?.let { code -> PairingCodeDialog(code, account.householdName, onClose = { pairing = null }) }
    if (feedbackOpen) FeedbackDialog(FeedbackOrigin.MENU, onDismiss = { feedbackOpen = false })
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.list_title)) },
                actions = {
                    // shows the current layout; each tap takes the next one: list → 1 → 2 (→ 3 on the tablet) → list
                    IconButton(onClick = {
                        container.settings.update { s ->
                            val current = s.effectiveListColumns(wide)
                            s.copy(listColumns = if (current >= s.maxListColumns(wide)) 0 else current + 1)
                        }
                    }) {
                        Icon(when (columns) {
                            0 -> Icons.AutoMirrored.Default.ViewList
                            1 -> Icons.Default.ViewAgenda
                            2 -> Icons.Default.GridView
                            else -> Icons.Default.ViewModule
                        }, stringResource(R.string.list_layout_next))
                    }
                    if (wide) {
                        TextButton(onClick = { sort = if (sort == RecipeSort.ADDED) RecipeSort.TITLE else RecipeSort.ADDED }) {
                            Icon(Icons.AutoMirrored.Default.Sort, null)
                            Text(stringResource(if (sort == RecipeSort.TITLE) R.string.sort_title else R.string.sort_added))
                        }
                    }
                    if (used.isNotEmpty()) {
                        if (wide) {
                            IconButton(onClick = { container.settings.update { it.copy(tagColumn = !it.tagColumn) } }) {
                                Icon(Icons.AutoMirrored.Default.Label,
                                    stringResource(if (settings.tagColumn) R.string.tags_column_hide else R.string.tags_column_show))
                            }
                        } else {
                            // the count tells that a filter is on while the popup is closed
                            IconButton(onClick = { tagPopup = true }) {
                                BadgedBox(badge = { if (activeTags.isNotEmpty()) Badge { Text(activeTags.size.toString()) } }) {
                                    Icon(Icons.AutoMirrored.Default.Label, stringResource(R.string.tags_filter_title))
                                }
                            }
                        }
                    }
                    if (wide) {
                        IconButton(onClick = onNewRecipe) { Icon(Icons.Default.Add, stringResource(R.string.new_recipe)) }
                        IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, stringResource(R.string.settings)) }
                    } else {
                        PhoneMenu(sort, onSort = { sort = it }, onNewRecipe = onNewRecipe, onSettings = onSettings,
                            onAddDevice = if (account.needsLogin) null else ::addDevice,
                            onFeedback = if (feedbackOn && account.signedIn && !account.needsLogin) {
                                { feedbackOpen = true }
                            } else null)
                    }
                },
            )
        },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
            PullToRefreshBox(refreshing, onRefresh = { refresh() }, Modifier.weight(3f).fillMaxHeight()) {
                // one grid for both layouts: the list is a single column of rows; headers span the whole width
                val grid = columns > 0
                val edge = if (grid) 12.dp else 0.dp
                val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(maxOf(columns, 1)),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = edge, end = edge, bottom = edge),
                    horizontalArrangement = Arrangement.spacedBy(edge),
                    verticalArrangement = Arrangement.spacedBy(if (grid) 16.dp else 0.dp),
                ) {
                    item(span = full) {
                        OutlinedTextField(
                            query, { query = it },
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp - edge, vertical = 8.dp),
                            placeholder = { Text(stringResource(R.string.search_hint)) },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, stringResource(R.string.search_clear)) }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        )
                    }
                    // preview mode (plan §3): a quiet strip, no popups
                    if (account.needsLogin) item(span = full) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp - edge, vertical = 4.dp),
                        ) {
                            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.preview_banner), Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = onLogin) { Text(stringResource(R.string.login)) }
                            }
                        }
                    }
                    error?.let { item(span = full) { Text(it, Modifier.padding(horizontal = 16.dp - edge, vertical = 8.dp), color = MaterialTheme.colorScheme.error) } }
                    if (query.isNotBlank()) searchNote?.let {
                        item(span = full) { Text(it, Modifier.padding(horizontal = 16.dp - edge), style = MaterialTheme.typography.bodySmall) }
                    }
                    if (shown.isEmpty()) {
                        item(span = full) {
                            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(when {
                                    activeTags.isNotEmpty() && unfiltered.isNotEmpty() -> R.string.tags_filter_empty
                                    query.isBlank() -> R.string.recipes_empty
                                    else -> R.string.search_empty
                                }), textAlign = TextAlign.Center)
                            }
                        }
                    }
                    items(shown, key = { it.recipeId }) { r ->
                        if (grid) {
                            RecipeCard(r.title, r.imageKey, r.thumbnail, columns, r.sample, r.generated) { onOpen(r.recipeId) }
                        } else {
                            Column {
                                RecipeRow(r.title, r.subtitle, r.needsReview, r.imageKey, r.thumbnail, r.sample, r.generated) { onOpen(r.recipeId) }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
            if (showColumn) {
                VerticalDivider()
                TagColumn(
                    used = used,
                    selected = activeTags,
                    collapsed = foldedCategories,
                    onToggle = { id -> selectedTags = if (id in activeTags) activeTags - id else activeTags + id },
                    onFold = { name -> flippedCategories = if (name in flippedCategories) flippedCategories - name else flippedCategories + name },
                    onClear = { selectedTags = emptySet() },
                    onManage = onTags,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
        if (tagPopup && !wide) {
            TagFilterPopup(
                used = used,
                selected = activeTags,
                collapsed = foldedCategories,
                onToggle = { id -> selectedTags = if (id in activeTags) activeTags - id else activeTags + id },
                onFold = { name -> flippedCategories = if (name in flippedCategories) flippedCategories - name else flippedCategories + name },
                onClear = { selectedTags = emptySet() },
                onManage = { tagPopup = false; onTags() },
                onDismiss = { tagPopup = false },
            )
        }
    }
}

/**
 * The phone's "⋮" menu: new recipe, the sort order (the current one checked), settings and, signed in, "Dodaj
 * domownika/urządzenie" ([onAddDevice], null hides it) and below it "Wyślij opinię" ([onFeedback], null hides it).
 */
@Composable
private fun PhoneMenu(
    sort: RecipeSort,
    onSort: (RecipeSort) -> Unit,
    onNewRecipe: () -> Unit,
    onSettings: () -> Unit,
    onAddDevice: (() -> Unit)?,
    onFeedback: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.menu_more)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.new_recipe)) },
                leadingIcon = { Icon(Icons.Default.Add, null) },
                onClick = { open = false; onNewRecipe() },
            )
            HorizontalDivider()
            Text(stringResource(R.string.sort_label), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            listOf(RecipeSort.ADDED to R.string.sort_added, RecipeSort.TITLE to R.string.sort_title).forEach { (s, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    leadingIcon = { RadioButton(selected = sort == s, onClick = null) },
                    onClick = { open = false; onSort(s) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.settings)) },
                leadingIcon = { Icon(Icons.Default.Settings, null) },
                onClick = { open = false; onSettings() },
            )
            onAddDevice?.let { add ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_pair_add)) },
                    leadingIcon = { Icon(Icons.Default.PersonAdd, null) },
                    onClick = { open = false; add() },
                )
            }
            onFeedback?.let { feedback ->
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.feedback_menu)) },
                    leadingIcon = { Icon(Icons.Default.Feedback, null) },
                    onClick = { open = false; feedback() },
                )
            }
        }
    }
}

@Composable
fun RecipeRow(
    title: String?,
    subtitle: String?,
    needsReview: Boolean,
    imageKey: Any,
    thumbnail: (suspend (ImageCache) -> File?)?,
    sample: Boolean = false,
    generated: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            val image = thumbnail?.let { cachedImage(imageKey, 200, it) }
            if (image != null) {
                Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (generated) AiChip(compact = true)
            } else Icon(Icons.Default.Restaurant, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title ?: stringResource(R.string.untitled), style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                if (sample) stringResource(R.string.sample_badge) else subtitle,
                if (needsReview) stringResource(R.string.needs_review) else null,
            )
            if (meta.isNotEmpty()) {
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Grid layout: the photo takes most of the card, the title below it. */
@Composable
private fun RecipeCard(
    title: String?,
    imageKey: Any,
    thumbnail: (suspend (ImageCache) -> File?)?,
    columns: Int,
    sample: Boolean,
    generated: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(shape).clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (columns == 1) 3f / 2f else 1f).clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val image = thumbnail?.let { cachedImage(imageKey, if (columns == 1) 900 else 500, it) }
            if (image != null) {
                Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (generated) AiChip(compact = columns >= 3)
            } else Icon(Icons.Default.Restaurant, null, Modifier.size(if (columns == 1) 64.dp else 40.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            title ?: stringResource(R.string.untitled),
            Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            style = if (columns >= 3) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (sample) {
            Text(stringResource(R.string.sample_badge), Modifier.padding(start = 4.dp, bottom = 4.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A row of the recipe list: a cached recipe or a search hit (plus its cached recipe, if any). */
private class ListRow(
    val recipeId: String,
    val title: String?,
    val subtitle: String?,
    val needsReview: Boolean,
    val imageKey: Any,
    val thumbnail: suspend (ImageCache) -> File?,
    val sample: Boolean = false,
    val generated: Boolean = false,
) {
    constructor(r: CachedRecipe) : this(r.recipeId, r.title, r.sourceSummary, r.needsReview,
        r.imageKey, { recipeImage(r, it) }, r.sample, r.thumbnailGenerated)

    constructor(h: SearchHit, cached: CachedRecipe?) : this(h.recipeId, h.title ?: cached?.title, h.sourceSummary ?: cached?.sourceSummary,
        cached?.needsReview == true, cached?.imageKey ?: h.thumbnailBlob ?: h.recipeId,
        { images -> cached?.let { recipeImage(it, images) } ?: h.thumbnailBlob?.let { images.blob(it) } }, cached?.sample == true,
        cached?.thumbnailGenerated ?: (h.thumbnailBlob != null && h.thumbnailKind == "generated"))
}

/**
 * The blob thumbnail (the server's copy of `images[0]`, or a photo / screenshot of the capture), else `images[0]`
 * itself. The blob goes first: it survives the page changing or dropping its photo. After a photo edit the server
 * copies the new URL within about a minute and the recipe comes again in the sync feed.
 */
internal suspend fun recipeImage(r: CachedRecipe, images: ImageCache): File? =
    r.thumbnailBlob?.let { images.blob(it) }
        ?: r.imageUrl?.let { url -> RecipePhoto.blobOf(url)?.let { images.blob(it) } ?: images.url(url) }

@Composable
internal fun cachedImage(key: Any, maxWidth: Int, load: suspend (ImageCache) -> File?): ImageBitmap? {
    val images = LocalContext.current.container.images
    // the width is a key too: switching the list layout reuses the composable and needs a sharper (or smaller) decode
    val bitmap by produceState<ImageBitmap?>(null, key, maxWidth) {
        value = load(images)?.let { f -> withContext(Dispatchers.IO) { decodeSampled(f, maxWidth) } }
    }
    return bitmap
}

/** Decodes [file] at the smallest power-of-two sample that keeps at least [maxWidth] px. */
fun decodeSampled(file: File, maxWidth: Int): ImageBitmap? = runCatching {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, o)
    var s = 1
    while (o.outWidth / (s * 2) >= maxWidth) s *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
}.getOrNull()

/**
 * One recipe from the cache (works offline), refreshed with a conditional GET. Deleted / merged recipes leave the
 * cache; a merged one offers its target.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipeDetailScreen(
    recipeId: String,
    onBack: () -> Unit,
    onOpenRecipe: (String) -> Unit,
    onTags: () -> Unit = {},
    onStats: () -> Unit = {},
    actions: @Composable (CachedRecipe) -> Unit = {},
    /** Preview mode: a saving action (tags) opens the account gate. */
    onGate: () -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    val all by container.recipes.recipes.collectAsStateWithLifecycle()
    val cached = all.firstOrNull { it.recipeId == recipeId }
    val uri = LocalUriHandler.current
    var note by remember { mutableStateOf<String?>(null) }
    var mergedInto by remember { mutableStateOf(container.recipes.redirect(recipeId)) }
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val layout = settings.detailLayout(windowSizeDp().width.value >= WIDE_SCREEN_DP)
    val catalog by container.tags.catalog.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var reportComment by remember { mutableStateOf("") }
    var reportSending by remember { mutableStateOf(false) }
    // "Report illustration" (Google Play: AI content reportable in the app); the server mails the admin
    fun sendReport() = scope.launch {
        val client = container.backend() ?: return@launch
        reportSending = true
        val r = client.reportDishImage(recipeId, reportComment)
        reportSending = false
        reporting = false
        note = when {
            r is ApiResult.Ok -> resources.getString(R.string.recipe_report_image_sent)
            r is ApiResult.Failed && r.error == ApiErrors.NO_DISH_IMAGE -> resources.getString(R.string.recipe_report_image_none)
            r is ApiResult.Failed && r.error == ApiErrors.TOO_MANY_REPORTS -> resources.getString(R.string.recipe_report_image_limit)
            r is ApiResult.Failed && isMissingRoute(r) -> resources.getString(R.string.recipe_report_image_unsupported)
            else -> apiErrorText(context, r)
        }
        if (r is ApiResult.Ok) reportComment = ""
    }
    // tags are assigned without the edit lock, online only
    fun saveTags(tags: List<String>) = scope.launch {
        picking = false
        val client = container.backend() ?: return@launch
        when (val r = client.setRecipeTags(recipeId, tags)) {
            is ApiResult.Ok -> {
                container.recipes.setTags(recipeId, r.value.tags)
                note = resources.getString(R.string.tags_saved)
            }
            is ApiResult.Failed -> note = if (r.error == ApiErrors.UNKNOWN_TAG) {
                container.tags.refresh(client)
                resources.getString(R.string.tag_unknown)
            } else if (isMissingRoute(r)) resources.getString(R.string.tags_unsupported)
            else apiErrorText(context, r)
            else -> note = apiErrorText(context, r)
        }
    }
    LaunchedEffect(recipeId) {
        val client = container.backend() ?: return@LaunchedEffect
        // no ETag: it names the head revision, not the edit lock, so a 304 hid a lock taken since the last sync
        when (val r = client.recipe(recipeId)) {
            is ApiResult.Ok -> container.recipes.putDetail(r.value)
            ApiResult.NotModified -> {}
            is ApiResult.Failed -> if (r.code == 410) {
                val target = if (r.error == ApiErrors.RECIPE_MERGED) r.details.firstNotNullOfOrNull { UUID.find(it)?.value } else null
                container.recipes.remove(recipeId, target)
                mergedInto = target
                note = resources.getString(if (r.error == ApiErrors.RECIPE_MERGED) R.string.recipe_merged else R.string.recipe_deleted)
            } else note = apiErrorText(context, r)
            is ApiResult.Retry -> note = if (cached != null) resources.getString(R.string.recipe_offline) else apiErrorText(context, r)
            else -> note = apiErrorText(context, r)
        }
    }
    // While someone edits, look again now and then (without the ETag: the lock is not part of it), so the banner goes
    // when the other device saves or gives up (PAIR-2).
    val locked = cached?.lock != null
    LaunchedEffect(recipeId, locked) {
        while (locked) {
            delay(LOCK_RECHECK_MS)
            val client = container.backend() ?: return@LaunchedEffect
            (client.recipe(recipeId, null) as? ApiResult.Ok)?.let { container.recipes.putDetail(it.value) }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(cached?.title ?: stringResource(R.string.untitled), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    // only recipes that came from a web page have urls (text / photos / PDF / manual have none)
                    cached?.urls?.firstOrNull { it.startsWith("http") }?.let { url ->
                        IconButton(onClick = { runCatching { uri.openUri(url) } }) {
                            Icon(Icons.Default.OpenInBrowser, stringResource(R.string.open_in_browser))
                        }
                    }
                    if (cached != null && settings.hasBackend) {
                        IconButton(onClick = { if (settings.signedIn && !cached.bundled) picking = true else onGate() }) {
                            Icon(Icons.AutoMirrored.Default.Label, stringResource(R.string.tags_edit))
                        }
                    }
                    // shows the current layout; each tap takes the next one and is remembered (the only place to choose it)
                    IconButton(onClick = { container.settings.update { it.copy(detailLayout = layout.next) } }) {
                        Icon(layout.icon, stringResource(R.string.detail_layout_next))
                    }
                    cached?.let { actions(it) }
                },
            )
        },
        containerColor = if (cached != null) recipePageColor(settings.detailThemed) else MaterialTheme.colorScheme.background,
    ) { padding ->
        @Composable
        fun ColumnScope.status() {
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            mergedInto?.let { target ->
                TextButton(onClick = { onOpenRecipe(target) }) { Text(stringResource(R.string.recipe_open_merged)) }
            }
            if (cached == null && note == null && mergedInto == null) Text(stringResource(R.string.loading))
            if (cached?.bundled == true) Banner(stringResource(R.string.sample_bundled_note))
            if (cached?.needsReview == true) Banner(stringResource(R.string.recipe_needs_review))
            cached?.lock?.takeUnless { lockExpired(it) }?.lockedBy?.let { Banner(stringResource(R.string.edit_locked_by, it)) }
            if (cached != null) TagChips(cached.tags, catalog)
        }
        // [color]: the recipe cards' text color (fixed light colors in the kitchen look, also in the dark theme)
        @Composable
        fun ColumnScope.tools(color: Color = Color.Unspecified) {
            if (cached != null && (cached.sourceSummary != null || cached.urls.isNotEmpty())) {
                Text(stringResource(R.string.recipe_source), style = MaterialTheme.typography.titleMedium, color = color)
                cached.sourceSummary?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = color) }
                cached.urls.forEach { url ->
                    Text(url, style = MaterialTheme.typography.bodySmall, color = color,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { runCatching { uri.openUri(url) } })
                }
            }
            if (cached?.thumbnailGenerated == true && settings.hasBackend) {
                TextButton(onClick = { if (settings.signedIn && !cached.bundled) reporting = true else onGate() }) {
                    Text(stringResource(R.string.recipe_report_image), color = color)
                }
            }
            if (!settings.hasBackend || !settings.signedIn || cached?.bundled == true) return
            // no "read again with AI" here (user, 2026-12-02): a recipe exists, so the reading worked; another one
            // costs money and changes nothing. A failed reading is retried from "Czeka na Ciebie".
            TextButton(onClick = onStats) { Text(stringResource(R.string.stats_title), color = color) }
        }
        if (reporting) {
            AlertDialog(
                onDismissRequest = { if (!reportSending) reporting = false },
                title = { Text(stringResource(R.string.recipe_report_image_title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(R.string.recipe_report_image_text))
                        OutlinedTextField(reportComment, { reportComment = it.take(500) },
                            label = { Text(stringResource(R.string.recipe_report_image_hint)) },
                            minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = {
                    TextButton(onClick = { sendReport() }, enabled = !reportSending) { Text(stringResource(R.string.send)) }
                },
                dismissButton = {
                    TextButton(onClick = { reporting = false }, enabled = !reportSending) { Text(stringResource(R.string.cancel)) }
                },
            )
        }
        if (picking && cached != null) {
            TagPickerDialog(catalog, cached.tags, onDismiss = { picking = false },
                onManage = { picking = false; onTags() }, onConfirm = ::saveTags)
        }
        if (cached != null) {
            val recipe = remember(cached.recipe) { cached.content() }
            Box(Modifier.fillMaxSize().padding(padding)) {
                TabletRecipeView(cached, recipe, layout, settings.detailThemed, banners = { status() }, footer = { tools(it) },
                    textSize = settings.detailTextSize,
                    onTextSize = { size -> container.settings.update { it.copy(detailTextSize = size) } })
            }
            return@Scaffold
        }
        // nothing cached (yet): loading, deleted or merged
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            status()
        }
    }
}

private val DetailLayout.icon get() = when (this) {
    DetailLayout.TITLE_BESIDE_PHOTO -> Icons.AutoMirrored.Default.ViewQuilt
    DetailLayout.TITLE_ABOVE_PHOTO -> Icons.Default.ViewStream
}

private val UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

@Composable
fun Banner(text: String) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(text, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodyMedium)
    }
}

private const val LOCK_RECHECK_MS = 20_000L

/** The lease ended (the server keeps no expired lock; the cache may). */
private fun lockExpired(lock: com.gatar.recipedealer.api.LockInfo) =
    lock.expiresAt?.let { runCatching { java.time.Instant.parse(it).isBefore(java.time.Instant.now()) }.getOrNull() } == true
