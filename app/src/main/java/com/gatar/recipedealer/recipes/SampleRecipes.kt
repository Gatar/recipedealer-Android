package com.gatar.recipedealer.recipes

import com.gatar.recipedealer.api.ApiJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * The sample pack bundled in the app: shown in preview mode before a login (accounts plan §3), read only, in the
 * app's language: [ASSET] for Polish, [ASSET_EN] (the same dishes in British English) for every other language, both
 * byte-identical copies of the backend's `resources/samples/`. A new household gets the server's current pack instead
 * (same language rule, from `language` in `POST /v1/auth/sessions`), which may differ from this release's copy.
 */
object SampleRecipes {
    const val ID_PREFIX = "sample-"
    const val ASSET = "samples/starter.json"
    const val ASSET_EN = "samples/starter-en.json"

    /** The pack for the app's language ([java.util.Locale.getDefault] follows the app language picker). */
    fun assetFor(language: String): String = if (language == "pl") ASSET else ASSET_EN

    /** The `recipe.language` of the samples in a cache, null when none are bundled ones. */
    fun languageOf(recipes: List<CachedRecipe>): String? =
        recipes.firstOrNull { it.bundled }?.let { (it.recipe["language"] as? JsonPrimitive)?.content }

    /**
     * The dish sketches of the packs' recipes (by title, Polish and English), byte-identical to the backend's
     * starter catalog (`resources/dish-catalog/images/`), so the server's copy of the samples shows the same blob
     * after a login.
     */
    val IMAGES = mapOf(
        "Naleśniki z twarogiem" to "samples/images/crepes-with-sweet-cheese.webp",
        "Zupa pomidorowa z ryżem" to "samples/images/tomato-soup.webp",
        "Placki ziemniaczane" to "samples/images/potato-pancakes.webp",
        "Szybka szarlotka" to "samples/images/apple-pie.webp",
        "Crêpes with sweet cheese filling" to "samples/images/crepes-with-sweet-cheese.webp",
        "Tomato soup with rice" to "samples/images/tomato-soup.webp",
        "Potato pancakes" to "samples/images/potato-pancakes.webp",
        "Quick apple pie" to "samples/images/apple-pie.webp",
    )

    /**
     * The pack's recipes as cache entries `sample-1`, `sample-2`, … (in the pack's order); [sketches] maps a title to
     * the SHA-256 of its sketch already stored in the image cache (shown as a generated thumbnail).
     */
    fun parse(json: String, sketches: Map<String, String> = emptyMap()): List<CachedRecipe> {
        val recipes = ApiJson.parseToJsonElement(json).jsonObject["recipes"] as? JsonArray ?: return emptyList()
        return recipes.mapIndexedNotNull { i, element ->
            val recipe = element as? JsonObject ?: return@mapIndexedNotNull null
            if ((recipe["title"] as? JsonPrimitive)?.content.isNullOrBlank()) return@mapIndexedNotNull null
            val sketch = sketches[(recipe["title"] as? JsonPrimitive)?.content]
            CachedRecipe(recipeId = "$ID_PREFIX${i + 1}", updatedAt = "", recipe = recipe, sample = true,
                thumbnailBlob = sketch, thumbnailKind = sketch?.let { "generated" })
        }
    }
}
