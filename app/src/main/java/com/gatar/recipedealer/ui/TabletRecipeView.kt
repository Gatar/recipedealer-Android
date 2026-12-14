package com.gatar.recipedealer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gatar.recipedealer.R
import com.gatar.recipedealer.model.Group
import com.gatar.recipedealer.model.Recipe
import com.gatar.recipedealer.recipes.CachedRecipe
import com.gatar.recipedealer.recipes.RecipeDiff
import com.gatar.recipedealer.settings.DetailLayout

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
 * kitchen look.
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
) {
    val wide = windowSizeDp().width >= 600.dp
    val colors = if (!themed) KitchenColors else MaterialTheme.colorScheme.let {
        CardColors(it.background, it.surfaceContainerHigh, it.onSurface, it.onSurfaceVariant, it.tertiaryContainer)
    }
    CompositionLocalProvider(LocalCardColors provides colors) { Column(
        Modifier.fillMaxSize().background(colors.page).verticalScroll(scroll).padding(Gap),
        verticalArrangement = Arrangement.spacedBy(Gap),
    ) {
        banners()
        when (layout) {
            DetailLayout.TITLE_BESIDE_PHOTO -> {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gap)) {
                    // a narrow column (this layout on a phone) would break the title inside words
                    TitleCard(cached, recipe, large = wide, Modifier.weight(1f).fillMaxHeight(), marks?.title.orEmpty())
                    PhotoCard(cached, Modifier.weight(2f))
                }
                IngredientsCard(recipe, Modifier.fillMaxWidth(), marks?.ingredients)
            }
            DetailLayout.TITLE_ABOVE_PHOTO -> {
                TitleCard(cached, recipe, large = true, Modifier.fillMaxWidth(), marks?.title.orEmpty())
                PhotoCard(cached, Modifier.fillMaxWidth())
                IngredientsCard(recipe, Modifier.fillMaxWidth(), marks?.ingredients)
            }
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
    } }
}

/** [large]: the tablet's big title; small in the narrow 1/3 column on a phone. */
@Composable
private fun TitleCard(cached: CachedRecipe, recipe: Recipe, large: Boolean, modifier: Modifier, marks: List<IntRange>) {
    Card(modifier) {
        val wide = windowSizeDp().width >= 600.dp
        val titleStyle = when {
            large && wide -> MaterialTheme.typography.headlineLarge
            large -> MaterialTheme.typography.headlineSmall
            else -> MaterialTheme.typography.titleMedium
        }
        Text(marked(cached.title ?: stringResource(R.string.untitled), marks), style = titleStyle, fontWeight = FontWeight.SemiBold, color = Ink)
        val meta = listOfNotNull(
            recipe.servings?.text?.let { "Porcje: $it" },
            recipe.times.prepMinutes?.let { "Przygotowanie: $it min" },
            recipe.times.cookMinutes?.let { "Gotowanie: $it min" },
            recipe.times.totalMinutes?.let { "Razem: $it min" },
        )
        val metaStyle = if (wide) MaterialTheme.typography.titleMedium
            else if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall
        meta.forEach { Text(it, style = metaStyle, color = InkMuted) }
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
            Text(it, style = MaterialTheme.typography.titleLarge, color = Ink, modifier = Modifier.padding(top = 6.dp))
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
    Text(marked(text, marks, prefix), style = MaterialTheme.typography.bodyLarge, color = Ink)
}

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
