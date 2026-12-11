package com.gatar.recipedealer.inbox

import com.gatar.recipedealer.api.CaptureStates
import com.gatar.recipedealer.api.CaptureView
import com.gatar.recipedealer.recipes.CachedRecipe
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.store.CaptureState
import com.gatar.recipedealer.store.CaptureStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharesTest {
    private fun entry(id: String, status: CaptureStatus, backend: String? = null) =
        CaptureEntry(id, "2026-12-02T10:00:00Z", CaptureState(status, backendStatus = backend), null)

    private fun recipe(id: String, needsReview: Boolean, json: String) =
        CachedRecipe(id, "2026-12-02T10:00:00Z", needsReview = needsReview, recipe = Json.parseToJsonElement(json) as JsonObject)

    private val full = """{"title":"Bigos","ingredientGroups":[{"items":["kapusta"]}],"stepGroups":[{"items":["gotuj"]}]}"""
    private val noSteps = """{"title":"Bigos","ingredientGroups":[{"items":["kapusta"]}]}"""

    @Test fun waitingCaptureShowsOnceAboveNotInMine() {
        val entries = listOf(entry("a", CaptureStatus.SENT, CaptureStates.NEEDS_DECISION), entry("b", CaptureStatus.SENT, CaptureStates.DONE))
        val waiting = Shares.waiting(listOf(CaptureView("a", CaptureStates.NEEDS_DECISION)), entries, emptyList())
        assertEquals(listOf("server:a"), waiting.map { it.key })
        assertEquals(listOf("b"), Shares.mine(entries, waiting).map { it.id })
    }

    @Test fun anotherPhonesCaptureWaitsToo() {
        val waiting = Shares.waiting(listOf(CaptureView("x", CaptureStates.NEEDS_ATTENTION)), emptyList(), emptyList())
        assertEquals(null, (waiting.single() as Shares.Waiting.Server).local)
    }

    @Test fun captureWaitingForAnAccountWaitsHere() {
        val e = CaptureEntry("a", "2026-12-11T10:00:00Z", CaptureState(CaptureStatus.QUEUED, needsAuth = true), null)
        assertEquals(listOf("local:a"), Shares.waiting(emptyList(), listOf(e), emptyList()).map { it.key })
    }

    @Test fun draftsAndFailuresOnThisPhoneWait() {
        val entries = listOf(entry("d", CaptureStatus.DRAFT), entry("f", CaptureStatus.FAILED),
            entry("q", CaptureStatus.QUEUED), entry("e", CaptureStatus.EXTRACTING))
        val waiting = Shares.waiting(emptyList(), entries, emptyList())
        assertEquals(listOf("local:d", "local:f"), waiting.map { it.key })
        assertFalse((waiting.first() as Shares.Waiting.Local).usable)
        assertEquals(listOf("q", "e"), Shares.mine(entries, waiting).map { it.id })
    }

    @Test fun onlyIncompleteRecipesNeedingReviewWait() {
        val recipes = listOf(recipe("complete-llm", true, full), recipe("partial", true, noSteps), recipe("accepted", false, noSteps))
        val waiting = Shares.waiting(emptyList(), emptyList(), recipes)
        val partial = waiting.single() as Shares.Waiting.Partial
        assertEquals("partial", partial.recipe.recipeId)
        assertEquals(setOf(Shares.Missing.STEPS), partial.missing)
    }

    @Test fun retryOnlyForAiErrors() {
        assertTrue(Inbox.canRetry(CaptureStates.NEEDS_ATTENTION, Inbox.LLM_UNAVAILABLE))
        assertTrue(Inbox.canRetry(CaptureStates.NEEDS_ATTENTION, Inbox.PROCESSING_FAILED))
        assertFalse(Inbox.canRetry(CaptureStates.NEEDS_ATTENTION, Inbox.AWAITING_EXTRACTION))
        assertFalse(Inbox.canRetry(CaptureStates.NEEDS_ATTENTION, Inbox.TARGET_GONE))
        assertFalse(Inbox.canRetry(CaptureStates.DONE, null))
    }
}
