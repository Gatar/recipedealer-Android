package com.gatar.recipedealer.api

import com.gatar.recipedealer.model.Recipe
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

// Response / request bodies of the backend API (RecipeDealerBE). Responses omit null fields, so everything that is
// optional on the server has a default here. `recipe` objects stay JsonObject: the backend may carry keys the app's
// Recipe does not model, and an edit must not drop them (see RecipeJson.merge).

@OptIn(ExperimentalSerializationApi::class)
val ApiJson = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

/** Capture status values (`CaptureView.status`). */
object CaptureStates {
    const val ACCEPTED = "accepted"
    const val PROCESSING = "processing"
    const val NEEDS_DECISION = "needs_decision"
    const val NEEDS_ATTENTION = "needs_attention"
    const val DONE = "done"
}

/** `GET /v1/captures/{id}`, `GET /v1/captures?status=…`, the PUT upload and the resolution PUT. */
@Serializable
data class CaptureView(
    val captureId: String,
    val status: String,
    /** AWAITING_EXTRACTION | PROCESSING_FAILED | LLM_UNAVAILABLE | LLM_REQUEST_REJECTED | TARGET_GONE */
    val reason: String? = null,
    val message: String? = null,
    val recipes: List<RecipeRef> = emptyList(),
    /** Only while `needs_decision`. */
    val candidates: List<ExtractedCandidate> = emptyList(),
    val receivedAt: String? = null,
    val capturedAt: String? = null,
    val sourceType: String? = null,
    val sourceUrl: String? = null,
    val title: String? = null,
    /** With AWAITING_EXTRACTION (backend 2026-12-01): only_title | elsewhere | incomplete | not_food. */
    val noRecipeReason: String? = null,
    /** Where the source says the recipe is (with `elsewhere`). */
    val noRecipeLink: String? = null,
)

@Serializable
data class RecipeRef(val recipeId: String, val title: String? = null)

/** `POST /v1/blobs`: [ref] (`blob:<sha256>`) is the value for `recipe.images[0]`. */
@Serializable
data class UploadedPhoto(val blob: String, val ref: String, val width: Int = 0, val height: Int = 0, val sizeBytes: Long = 0)

/** `POST /v1/transcriptions`: speech-to-text of a social video's audio. */
@Serializable
data class Transcript(val text: String = "", val language: String? = null, val audioSeconds: Double? = null)

/** One recipe extracted from a capture, waiting for the user's NEW / UPDATE decision. */
/**
 * `GET /v1/captures/{captureId}/extracted/{index}` (backend 2026-12-02): one extracted recipe in full, to compare it
 * with the recipe an UPDATE would change. [recipe] stays JSON like every backend recipe.
 */
@Serializable
data class ExtractedRecipe(
    val index: Int,
    val schemaVersion: Int = 1,
    val needsReview: Boolean = false,
    val recipe: JsonObject,
    val provenance: Map<String, String> = emptyMap(),
)

@Serializable
data class ExtractedCandidate(
    val index: Int,
    val title: String? = null,
    val ingredientCount: Int = 0,
    val stepCount: Int = 0,
    val needsReview: Boolean = false,
    val urls: List<String> = emptyList(),
    /** NEW | UPDATE: a decision is already stored. */
    val resolution: String? = null,
    val targetRecipeId: String? = null,
)

/**
 * Body of `PUT /v1/captures/{id}/extracted/{index}/resolution`; [tags] (NEW only) go to the new recipe.
 * Absent when empty, so a backend without tags gets the old body.
 */
@Serializable
data class Resolution(val action: String, val recipeId: String? = null, val tags: List<String>? = null) {
    companion object {
        const val NEW = "NEW"
        const val UPDATE = "UPDATE"
        fun new(tags: List<String> = emptyList()) = Resolution(NEW, tags = tags.ifEmpty { null })
        fun update(recipeId: String) = Resolution(UPDATE, recipeId)
    }
}

/** `GET /v1/recipes/candidates`: possible existing recipes for an extracted one. */
@Serializable
data class RecipeMatch(
    val recipeId: String,
    val title: String? = null,
    val score: Double = 0.0,
    /** URL | TITLE */
    val matchReason: String? = null,
    val sourceSummary: String? = null,
    val thumbnailBlob: String? = null,
    val updatedAt: String? = null,
)

/** `GET /v1/recipes` sync feed page. */
@Serializable
data class SyncPage(val items: List<SyncItem> = emptyList(), val nextCursor: String? = null, val hasMore: Boolean = false)

/** A live recipe, or a tombstone (`deleted`, or `mergedInto` another recipe) without content fields. */
@Serializable
data class SyncItem(
    val recipeId: String,
    val updatedAt: String,
    val deleted: Boolean = false,
    val mergedInto: String? = null,
    val headRevisionId: String? = null,
    val needsReview: Boolean = false,
    val recipe: JsonObject? = null,
    val sourceSummary: String? = null,
    val thumbnailBlob: String? = null,
    /** Tag ids (`category:tag`) in catalog order. */
    val tags: List<String> = emptyList(),
) {
    val removed get() = deleted || mergedInto != null || recipe == null
}

/** `GET /v1/recipes/{id}` and the result of saving a revision. */
@Serializable
data class RecipeView(
    val recipeId: String,
    val headRevisionId: String,
    /** MACHINE | USER */
    val origin: String? = null,
    val needsReview: Boolean = false,
    val recipe: JsonObject,
    val sourceSummary: String? = null,
    val thumbnailBlob: String? = null,
    val urls: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null,
    /** Only while someone edits the recipe. */
    val lock: LockInfo? = null,
)

@Serializable
data class LockInfo(val lockedBy: String? = null, val expiresAt: String? = null)

/** `GET /v1/recipes/{id}/revisions`, newest first. */
@Serializable
data class RevisionView(
    val revisionId: String,
    val parentId: String? = null,
    val head: Boolean = false,
    val origin: String? = null,
    val needsReview: Boolean = false,
    val runId: String? = null,
    val captureId: String? = null,
    val userName: String? = null,
    val contentHash: String? = null,
    val createdAt: String? = null,
    val recipe: JsonObject,
)

/** `GET /v1/recipes/{id}/extraction-stats` ("Statystyki dla nerdów"): every processing run behind the recipe. */
@Serializable
data class ExtractionStats(
    val recipeId: String,
    val totals: StatsTotals = StatsTotals(),
    val models: List<ModelUsage> = emptyList(),
    /** Oldest first. */
    val runs: List<ExtractionRun> = emptyList(),
)

@Serializable
data class StatsTotals(
    val runs: Int = 0,
    val llmRuns: Int = 0,
    val inputTokens: Long = 0,
    val cacheCreationInputTokens: Long = 0,
    val cacheReadInputTokens: Long = 0,
    val outputTokens: Long = 0,
    val costUsd: Double? = null,
)

@Serializable
data class ModelUsage(
    val model: String,
    val runs: Int = 0,
    val inputTokens: Long = 0,
    val cacheCreationInputTokens: Long = 0,
    val cacheReadInputTokens: Long = 0,
    val outputTokens: Long = 0,
    val costUsd: Double? = null,
)

/** One cascade step; usage fields are null where the server has no value (heuristic runs, models without a price). */
@Serializable
data class ExtractionRun(
    val runId: String,
    val captureId: String? = null,
    val startedAt: String? = null,
    val finishedAt: String? = null,
    val extractor: String? = null,
    val extractorVersion: String? = null,
    /** heuristic | haiku | sonnet */
    val step: String? = null,
    /** pipeline | forced | comparison */
    val purpose: String? = null,
    val model: String? = null,
    /** succeeded | rejected | awaiting_extraction | failed | running */
    val status: String? = null,
    val applied: Boolean = false,
    val validationErrors: List<String> = emptyList(),
    val errorType: String? = null,
    val stopReason: String? = null,
    val inputTokens: Long? = null,
    val cacheCreationInputTokens: Long? = null,
    val cacheReadInputTokens: Long? = null,
    val outputTokens: Long? = null,
    val latencyMs: Long? = null,
    val costUsd: Double? = null,
)

/** `GET /v1/recipes/search`. */
@Serializable
data class SearchHit(
    val recipeId: String,
    val title: String? = null,
    val score: Double = 0.0,
    val sourceSummary: String? = null,
    val thumbnailBlob: String? = null,
    val updatedAt: String? = null,
)

/** `GET /v1/tags` and the answer of every catalog change: categories and tags in the user's order. */
@Serializable
data class TagCatalog(val categories: List<TagCategory> = emptyList()) {
    val tags: Map<String, Tag> get() = categories.flatMap { it.tags }.associateBy { it.id }
    fun category(tagId: String): TagCategory? = categories.firstOrNull { it.name == tagId.substringBefore(':') }
}

/** [name] is the stable id (`meal`), [title] what the app shows ("Posiłek"). */
@Serializable
data class TagCategory(val name: String, val title: String, val tags: List<Tag> = emptyList())

/** [id] = `category:name`; [recipeCount]: live recipes carrying it (server side). */
@Serializable
data class Tag(val id: String, val name: String, val title: String, val recipeCount: Int = 0)

/** Create / change a category; null fields stay unchanged, [position] is 0-based. */
@Serializable
data class CategoryChange(val name: String? = null, val title: String? = null, val position: Int? = null)

/** Create / change a tag; [category] moves it. */
@Serializable
data class TagChange(val name: String? = null, val title: String? = null, val category: String? = null, val position: Int? = null)

/** `PUT /v1/recipes/{id}/tags` body and answer. */
@Serializable
data class RecipeTags(val tags: List<String>)

/** `POST /v1/recipes/{id}/lock` and its heartbeat. */
@Serializable
data class EditLock(val lockId: String, val expiresAt: String? = null)

object Origins {
    const val MACHINE = "MACHINE"
    const val USER = "USER"
}

/** `POST /v1/auth/register`. */
@Serializable
data class RegisterRequest(val userName: String, val password: String, val deviceName: String, val registrationCode: String)

/** `POST /v1/auth/login`. */
@Serializable
data class LoginRequest(val userName: String, val password: String, val deviceName: String)

/** Registration and login; the token is shown only here. [householdId]: backends from before households omit it. */
@Serializable
data class Session(
    val token: String,
    val userId: String? = null,
    val deviceId: String? = null,
    val userName: String,
    val householdId: String? = null,
)

/** `POST /v1/auth/households`: a new household with its owner (who needs an [email]) and the owner's first device. */
@Serializable
data class NewHouseholdRequest(
    val householdName: String,
    val userName: String,
    val password: String,
    val deviceName: String,
    val email: String? = null,
)

/**
 * `POST /v1/auth/join`: a member of the invitation's household (the code is read without case, spaces, dashes).
 * [email] optional, omitted when null (ApiJson leaves nulls out), so older backends get the old body.
 */
@Serializable
data class JoinRequest(
    val invitationCode: String,
    val userName: String,
    val password: String,
    val deviceName: String,
    val email: String? = null,
)

/** The server's shape check of e-mail addresses (`AccountService.EMAIL`): only the shape, no verification. */
object Emails {
    private val SHAPE = Regex("[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+")

    fun valid(address: String) = address.trim().let { it.length <= 254 && SHAPE.matches(it) }
}

/** `POST /v1/auth/login-code`: a new device for an existing account, with a code an owner created. */
@Serializable
data class CodeLoginRequest(val loginCode: String, val deviceName: String)

/** `PATCH /v1/me`: "" removes the address (a null would be left out by ApiJson). */
@Serializable
data class EmailChange(val email: String)

/** `POST /v1/household/members/{userId}/login-code`: [code] only in this answer. */
@Serializable
data class LoginCode(
    val code: String,
    val userId: String,
    val userName: String,
    /** The device the code logs in as; null for a code without a device (or from an older backend). */
    val deviceId: String? = null,
    val deviceName: String? = null,
    val expiresAt: String? = null,
)

/** Body of `POST /v1/household/members/{userId}/login-code`: the device the code logs in as. */
@Serializable
data class LoginCodeRequest(val deviceId: String)

/** Roles of [Me.role] / [Member.role]. */
object Roles {
    const val OWNER = "owner"
    const val MEMBER = "member"
}

/** A household with its limits; [recipeLimit] / [userLimit] / [llmBudgetUsd] null = no limit; [llmSpentUsd] this month's. */
@Serializable
data class HouseholdView(
    val householdId: String,
    val name: String,
    val recipeLimit: Int? = null,
    val recipeCount: Int = 0,
    val userLimit: Int? = null,
    val userCount: Int = 0,
    val llmBudgetUsd: Double? = null,
    val llmSpentUsd: Double = 0.0,
    val createdAt: String? = null,
    /** [Plans.FREE] or [Plans.PREMIUM]; null from backends before plans (2026-12-08), like [limits] and [usage]. */
    val plan: String? = null,
    /** End of premium; null = no end, or not premium. */
    val premiumUntil: String? = null,
    val limits: PlanLimits? = null,
    val usage: PlanUsage? = null,
)

object Plans {
    const val FREE = "free"
    const val PREMIUM = "premium"
}

/** Effective limits of the household's plan; null = no limit. */
@Serializable
data class PlanLimits(
    val recipes: Int? = null,
    /** AI recipes in the household's whole life (free plan). */
    val aiTotal: Int? = null,
    /** AI recipes per calendar month, Polish time (premium). */
    val aiMonthly: Int? = null,
    /** AI readings without a recipe within 24 hours. */
    val aiMissesPerDay: Int? = null,
)

/** Counters next to [PlanLimits]; AI recipes include readings in progress. */
@Serializable
data class PlanUsage(
    val recipes: Int = 0,
    val aiTotal: Int = 0,
    val aiThisMonth: Int = 0,
    /** Extra AI recipes from the admin, used once the plan's are used up. */
    val aiCredits: Int = 0,
    val aiMissesToday: Int = 0,
    /** Users with AI recipes (others left out). */
    val aiByUser: List<AiUserUsage> = emptyList(),
)

@Serializable
data class AiUserUsage(val userId: String, val userName: String, val aiThisMonth: Int = 0, val aiTotal: Int = 0)

/** `GET /v1/me`: the token's user, device and household. */
@Serializable
data class Me(
    val userId: String,
    val userName: String,
    val role: String,
    val hasPassword: Boolean = true,
    /** Null without an address; owners need one (backends from before e-mail addresses omit it). */
    val email: String? = null,
    val deviceId: String,
    val deviceName: String,
    val household: HouseholdView,
    /** The app may offer its production / stage switch (default household; older backends omit it). */
    val environmentSwitch: Boolean = false,
) {
    val isOwner get() = role == Roles.OWNER
    /** An owner from before e-mail addresses: owner actions wait until it sets one. */
    val ownerWithoutEmail get() = isOwner && email.isNullOrBlank()
}

@Serializable
data class MemberDevice(
    val deviceId: String,
    val deviceName: String,
    val createdAt: String? = null,
    val lastUsedAt: String? = null,
    /** The caller's device. */
    val current: Boolean = false,
)

/** `GET /v1/household/members`: a user of the household with the devices that work. */
@Serializable
data class Member(
    val userId: String,
    val userName: String,
    val role: String,
    /** Only a user with an address becomes an owner; true for backends from before e-mail addresses. */
    val hasEmail: Boolean = true,
    val createdAt: String? = null,
    val devices: List<MemberDevice> = emptyList(),
)

/** An invitation; [code] only in the answer that created it. */
@Serializable
data class Invitation(
    val invitationId: String,
    val code: String? = null,
    val createdBy: String? = null,
    val createdAt: String? = null,
    val expiresAt: String? = null,
)

@Serializable
data class RoleChange(val role: String)

@Serializable
data class HouseholdRename(val name: String)

/** `PUT /v1/me/password`; [currentPassword] once the user has a password (omitted when null). */
@Serializable
data class PasswordChange(val password: String, val currentPassword: String? = null)

/** The backend's recipe JSON ↔ the app's [Recipe]. */
object RecipeJson {
    private val known = Recipe.serializer().descriptor.let { d -> (0 until d.elementsCount).map(d::getElementName).toSet() }

    fun decode(o: JsonObject): Recipe = ApiJson.decodeFromJsonElement(Recipe.serializer(), o)

    /** [edited] over [original]: every key the app models comes from [edited] (a cleared field disappears), the rest stays. */
    fun merge(original: JsonObject, edited: Recipe): JsonObject {
        val encoded = ApiJson.encodeToJsonElement(Recipe.serializer(), edited).jsonObject
        return JsonObject(original.filterKeys { it !in known } + encoded)
    }
}
