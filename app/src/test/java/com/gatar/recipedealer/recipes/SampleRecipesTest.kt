package com.gatar.recipedealer.recipes

import com.gatar.recipedealer.api.SyncItem
import com.gatar.recipedealer.settings.AppSettings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Preview mode (accounts plan §3): the bundled sample pack, its place in the cache and the welcome rules. */
class SampleRecipesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val pack = File("src/main/assets/${SampleRecipes.ASSET}").readText()
    private val packEn = File("src/main/assets/${SampleRecipes.ASSET_EN}").readText()

    @Test fun bundledPackParsesIntoReadOnlySamples() {
        val samples = SampleRecipes.parse(pack)
        assertEquals(4, samples.size)
        assertTrue(samples.all { it.sample && it.bundled })
        assertEquals("Placki ziemniaczane", samples[2].title)
        samples.forEach { assertTrue(it.content().ingredientGroups.isNotEmpty()) }
    }

    @Test fun englishPackHasTheSameDishesInEnglish() {
        val pl = SampleRecipes.parse(pack)
        val en = SampleRecipes.parse(packEn)
        assertEquals(pl.size, en.size)
        assertEquals("Potato pancakes", en[2].title)
        pl.zip(en).forEach { (p, e) ->
            assertEquals(SampleRecipes.IMAGES[p.title], SampleRecipes.IMAGES[e.title])
            assertEquals(p.recipe["times"], e.recipe["times"])
            assertEquals(p.content().ingredientGroups.map { it.items.size }, e.content().ingredientGroups.map { it.items.size })
            assertEquals(p.content().stepGroups.map { it.items.size }, e.content().stepGroups.map { it.items.size })
        }
        assertEquals("pl", SampleRecipes.languageOf(pl))
        assertEquals("en", SampleRecipes.languageOf(en))
    }

    @Test fun packFollowsTheAppLanguageWithEnglishAsFallback() {
        assertEquals(SampleRecipes.ASSET, SampleRecipes.assetFor("pl"))
        assertEquals(SampleRecipes.ASSET_EN, SampleRecipes.assetFor("en"))
        assertEquals(SampleRecipes.ASSET_EN, SampleRecipes.assetFor("de"))
    }

    @Test fun aLanguageChangeSwapsOnlyBundledSamples() {
        val cache = RecipeCache(File(tmp.newFolder("r"), "recipes.json"))
        cache.seedBundledSamples(SampleRecipes.parse(pack))
        cache.seedBundledSamples(SampleRecipes.parse(packEn))
        assertEquals("Potato pancakes", cache.recipes.value[2].title)
        // the household's own recipes are never replaced
        val recipe = JsonObject(mapOf("title" to JsonPrimitive("Szybka szarlotka")))
        cache.apply(listOf(SyncItem("0193a000-0000-7000-8000-000000000001", "2026-12-11T10:00:00Z", recipe = recipe, sample = true)), "c")
        cache.seedBundledSamples(SampleRecipes.parse(pack))
        assertTrue(cache.recipes.value.any { it.title == "Potato pancakes" })
        assertFalse(cache.recipes.value.any { it.title == "Placki ziemniaczane" })
    }

    @Test fun bundledPacksAreTheBackendsCopies() {
        listOf(SampleRecipes.ASSET to pack, SampleRecipes.ASSET_EN to packEn).forEach { (asset, text) ->
            val backend = File("../../RecipeDealerBE-PoC/src/main/resources/$asset")
            if (backend.exists()) assertEquals(asset, backend.readText(), text)
        }
    }

    @Test fun everySampleHasASketchIdenticalToTheBackendCatalog() {
        val titles = (SampleRecipes.parse(pack) + SampleRecipes.parse(packEn)).map { it.title }
        assertEquals(titles.toSet(), SampleRecipes.IMAGES.keys)
        SampleRecipes.IMAGES.values.forEach { asset ->
            val bundled = File("src/main/assets/$asset")
            assertTrue(asset, bundled.exists())
            val backend = File("../../RecipeDealerBE-PoC/src/main/resources/dish-catalog/images/" + bundled.name)
            if (backend.exists()) assertTrue(asset, backend.readBytes().contentEquals(bundled.readBytes()))
        }
        val samples = SampleRecipes.parse(pack, mapOf("Szybka szarlotka" to "a".repeat(64)))
        assertTrue(samples.single { it.title == "Szybka szarlotka" }.thumbnailGenerated)
        assertEquals(1, samples.count { it.thumbnailGenerated })
    }

    @Test fun samplesSeedOnlyAnEmptyCacheAndGoAtLogin() {
        val cache = RecipeCache(File(tmp.newFolder("r"), "recipes.json"))
        cache.seedBundledSamples(SampleRecipes.parse(pack))
        assertEquals(4, cache.recipes.value.size)
        cache.seedBundledSamples(SampleRecipes.parse(pack).take(1))
        assertEquals(4, cache.recipes.value.size)
        // a server recipe of the household (here a sample of its pack) stays, the bundled ones go
        val recipe = JsonObject(mapOf("title" to JsonPrimitive("Szybka szarlotka")))
        cache.apply(listOf(SyncItem("0193a000-0000-7000-8000-000000000001", "2026-12-11T10:00:00Z", recipe = recipe, sample = true)), "c")
        cache.removeBundledSamples()
        assertEquals(listOf("0193a000-0000-7000-8000-000000000001"), cache.recipes.value.map { it.recipeId })
        assertTrue(cache.recipes.value.single().sample)
        assertFalse(cache.recipes.value.single().bundled)
    }

    @Test fun welcomeOpensUntilSkippedAndAlwaysForADeadToken() {
        assertTrue(AppSettings().showWelcome)
        assertFalse(AppSettings(welcomeSkipped = true).showWelcome)
        assertTrue(AppSettings(token = "t", authRejected = true, welcomeSkipped = true).showWelcome)
        assertFalse(AppSettings(token = "t").showWelcome)
        assertFalse(AppSettings(welcomeSkipped = true).signedIn)
    }
}
