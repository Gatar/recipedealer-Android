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
    /** `photo` | `generated` (an AI sketch of the dish); absent on older backends = photo. */
    val thumbnailKind: String? = null,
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
    /** `photo` | `generated` (an AI sketch of the dish); absent on older backends = photo. */
    val thumbnailKind: String? = null,
    /** Tag ids (`category:tag`) in catalog order. */
    val tags: List<String> = emptyList(),
    /** A recipe of the household's sample pack (backend 1d2b1fd; absent = false). */
    val sample: Boolean = false,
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
    /** `photo` | `generated` (an AI sketch of the dish); absent on older backends = photo. */
    val thumbnailKind: String? = null,
    val urls: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val createdAt: String? = null,
    val updatedAt: String? = null,
    /** Only while someone edits the recipe. */
    val lock: LockInfo? = null,
    val sample: Boolean = false,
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
    /** `photo` | `generated` (an AI sketch of the dish); absent on older backends = photo. */
    val thumbnailKind: String? = null,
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

/** `POST /v1/recipes/{id}/dish-image/report` body; a null comment is left out. */
@Serializable
data class DishImageReport(val comment: String? = null)

/** `POST /v1/feedback` body (docs/feedback.md): text only, never audio; null fields are left out. */
@Serializable
data class FeedbackRequest(
    val text: String,
    /** `text` | `voice` (spoken, transcribed through `POST /v1/transcriptions` and maybe corrected). */
    val source: String,
    val audioSeconds: Double? = null,
    val appVersion: String? = null,
    val versionCode: Int? = null,
    val buildType: String? = null,
    val language: String? = null,
    /** `settings` | `menu`. */
    val origin: String? = null,
)

@Serializable
data class FeedbackCreated(val feedbackId: String)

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

// --- accounts (backend 2026-12, `docs/api.md` "Logins and sessions", "Households") ---

/** The server's shape check of e-mail addresses: only the shape; the code mail proves the address. */
object Emails {
    private val SHAPE = Regex("[^@\\s]+@[^@\\s.]+(\\.[^@\\s.]+)+")

    fun valid(address: String) = address.trim().let { it.length <= 254 && SHAPE.matches(it) }

    fun domain(address: String) = address.trim().substringAfterLast('@')
}

/** Why an e-mail code is sent: only the mail's text differs. */
object CodePurposes {
    const val LOGIN = "login"
    const val OWNER_CONFIRMATION = "owner_confirmation"
    const val NEW_ADDRESS = "new_address"
}

@Serializable
data class NonceResponse(val nonce: String)

@Serializable
data class GoogleLogin(val idToken: String)

@Serializable
data class EmailStart(val email: String, val purpose: String = CodePurposes.LOGIN)

@Serializable
data class EmailVerify(val email: String, val code: String)

/** A person of a household as a login or a pairing code shows it ("Kim jesteś?"). */
@Serializable
data class PersonRef(val personId: String, val name: String)

/** The least recently used device: the one a new device replaces in a full household. */
@Serializable
data class ReplaceCandidate(
    val deviceId: String,
    val deviceName: String? = null,
    val personId: String? = null,
    val personName: String? = null,
    val lastUsedAt: String? = null,
)

@Serializable
data class DeviceSlots(val limit: Int? = null, val count: Int = 0, val replaceCandidate: ReplaceCandidate? = null)

/** The household a login or a pairing code opens. */
@Serializable
data class HouseholdPreview(
    val householdId: String,
    val name: String,
    val ownerPersonId: String? = null,
    val persons: List<PersonRef> = emptyList(),
    val devices: DeviceSlots = DeviceSlots(),
)

/**
 * A verified login, good for one use within 15 minutes. [household] null: none opens (a session founds one), unless
 * [addressTaken] (the address belongs to a household this login may not open).
 */
@Serializable
data class RestoreOptions(val requestJson: String)

@Serializable
data class RestoreCredentialBody(val credential: String)

/** `POST /v1/auth/restore`: the old phone's household and person, and a ticket for `POST /v1/devices/rotate`. */
@Serializable
data class RestorePreview(
    val restoreTicket: String,
    val expiresAt: String? = null,
    val household: HouseholdPreview,
    val personId: String,
    val deviceName: String? = null,
)

/** `POST /v1/devices/rotate` with a restore ticket: the person ([personId] or the old device's), a new device. */
@Serializable
data class RotateRequest(
    val restoreTicket: String,
    val personId: String? = null,
    val deviceName: String? = null,
    val deviceModel: String? = null,
    val replaceDeviceId: String? = null,
)

@Serializable
data class Ticket(
    val ticket: String,
    val email: String? = null,
    val expiresAt: String? = null,
    val household: HouseholdPreview? = null,
    val addressTaken: Boolean = false,
    /** Stage 8: the login opens a deleted household that its owner can still restore ([household] is null then). */
    val deletedHousehold: DeletedHousehold? = null,
)

/** A deleted household within its restore period; [recipes]: its own (samples left out). */
@Serializable
data class DeletedHousehold(val name: String, val restorableUntil: String, val recipes: Int = 0)

/** `POST /v1/auth/household/restore`; the device fields name a new device (a call without a paused token). */
@Serializable
data class HouseholdRestoreRequest(
    val ticket: String,
    val freshStart: Boolean = false,
    val deviceName: String? = null,
    val deviceModel: String? = null,
    val replaceDeviceId: String? = null,
)

/** [token]: a new device's; null when this paused device goes on with its own. */
@Serializable
data class RestoredHousehold(val token: String? = null, val me: Me)

/** `POST /v1/auth/sessions`: exactly one of [personId] / [personName] when the ticket opens a household.
 * [language]: of a new household's sample recipes and starter tags. */
@Serializable
data class SessionRequest(
    val ticket: String,
    val deviceName: String,
    val deviceModel: String? = null,
    val personId: String? = null,
    val personName: String? = null,
    val householdName: String? = null,
    val language: String? = null,
    val replaceDeviceId: String? = null,
)

@Serializable
data class PairingPreviewRequest(val code: String)

@Serializable
data class PairingPreview(val household: HouseholdPreview, val code: String)

@Serializable
data class PairRequest(
    val code: String,
    val deviceName: String,
    val deviceModel: String? = null,
    val personId: String? = null,
    val personName: String? = null,
    val replaceDeviceId: String? = null,
)

/** A new device: the token is shown only here. */
@Serializable
data class Session(val token: String, val me: Me)

object LoginKinds {
    const val GOOGLE = "google"
    const val EMAIL = "email"
}

object LoginRoles {
    const val PRIMARY = "primary"
    const val BACKUP = "backup"
}

/** One of the owner's logins; full addresses, visible to every person. */
@Serializable
data class OwnerLogin(
    val loginId: String,
    val kind: String,
    val role: String,
    val email: String? = null,
    val verifiedAt: String? = null,
)

/** An open handover: [toPersonId] accepts with its own login within 24 hours. */
@Serializable
data class OwnerTransfer(
    val fromPersonId: String? = null,
    val toPersonId: String,
    val toName: String? = null,
    val expiresAt: String? = null,
)

/** A household with its owner, plan and counters. */
@Serializable
data class HouseholdView(
    val householdId: String,
    val name: String,
    val createdAt: String? = null,
    /** Null: a migrated household nobody has claimed yet. */
    val ownerPersonId: String? = null,
    val ownerName: String? = null,
    val ownerLogins: List<OwnerLogin> = emptyList(),
    val ownerTransfer: OwnerTransfer? = null,
    /** [Plans.FREE] or [Plans.PREMIUM]. */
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
    /** Working devices. */
    val devices: Int? = null,
)

/** Counters next to [PlanLimits]; AI recipes include readings in progress. */
@Serializable
data class PlanUsage(
    val recipes: Int = 0,
    val aiTotal: Int = 0,
    /** Free AI recipes the owner's login used in earlier households, counted against [PlanLimits.aiTotal]. */
    val aiCarried: Int = 0,
    val aiThisMonth: Int = 0,
    /** Extra AI recipes from the admin, used once the plan's are used up. */
    val aiCredits: Int = 0,
    val aiMissesToday: Int = 0,
    val devices: Int = 0,
    /** Persons with AI recipes. */
    val aiByPerson: List<AiPersonUsage> = emptyList(),
)

@Serializable
data class AiPersonUsage(val personId: String, val name: String, val aiThisMonth: Int = 0, val aiTotal: Int = 0)

/** `GET /v1/me`: the token's person, device and household. */
@Serializable
data class Me(
    val personId: String,
    val personName: String,
    val deviceId: String,
    val deviceName: String,
    val deviceModel: String? = null,
    val owner: Boolean = false,
    /** The owner confirmation on this device; null = none. */
    val ownerConfirmedUntil: String? = null,
    /** A migrated household without an owner, and this person was an owner before the rebuild. */
    val canClaimOwner: Boolean = false,
    val household: HouseholdView,
    /** The app may offer its production / stage switch (default household). */
    val environmentSwitch: Boolean = false,
    /** The server holds this device's restore key; null = a backend without restore keys (do nothing). */
    val restoreKey: Boolean? = null,
) {
    /** The open handover goes to this person. */
    val transferToMe get() = household.ownerTransfer?.toPersonId == personId
}

/** `GET /v1/client-config` (no token): switches the server flips for every app. */
@Serializable
data class ClientConfig(
    /** false: for social video links keep only the post's caption, read no audio, video or subtitles. */
    val socialVideoMedia: Boolean = true,
    /** false: send no crash reports and do not ask for consent (missing in older backends = true). */
    val crashReports: Boolean = true,
    /** true: offer "Wyślij opinię" (`POST /v1/feedback`); missing in older backends = false (docs/feedback.md). */
    val feedback: Boolean = false,
)

@Serializable
data class PersonDevice(
    val deviceId: String,
    val deviceName: String,
    val deviceModel: String? = null,
    val createdAt: String? = null,
    val lastUsedAt: String? = null,
    /** The caller's device. */
    val current: Boolean = false,
)

/** `GET /v1/household/persons`: a live person with its working devices. */
@Serializable
data class Person(
    val personId: String,
    val name: String,
    val owner: Boolean = false,
    val createdAt: String? = null,
    val devices: List<PersonDevice> = emptyList(),
)

/** `POST /v1/household/pairing-codes`: [url] goes into the QR code; shown only here. */
@Serializable
data class PairingCode(val code: String, val url: String? = null, val expiresAt: String? = null)

@Serializable
data class DeviceChange(val deviceName: String? = null, val deviceModel: String? = null)

@Serializable
data class NameChange(val name: String)

@Serializable
data class TicketRequest(val ticket: String)

@Serializable
data class OwnerConfirmation(val confirmedUntil: String? = null)

@Serializable
data class NewLogin(val ticket: String, val role: String)

@Serializable
data class TransferRequest(val personId: String)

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
