package com.gatar.recipedealer.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gatar.recipedealer.model.Group
import com.gatar.recipedealer.model.Recipe
import com.gatar.recipedealer.recipes.CachedRecipe
import com.gatar.recipedealer.settings.DetailLayout
import com.gatar.recipedealer.settings.DetailTextSize
import com.gatar.recipedealer.settings.SettingsRepository
import com.gatar.recipedealer.ui.theme.RecipeDealerTheme
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The pinch on the recipe detail: three sizes, the text under the fingers stays, one finger still scrolls. */
@RunWith(AndroidJUnit4::class)
class DetailTextSizeTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var size by mutableStateOf(DetailTextSize.NORMAL)
    private val scroll = ScrollState(0)

    private fun show() = rule.setContent {
        RecipeDealerTheme {
            TabletRecipeView(
                CachedRecipe(recipeId = "test", updatedAt = "", recipe = JsonObject(emptyMap())),
                Recipe(
                    ingredientGroups = listOf(Group(items = List(8) { "ingredient $it" })),
                    stepGroups = listOf(Group(items = List(20) { "Step number $it: stir slowly and wait until the sauce thickens." })),
                ),
                DetailLayout.TITLE_ABOVE_PHOTO, themed = false, banners = {}, scroll = scroll,
                textSize = size, onTextSize = { size = it },
            )
        }
    }

    /** Both fingers move [from] → [to] px from the middle of the screen. */
    private fun pinch(from: Float, to: Float) {
        rule.onRoot().performTouchInput {
            pinch(center - Offset(from, 0f), center - Offset(to, 0f), center + Offset(from, 0f), center + Offset(to, 0f))
        }
        rule.waitForIdle()
    }

    @Test fun pinchChangesTheSizeAndStopsAtTheEnds() {
        show()
        pinch(100f, 145f)
        assertEquals(DetailTextSize.LARGE, size)
        pinch(100f, 400f)
        assertEquals(DetailTextSize.LARGEST, size)
        pinch(400f, 60f)
        assertEquals(DetailTextSize.NORMAL, size)
    }

    @Test fun textUnderTheFingersStays() {
        show()
        val step = "Step number 9:"
        val top = rule.onNodeWithText(step, substring = true).fetchSemanticsNode().positionInRoot.y
        rule.runOnIdle { scroll.dispatchRawDelta(top - 900f) }
        rule.waitForIdle()
        val node = rule.onNodeWithText(step, substring = true)
        val before = node.getUnclippedBoundsInRoot()
        // fingers on the first line of the step
        val y = node.fetchSemanticsNode().positionInRoot.y + 10
        rule.onRoot().performTouchInput {
            pinch(Offset(centerX - 100, y), Offset(centerX - 400, y), Offset(centerX + 100, y), Offset(centerX + 400, y))
        }
        rule.waitForIdle()
        assertEquals(DetailTextSize.LARGEST, size)
        node.assertIsDisplayed()
        val after = node.getUnclippedBoundsInRoot()
        assertTrue("the text grew", (after.bottom - after.top) > (before.bottom - before.top))
        assertEquals(before.top.value, after.top.value, 3f)
    }

    @Test fun oneFingerScrollsAndKeepsTheSize() {
        show()
        rule.onRoot().performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertTrue(scroll.value > 0)
        assertEquals(DetailTextSize.NORMAL, size)
    }

    @Test fun sizeIsRemembered() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val settings = SettingsRepository(context)
        val original = settings.current.detailTextSize
        try {
            settings.update { it.copy(detailTextSize = DetailTextSize.LARGEST) }
            assertEquals(DetailTextSize.LARGEST, SettingsRepository(context).current.detailTextSize)
        } finally {
            settings.update { it.copy(detailTextSize = original) }
        }
    }
}
