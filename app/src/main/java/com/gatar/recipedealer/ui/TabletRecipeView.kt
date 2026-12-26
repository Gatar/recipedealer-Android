package com.gatar.recipedealer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.gatar.recipedealer.ui.icons.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gatar.recipedealer.R
import com.gatar.recipedealer.model.Group
import com.gatar.recipedealer.model.Recipe
import com.gatar.recipedealer.recipes.CachedRecipe
import com.gatar.recipedealer.recipes.RecipeDiff
import com.gatar.recipedealer.settings.DetailLayout
import com.gatar.recipedealer.settings.DetailTextSize

/** Colors of the recipe cards: the kitchen look or the color theme's ([AppSettings.detailThemed]). */
/** [mark]: behind text that differs from the other version in the comparison. */
private data class CardColors(val page: Color, val card: Color, val ink: Color, val muted: Color, val mark: Color)

// Kitchen look: always white with dark text on ecru cards, also in the dark theme (read from a distance).
private val KitchenColors = CardColors(Color.White, Color(0xFFF3EEDC), Color(0xFF2B2622), Color(0xFF6B6157), Color(0xFFFFE08A))

private val LocalCardColors = staticCompositionLocalOf { KitchenColors }
private val Ink @Composable get() = LocalCardColors.current.ink
private val InkMuted @Composable get() = LocalCardColors.current.muted

/** The page behind the recipe cards, also the Scaffold's container color. */
@Composable
fun recipePageColor(themed: Boolean) = if (themed) MaterialTheme.colorScheme.background else KitchenColors.page
private val CardShape = RoundedCornerShape(20.dp)
/** Larger than the corner radius: text and the photo never reach the rounded corners. */
private val CardPadding = 24.dp
private val Gap = 20.dp

/**
 * Recipe detail on cards in one of the [DetailLayout]s (the icon on the detail and the settings choose): title beside
 * the photo (1/3 + 2/3) or one column; the rest at full width. [themed]: the color theme's colors instead of the
 * kitchen look. Two fingers change the [textSize] ([onTextSize]).
 */
@Composable
fun TabletRecipeView(
    cached: CachedRecipe,
    recipe: Recipe,
    layout: DetailLayout,
    themed: Boolean,
    banners: @Composable ColumnScope.() -> Unit,
    footer: @Composable ColumnScope.(textColor: Color) -> Unit = {},
    /** The comparison: text that differs from the other version, highlighted. */
    marks: RecipeDiff.Marks? = null,
    /** The comparison shares one scroll between both versions, so a switch keeps the place. */
    scroll: ScrollState = rememberScrollState(),
    textSize: DetailTextSize = DetailTextSize.NORMAL,
    /** A pinch chose another [textSize]; null = no pinch. */
    onTextSize: ((DetailTextSize) -> Unit)? = null,
) {
    val wide = windowSizeDp().width >= 600.dp
    val colors = if (!themed) KitchenColors else MaterialTheme.colorScheme.let {
        CardColors(it.background, it.surfaceContainerHigh, it.onSurface, it.onSurfaceVariant, it.tertiaryContainer)
    }
    val anchors = remember { TextAnchors() }
    val currentOnTextSize by rememberUpdatedState(onTextSize)
    // ahead of [textSize] until the next composition: a fast pinch makes two steps within one frame
    var target by remember(textSize) { mutableStateOf(textSize) }
    var pinches by remember { mutableIntStateOf(0) }
    val onPinch by rememberUpdatedState { step: Int, y: Float ->
        val size = target.step(step)
        if (size != target) {
            target = size
            pinches++
            anchors.hold(y)
            currentOnTextSize?.invoke(size)
        }
    }
    // the text under the fingers stays where it was while everything above it grows or shrinks
    LaunchedEffect(textSize, pinches) {
        withFrameNanos { } // the new size is laid out
        anchors.shift()?.let { scroll.scrollBy(it) }
    }
    val pinch = if (onTextSize != null) Modifier.pinchSteps { step, y -> onPinch(step, y) } else Modifier
    MaterialTheme(typography = MaterialTheme.typography.scaledFor(textSize)) {
    CompositionLocalProvider(LocalCardColors provides colors, LocalTextAnchors provides anchors) { Column(
        Modifier.fillMaxSize().background(colors.page).then(pinch).onGloballyPositioned { anchors.viewport = it }
            .verticalScroll(scroll).padding(Gap),
        verticalArrangement = Arrangement.spacedBy(Gap),
    ) {
        banners()
        when (layout) {
            DetailLayout.TITLE_BESIDE_PHOTO -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                // the 1/3 column (narrow on a phone) must hold every word of the title and the times whole: when one
                // does not fit, the title goes above the photo instead of breaking inside the word
                val column = (maxWidth - Gap) / 3 - CardPadding * 2
                if (titleFits(cached, recipe, large = wide, column)) Column(verticalArrangement = Arrangement.spacedBy(Gap)) {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                        TitleCard(cached, recipe, large = wide, Modifier.weight(1f).fillMaxHeight(), marks?.title.orEmpty())
                        PhotoCard(cached, Modifier.weight(2f))
                    }
                    IngredientsCard(recipe, Modifier.fillMaxWidth(), marks?.ingredients)
                } else Column(verticalArrangement = Arrangement.spacedBy(Gap)) {
                    TitleAbovePhoto(cached, recipe, marks)
                }
            }
            DetailLayout.TITLE_ABOVE_PHOTO -> TitleAbovePhoto(cached, recipe, marks)
        }
        if (recipe.stepGroups.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                CardTitle(stringResource(R.string.section_steps))
                Groups(recipe.stepGroups, marks?.steps) { i, item -> "${i + 1}.  $item" }
            }
        }
        if (recipe.notes.isNotEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                CardTitle(stringResource(R.string.notes_title))
                recipe.notes.forEachIndexed { i, note -> MarkedText("•  ", note, marks?.notes?.getOrNull(i).orEmpty()) }
            }
        }
        footer(InkMuted)
    } } }
}

/** Where the ingredients, steps and notes are, to keep the one under the fingers in place when the text size changes. */
private class TextAnchors {
    var viewport: LayoutCoordinates? = null
    val texts = mutableMapOf<Any, LayoutCoordinates>()
    private var held: Pair<Any, Float>? = null

    private fun top(key: Any): Float? {
        val view = viewport?.takeIf { it.isAttached } ?: return null
        val text = texts[key]?.takeIf { it.isAttached } ?: return null
        return view.localPositionOf(text, Offset.Zero).y
    }

    /** Remembers the last text that starts above [y] (or the first one below it, when it is on the screen). */
    fun hold(y: Float) {
        if (held != null) return // a second step before the first one was laid out
        val tops = texts.keys.mapNotNull { key -> top(key)?.let { key to it } }
        val height = viewport?.size?.height ?: 0
        held = tops.filter { it.second <= y }.maxByOrNull { it.second }
            ?: tops.minByOrNull { it.second }?.takeIf { it.second < height }
    }

    /** How far the held text moved since [hold]; null when nothing is held. */
    fun shift(): Float? {
        val (key, before) = held ?: return null
        held = null
        return top(key)?.let { it - before }
    }
}

private val LocalTextAnchors = staticCompositionLocalOf<TextAnchors?> { null }

@Composable
private fun ColumnScope.TitleAbovePhoto(cached: CachedRecipe, recipe: Recipe, marks: RecipeDiff.Marks?) {
    TitleCard(cached, recipe, large = true, Modifier.fillMaxWidth(), marks?.title.orEmpty())
    PhotoCard(cached, Modifier.fillMaxWidth())
    IngredientsCard(recipe, Modifier.fillMaxWidth(), marks?.ingredients)
}

@Composable
private fun titleStyle(large: Boolean): TextStyle {
    val wide = windowSizeDp().width >= 600.dp
    return when {
        large && wide -> MaterialTheme.typography.headlineLarge
        large -> MaterialTheme.typography.headlineSmall
        else -> MaterialTheme.typography.titleMedium
    }.copy(fontWeight = FontWeight.SemiBold)
}

@Composable
private fun metaStyle(large: Boolean): TextStyle {
    val wide = windowSizeDp().width >= 600.dp
    return if (wide) MaterialTheme.typography.titleMedium
        else if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall
}

@Composable
private fun metaLines(recipe: Recipe) = listOfNotNull(
    // isolated: "2 porcje" after an Arabic label read "porcje 2"
    recipe.servings?.text?.let { stringResource(R.string.meta_servings, "\u2068$it\u2069") },
    recipe.times.prepMinutes?.let { stringResource(R.string.meta_prep, it) },
    recipe.times.cookMinutes?.let { stringResource(R.string.meta_cook, it) },
    recipe.times.totalMinutes?.let { stringResource(R.string.meta_total, it) },
)

/** Every word of the title and of the meta lines fits [width] on one line (no break inside a word). */
@Composable
private fun titleFits(cached: CachedRecipe, recipe: Recipe, large: Boolean, width: Dp): Boolean {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val limit = with(density) { width.toPx() }
    fun fits(lines: List<String>, style: TextStyle) = lines.flatMap { it.split(Regex("\\s+")) }.filter { it.isNotEmpty() }
        .all { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width <= limit }
    return fits(listOf(cached.title ?: stringResource(R.string.untitled)), titleStyle(large)) &&
        fits(metaLines(recipe), metaStyle(large))
}

/** [large]: the tablet's big title; small in the narrow 1/3 column on a phone. */
@Composable
private fun TitleCard(cached: CachedRecipe, recipe: Recipe, large: Boolean, modifier: Modifier, marks: List<IntRange>) {
    Card(modifier) {
        Text(marked(cached.title ?: stringResource(R.string.untitled), marks), style = titleStyle(large).byContent(), color = Ink,
            modifier = Modifier.fillMaxWidth())
        val metaStyle = metaStyle(large)
        metaLines(recipe).forEach { Text(it, style = metaStyle, color = InkMuted) }
    }
}

@Composable
private fun PhotoCard(cached: CachedRecipe, modifier: Modifier) {
    Card(modifier) {
        val image = cachedImage(cached.imageKey, 1600) { recipeImage(cached, it) }
        val photo = Modifier.fillMaxWidth().aspectRatio(3f / 2f).clip(RoundedCornerShape(12.dp))
        if (image != null) Box(photo) {
            Image(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            if (cached.thumbnailGenerated) AiChip()
        }
        else Box(photo.background(LocalCardColors.current.page.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Restaurant, null, Modifier.size(64.dp), tint = InkMuted)
        }
    }
}

@Composable
private fun IngredientsCard(recipe: Recipe, modifier: Modifier, marks: List<List<IntRange>>?) {
    if (recipe.ingredientGroups.isEmpty()) return
    Card(modifier) {
        CardTitle(stringResource(R.string.section_ingredients))
        Groups(recipe.ingredientGroups, marks) { _, item -> "•  $item" }
    }
}

@Composable
private fun Card(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.clip(CardShape).background(LocalCardColors.current.card).padding(CardPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
private fun CardTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = Ink)
}

/** [marks]: per item across all groups in order ([RecipeDiff.Marks] flattens the groups the same way). */
@Composable
private fun Groups(groups: List<Group>, marks: List<List<IntRange>>?, line: (Int, String) -> String) {
    var flat = 0
    groups.forEach { g ->
        g.name?.let {
            Text(it, style = MaterialTheme.typography.titleLarge.byContent(), color = Ink,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        g.items.forEachIndexed { i, item ->
            val full = line(i, item)
            MarkedText(full.removeSuffix(item), item, marks?.getOrNull(flat).orEmpty())
            flat++
        }
    }
}

@Composable
private fun MarkedText(prefix: String, text: String, marks: List<IntRange>) {
    val anchors = LocalTextAnchors.current
    val key = remember { Any() }
    DisposableEffect(anchors) { onDispose { anchors?.texts?.remove(key) } }
    Text(marked(text, marks, prefix), style = MaterialTheme.typography.bodyLarge.byContent(), color = Ink,
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { anchors?.texts?.set(key, it) })
}

/**
 * The recipe's own text runs in its own direction, not the app's: a Polish ingredient in the Arabic UI read
 * "g mielonej wieprzowiny 300 – 250 •" (D1-9). Compose's default follows the layout direction. Such texts fill the
 * width, so every line of a recipe aligns the same way (a short line sat at the layout's start, a wrapped one at
 * the text's).
 */
private fun TextStyle.byContent() = copy(textDirection = TextDirection.Content)

/** [text] after [prefix], with the [marks] (ranges in [text]) on the mark color. */
@Composable
private fun marked(text: String, marks: List<IntRange>, prefix: String = ""): AnnotatedString {
    val mark = SpanStyle(background = LocalCardColors.current.mark)
    return buildAnnotatedString {
        append(prefix)
        append(text)
        marks.forEach { r ->
            val start = prefix.length + r.first.coerceIn(0, text.length)
            val end = prefix.length + (r.last + 1).coerceIn(0, text.length)
            if (end > start) addStyle(mark, start, end)
        }
    }
}
