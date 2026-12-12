package com.gatar.recipedealer.recipes

import com.gatar.recipedealer.api.ApiJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * The sample pack bundled in the app (`assets/samples/starter.json`, a byte-identical copy of the backend's
 * `resources/samples/starter.json`): shown in preview mode before a login (accounts plan §3), read only. A new
 * household gets the server's current pack instead, which may differ from this release's copy.
 */
object SampleRecipes {
    const val ID_PREFIX = "sample-"
    const val ASSET = "samples/starter.json"

    /**
     * The dish sketches of the pack's recipes (by title), byte-identical to the backend's starter catalog
     * (`resources/dish-catalog/images/`), so the server's copy of the samples shows the same blob after a login.
     */
    val IMAGES = mapOf(
        "Naleśniki z twarogiem" to "samples/images/crepes-with-sweet-cheese.webp",
        "Zupa pomidorowa z ryżem" to "samples/images/tomato-soup.webp",
        "Placki ziemniaczane" to "samples/images/potato-pancakes.webp",
        "Szybka szarlotka" to "samples/images/apple-pie.webp",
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
