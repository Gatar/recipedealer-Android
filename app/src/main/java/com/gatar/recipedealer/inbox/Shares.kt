package com.gatar.recipedealer.inbox

import com.gatar.recipedealer.api.CaptureView
import com.gatar.recipedealer.capture.ResultNotifier
import com.gatar.recipedealer.model.Recipe
import com.gatar.recipedealer.recipes.CachedRecipe
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.store.CaptureStatus

/**
 * The "Udostępnienia" tab (user, 2026-12-02: "Do decyzji" merged into it): "Czeka na Ciebie" (shown only when
 * something waits) and "Moje udostępnienia" (this phone's history without what already waits above).
 */
object Shares {
    /** What a recipe that still needs review lacks. */
    enum class Missing { TITLE, INGREDIENTS, STEPS }

    sealed interface Waiting {
        val key: String

        /** A capture of the household the server waits on (`needs_decision` / `needs_attention`). */
        data class Server(val view: CaptureView, val local: CaptureEntry?) : Waiting {
            override val key get() = "server:" + view.captureId
        }

        /** This phone's capture that did not reach the server: nothing read, never sent, or the upload failed. */
        data class Local(val entry: CaptureEntry, val usable: Boolean) : Waiting {
            override val key get() = "local:" + entry.id
        }

        /** A recipe the server applied from an incomplete reading (needs review, a part missing). */
        data class Partial(val recipe: CachedRecipe, val missing: Set<Missing>) : Waiting {
            override val key get() = "recipe:" + recipe.recipeId
        }
    }

    fun missing(r: Recipe): Set<Missing> = buildSet {
        if (r.title.isNullOrBlank()) add(Missing.TITLE)
        if (!r.hasIngredients) add(Missing.INGREDIENTS)
        if (!r.hasSteps) add(Missing.STEPS)
    }

    /** Recipes that need review and lack a part; a complete LLM reading (also `needsReview`) is not one. */
    fun partial(recipes: List<CachedRecipe>): List<Waiting.Partial> = recipes.filter { it.needsReview }.mapNotNull { c ->
        val missing = runCatching { missing(c.content()) }.getOrNull()
        missing?.takeIf { it.isNotEmpty() }?.let { Waiting.Partial(c, it) }
    }

    fun waiting(inbox: List<CaptureView>, entries: List<CaptureEntry>, recipes: List<CachedRecipe>): List<Waiting> {
        val byId = entries.associateBy { it.id }
        val server = inbox.map { Waiting.Server(it, byId[it.captureId]) }
        val onServer = inbox.map { it.captureId }.toSet()
        val local = entries.filter { it.id !in onServer && needsHelpHere(it) }
            .map { e -> Waiting.Local(e, e.capture?.let(ResultNotifier::isUsable) ?: false) }
        return server + local + partial(recipes)
    }

    /** A capture still on this phone that will not move on by itself: a draft left behind or a failure. */
    fun needsHelpHere(e: CaptureEntry) =
        e.state.status == CaptureStatus.FAILED || e.state.status == CaptureStatus.DRAFT || e.state.needsAuth

    /** "Moje udostępnienia": this phone's captures without those already in [waiting]. */
    fun mine(entries: List<CaptureEntry>, waiting: List<Waiting>): List<CaptureEntry> {
        val shown = waiting.mapNotNull {
            when (it) {
                is Waiting.Server -> it.view.captureId
                is Waiting.Local -> it.entry.id
                is Waiting.Partial -> null
            }
        }.toSet()
        return entries.filter { it.id !in shown }
    }
}
