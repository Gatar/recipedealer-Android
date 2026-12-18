package com.gatar.recipedealer.api

import com.gatar.recipedealer.upload.HttpCaptureSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** Outcome of one backend call. */
sealed interface ApiResult<out T> {
    /** 2xx; [etag] as received (quoted), for `If-Match` / `If-None-Match`. */
    data class Ok<T>(val value: T, val code: Int = 200, val etag: String? = null) : ApiResult<T>
    /** 304 for a conditional GET. */
    data object NotModified : ApiResult<Nothing>
    /**
     * 401 / 403 without an endpoint-specific code: the device token is not valid → log in again. [reason] for 401
     * `device_revoked`: [RevokeReasons] (the device was removed, its person or its household); 403
     * `household_deleted` (stage 8): [RevokeReasons.PAUSED] with [restorableUntil], the token stays.
     */
    data class Unauthorized(val code: Int, val reason: String? = null, val restorableUntil: String? = null) : ApiResult<Nothing>
    /** 409 `locked`: someone else edits the recipe. */
    data class Locked(val lockedBy: String?, val expiresAt: String?) : ApiResult<Nothing>
    /** Other 4xx: `{"error": "<code>", "details": [...]}`; do not retry. */
    data class Failed(val code: Int, val error: String?, val details: List<String> = emptyList()) : ApiResult<Nothing> {
        /** The whole error object, for extra fields (`replaceCandidate`); not part of equality. */
        var body: JsonObject? = null
            internal set
    }
    /** 429, 5xx, network errors: retryable. */
    data class Retry(val reason: String) : ApiResult<Nothing>
}

fun <T> ApiResult<T>.valueOrNull(): T? = (this as? ApiResult.Ok)?.value

/** `replaceCandidate` of a 409 `device_limit_reached`: the device a new one may replace. */
fun ApiResult<*>.replaceCandidate(): ReplaceCandidate? =
    (this as? ApiResult.Failed)?.takeIf { it.error == ApiErrors.DEVICE_LIMIT_REACHED }?.body?.get("replaceCandidate")
        ?.let { runCatching { ApiJson.decodeFromJsonElement(ReplaceCandidate.serializer(), it) }.getOrNull() }

/** `nextExportAt` (ISO time) of a 429 `export_limit_reached`. */
fun ApiResult<*>.nextExportAt(): String? =
    ((this as? ApiResult.Failed)?.takeIf { it.error == ApiErrors.EXPORT_LIMIT_REACHED }?.body?.get("nextExportAt") as? JsonPrimitive)
        ?.contentOrNull

/** `reason` of a 401 `device_revoked`. */
object RevokeReasons {
    const val DEVICE = "device_revoked"
    const val PERSON = "person_removed"
    const val HOUSEHOLD = "household_deleted"
    /** Not from the server: 403 `household_deleted`, the household can still be restored, the device is paused. */
    const val PAUSED = "household_paused"
}

/**
 * The recipe ETag is `"<headRevisionId>"`. Built from the body, not taken from the `ETag` header: a compressing
 * proxy rewrites that header (Caddy's `encode` sends `"<id>-gzip"`), and the backend would answer 412 to it.
 */
fun etagOf(headRevisionId: String) = "\"$headRevisionId\""

/** A non-Ok result passed on as another result type (every variant but Ok is `ApiResult<Nothing>`). */
@Suppress("UNCHECKED_CAST")
fun <T> ApiResult<*>.failure(): ApiResult<T> {
    check(this !is ApiResult.Ok) { "not a failure: $this" }
    return this as ApiResult<T>
}

/** Error codes of `ApiResult.Failed.error`. */
object ApiErrors {
    const val NOT_FOUND = "not_found"
    const val INVALID_REQUEST = "invalid_request"
    const val INVALID_RECIPE = "invalid_recipe"
    const val RECIPE_GONE = "recipe_gone"
    const val ALREADY_RESOLVED = "already_resolved"
    const val RECIPE_DELETED = "recipe_deleted"
    const val RECIPE_MERGED = "recipe_merged"
    const val LOCK_REQUIRED = "lock_required"
    const val LOCK_EXPIRED = "lock_expired"
    const val HEAD_CHANGED = "head_changed"
    const val IF_MATCH_REQUIRED = "if_match_required"
    const val TAG_EXISTS = "tag_exists"
    const val UNKNOWN_TAG = "unknown_tag"
    const val UNAUTHORIZED = "unauthorized"
    const val DEVICE_REVOKED = "device_revoked"
    const val TOO_MANY_REQUESTS = "too_many_requests"
    const val EXTRACTION_IN_PROGRESS = "extraction_in_progress"
    const val NO_LLM_INPUT = "no_llm_input"
    const val LLM_UNAVAILABLE = "llm_unavailable"
    const val CAPTURE_APPLIED = "capture_applied"
    const val CAPTURE_ID_TAKEN = "capture_id_taken"
    const val RECIPE_LIMIT_REACHED = "recipe_limit_reached"
    const val LLM_BUDGET_EXCEEDED = "llm_budget_exceeded"
    const val NOT_RETRYABLE = "not_retryable"
    const val RETRY_LIMIT_REACHED = "retry_limit_reached"
    const val RECIPE_TOO_LARGE = "recipe_too_large"
    const val TOO_MANY_PAGES = "too_many_pages"
    const val CAPTURE_TOO_LARGE = "capture_too_large"
    const val TOO_MANY_CAPTURES = "too_many_captures"
    const val HOUSEHOLD_LIMIT_REACHED = "household_limit_reached"
    const val DEFAULT_HOUSEHOLD = "default_household"
    // accounts (backend 2026-12)
    const val GOOGLE_DISABLED = "google_disabled"
    const val INVALID_GOOGLE_TOKEN = "invalid_google_token"
    const val EMAIL_LOGIN_DISABLED = "email_login_disabled"
    const val EMAIL_DOMAIN_INVALID = "email_domain_invalid"
    const val INVALID_CODE = "invalid_code"
    const val INVALID_TICKET = "invalid_ticket"
    const val INVALID_RESTORE_KEY = "invalid_restore_key"
    const val INVALID_PAIRING_CODE = "invalid_pairing_code"
    const val INVALID_RESTORE_SECRET = "invalid_restore_secret"
    const val EMAIL_HAS_HOUSEHOLD = "email_has_household"
    const val HOUSEHOLD_DELETED = "household_deleted"
    const val NOTHING_TO_RESTORE = "nothing_to_restore"
    // dish image reports (backend 2026-12-15)
    const val NO_DISH_IMAGE = "no_dish_image"
    const val TOO_MANY_REPORTS = "too_many_reports"
    const val HOUSEHOLD_NOT_DELETED = "household_not_deleted"
    const val RESTORE_PERIOD_OVER = "restore_period_over"
    const val DEVICE_LIMIT_REACHED = "device_limit_reached"
    const val OWNER_CONFIRMATION_REQUIRED = "owner_confirmation_required"
    const val OWNER_IDENTITY_REQUIRED = "owner_identity_required"
    const val OWNER_REQUIRED = "owner_required"
    const val OWNER_MISSING = "owner_missing"
    const val OWNER_EXISTS = "owner_exists"
    const val OWNER_CLAIM_NOT_ALLOWED = "owner_claim_not_allowed"
    const val OWNER_CANNOT_LEAVE = "owner_cannot_leave"
    const val LAST_PERSON = "last_person"
    const val ALREADY_PRIMARY = "already_primary"
    const val PRIMARY_LOGIN_REQUIRED = "primary_login_required"
    // household data export (backend 2026-12-14)
    const val EXPORT_LIMIT_REACHED = "export_limit_reached"
    const val EXPORT_RUNNING = "export_running"
}

/**
 * Everything after the upload (which stays in [HttpCaptureSender]): capture status / inbox / decisions, recipe
 * candidates, the sync feed, recipe detail and revisions, search, blobs and editing with the edit lock; logins,
 * sessions and households. Bearer token on every call but the logins and joining. [onUnauthorized] runs on every
 * [ApiResult.Unauthorized] with its revoke reason.
 */
class BackendClient(
    baseUrl: String,
    private val token: String?,
    private val client: OkHttpClient = HttpCaptureSender.defaultClient,
    private val onUnauthorized: (reason: String?, restorableUntil: String?) -> Unit = { _, _ -> },
) {
    private val base = baseUrl.trim().trimEnd('/')

    // --- logins and sessions (no token) ---

    /** A server nonce for one Google sign-in (5 minutes). 503 `google_disabled`. */
    suspend fun googleNonce(): ApiResult<NonceResponse> =
        call(request(url("/v1/auth/google/nonce"), authorize = false).post(EMPTY), NonceResponse.serializer())

    /** 403 `invalid_google_token`, 503 `google_disabled`. */
    suspend fun googleLogin(idToken: String): ApiResult<Ticket> =
        call(request(url("/v1/auth/google"), authorize = false).post(json(encode(GoogleLogin.serializer(), GoogleLogin(idToken)))),
            Ticket.serializer())

    /** 202 for every address whose domain takes mail; 422 `email_domain_invalid`, 429, 503 `email_login_disabled`. */
    suspend fun startEmail(email: String, purpose: String = CodePurposes.LOGIN): ApiResult<Unit> =
        execute(request(url("/v1/auth/email/start"), authorize = false)
            .post(json(encode(EmailStart.serializer(), EmailStart(email.trim(), purpose))))) { }

    /** 403 `invalid_code`, 429. */
    suspend fun verifyEmail(email: String, code: String): ApiResult<Ticket> =
        call(request(url("/v1/auth/email/verify"), authorize = false)
            .post(json(encode(EmailVerify.serializer(), EmailVerify(email.trim(), code)))), Ticket.serializer())

    /** A device for a login (a new household when the ticket opens none). 409 `device_limit_reached` with `replaceCandidate`. */
    suspend fun createSession(request: SessionRequest): ApiResult<Session> =
        call(request(url("/v1/auth/sessions"), authorize = false).post(json(encode(SessionRequest.serializer(), request))),
            Session.serializer())

    /** What a pairing code opens, without using it. 403 `invalid_pairing_code`, 429. */
    suspend fun previewPairing(code: String): ApiResult<PairingPreview> =
        call(request(url("/v1/auth/pair/preview"), authorize = false)
            .post(json(encode(PairingPreviewRequest.serializer(), PairingPreviewRequest(code)))), PairingPreview.serializer())

    /** Joins with a pairing code (used up). 403 `invalid_pairing_code` / `owner_identity_required`, 409 `device_limit_reached`. */
    suspend fun pair(request: PairRequest): ApiResult<Session> =
        call(request(url("/v1/auth/pair"), authorize = false).post(json(encode(PairRequest.serializer(), request))),
            Session.serializer())

    // --- the caller ---

    suspend fun me(): ApiResult<Me> = call(get(url("/v1/me")), Me.serializer())

    /** Server switches, without a token (preview mode has none); an older backend answers 404 (missing route). */
    suspend fun clientConfig(): ApiResult<ClientConfig> =
        call(request(url("/v1/client-config"), authorize = false).get(), ClientConfig.serializer())

    /**
     * One crash report (docs/crash-reporting.md); the token when there is one, else anonymous (the server never
     * answers 401 here). 202; 400 / 413 for a report the server will never take; 429 `too_many_requests`.
     */
    suspend fun sendCrashReport(json: String): ApiResult<Unit> =
        execute(request(url("/v1/diagnostics/crash-reports")).post(json(json))) { }

    suspend fun updateDevice(change: DeviceChange): ApiResult<Me> =
        call(request(url("/v1/me/device")).patch(json(encode(DeviceChange.serializer(), change))), Me.serializer())

    /** "Odłącz to urządzenie". */
    suspend fun disconnectDevice(): ApiResult<Unit> = execute(request(url("/v1/me/device")).delete()) { }

    /** "Usuń mnie z domu". 409 `owner_cannot_leave` / `last_person`. */
    suspend fun leaveHousehold(): ApiResult<Unit> = execute(request(url("/v1/me/person")).delete()) { }

    // --- the household ---

    suspend fun renameHousehold(name: String): ApiResult<HouseholdView> =
        call(request(url("/v1/household")).patch(json(encode(NameChange.serializer(), NameChange(name)))),
            HouseholdView.serializer())

    /** Owner, confirmation used up. 409 `default_household` / `owner_missing`. */
    suspend fun deleteHousehold(): ApiResult<Unit> = execute(request(url("/v1/household")).delete()) { }

    suspend fun persons() = call(get(url("/v1/household/persons")), ListSerializer(Person.serializer()))

    /** Oneself freely, another person with the owner confirmation. */
    suspend fun renamePerson(personId: String, name: String) =
        call(request(url("/v1/household/persons/$personId")).patch(json(encode(NameChange.serializer(), NameChange(name)))),
            ListSerializer(Person.serializer()))

    /** Another person (owner confirmation). 409 `owner_cannot_leave`. */
    suspend fun removePerson(personId: String): ApiResult<Unit> =
        execute(request(url("/v1/household/persons/$personId")).delete()) { }

    /** One's own freely, another person's with the owner confirmation. */
    suspend fun renameDevice(deviceId: String, name: String) =
        call(request(url("/v1/household/devices/$deviceId")).patch(json(encode(NameChange.serializer(), NameChange(name)))),
            ListSerializer(Person.serializer()))

    /** One's own freely, another person's with the owner confirmation; 204 also when already revoked. */
    suspend fun revokeDevice(deviceId: String): ApiResult<Unit> =
        execute(request(url("/v1/household/devices/$deviceId")).delete()) { }

    /**
     * The household data export (a ZIP of the whole household), streamed into [out]; any device, once per 30 days per
     * household. 429 `export_limit_reached` with [nextExportAt], 409 `export_running`; an older backend: missing route.
     * A connection lost while copying is [ApiResult.Retry] (the server does not count a cut-off export).
     */
    suspend fun exportHousehold(out: OutputStream): ApiResult<Unit> =
        execute(request(url("/v1/household/export")).header("Accept", "application/zip, application/json").post(EMPTY),
            slowClient) { r -> r.body!!.byteStream().use { it.copyTo(out) }; out.flush() }

    /** A pairing code of the caller's person (48 h; voids its previous one). */
    // --- restore keys (a new phone without logging in, accounts plan §6) ---

    /** Creation options for this device's restore key. */
    suspend fun restoreKeyOptions(): ApiResult<RestoreOptions> =
        call(request(url("/v1/me/restore-key/options")).post(EMPTY), RestoreOptions.serializer())

    /** Stores this device's restore key (the registration response). 400 `invalid_restore_key`. */
    suspend fun putRestoreKey(credential: String): ApiResult<Unit> = execute(request(url("/v1/me/restore-key"))
        .put(json(encode(RestoreCredentialBody.serializer(), RestoreCredentialBody(credential))))) { }

    /** Request options for signing with a restore key (no token). */
    suspend fun restoreOptions(): ApiResult<RestoreOptions> =
        call(request(url("/v1/auth/restore/options"), authorize = false).post(EMPTY), RestoreOptions.serializer())

    /** The old phone's household for "Kim jesteś?". 403 `invalid_restore_key`, 409 `household_deleted`, 429. */
    suspend fun restore(credential: String): ApiResult<RestorePreview> =
        call(request(url("/v1/auth/restore"), authorize = false)
            .post(json(encode(RestoreCredentialBody.serializer(), RestoreCredentialBody(credential)))),
            RestorePreview.serializer())

    /**
     * The owner restores the deleted household their ticket opens (stage 8). Sent with this device's token when it has
     * one: a paused device of that household goes on (`token` null). 409 `nothing_to_restore`,
     * `household_not_deleted`, `restore_period_over`, `device_limit_reached`.
     */
    suspend fun restoreHousehold(request: HouseholdRestoreRequest): ApiResult<RestoredHousehold> =
        call(request(url("/v1/auth/household/restore")).post(json(encode(HouseholdRestoreRequest.serializer(), request))),
            RestoredHousehold.serializer())

    /** A paused device leaves for good (its person joins another household or logs in elsewhere). */
    suspend fun disconnectPaused(): ApiResult<Unit> = execute(request(url("/v1/devices/disconnect")).post(EMPTY)) { }

    /** A new device of the old phone's person. 403 `invalid_restore_key` / `owner_identity_required`, 409. */
    suspend fun rotate(request: RotateRequest): ApiResult<Session> =
        call(request(url("/v1/devices/rotate"), authorize = false).post(json(encode(RotateRequest.serializer(), request))),
            Session.serializer())

    suspend fun createPairingCode(): ApiResult<PairingCode> =
        call(request(url("/v1/household/pairing-codes")).post(EMPTY), PairingCode.serializer())

    /** A ticket of one of the owner's logins. 403 `invalid_ticket` / `owner_identity_required`. */
    suspend fun confirmOwner(ticket: String): ApiResult<OwnerConfirmation> =
        call(request(url("/v1/household/owner-confirmation")).post(json(encode(TicketRequest.serializer(), TicketRequest(ticket)))),
            OwnerConfirmation.serializer())

    /** [LoginRoles.PRIMARY] replaces the primary login, [LoginRoles.BACKUP] (an address) adds or replaces the backup. */
    suspend fun addLogin(ticket: String, role: String) =
        call(request(url("/v1/household/logins")).post(json(encode(NewLogin.serializer(), NewLogin(ticket, role)))),
            ListSerializer(OwnerLogin.serializer()))

    /** The backup address becomes the primary login. */
    suspend fun promoteLogin(loginId: String) =
        call(request(url("/v1/household/logins/$loginId/promote")).post(EMPTY), ListSerializer(OwnerLogin.serializer()))

    /** Removes the backup address. */
    suspend fun removeLogin(loginId: String): ApiResult<Unit> =
        execute(request(url("/v1/household/logins/$loginId")).delete()) { }

    /** Step one of a handover (owner, confirmation used up). */
    suspend fun proposeTransfer(personId: String): ApiResult<HouseholdView> =
        call(request(url("/v1/household/owner-transfer")).post(json(encode(TransferRequest.serializer(), TransferRequest(personId)))),
            HouseholdView.serializer())

    suspend fun cancelTransfer(): ApiResult<Unit> = execute(request(url("/v1/household/owner-transfer")).delete()) { }

    /** Step two, on the proposed person's device, with its own login. */
    suspend fun acceptTransfer(ticket: String): ApiResult<Me> =
        call(request(url("/v1/household/owner-transfer/accept")).post(json(encode(TicketRequest.serializer(), TicketRequest(ticket)))),
            Me.serializer())

    /** "Zostań właścicielem domu" in a migrated household. 403 `owner_claim_not_allowed`, 409 `owner_exists`. */
    suspend fun claimOwner(ticket: String): ApiResult<Me> =
        call(request(url("/v1/household/claim-owner")).post(json(encode(TicketRequest.serializer(), TicketRequest(ticket)))),
            Me.serializer())

    // --- captures ---

    suspend fun capture(captureId: String): ApiResult<CaptureView> =
        call(get(url("/v1/captures/$captureId")), CaptureView.serializer())

    /** The inbox: captures in the given states (server default: needs_decision, needs_attention), newest first. */
    suspend fun captures(statuses: List<String> = listOf(CaptureStates.NEEDS_DECISION, CaptureStates.NEEDS_ATTENTION)) =
        call(get(url("/v1/captures") { addQueryParameter("status", statuses.joinToString(",")) }),
            ListSerializer(CaptureView.serializer()))

    /** NEW or UPDATE for one extracted candidate; idempotent. */
    suspend fun resolve(captureId: String, index: Int, resolution: Resolution): ApiResult<CaptureView> =
        call(request(url("/v1/captures/$captureId/extracted/$index/resolution"))
            .put(json(ApiJson.encodeToString(Resolution.serializer(), resolution))), CaptureView.serializer())

    /**
     * Forces the extraction cascade again from the first LLM step; 202 with the capture now `processing`.
     * 409 `extraction_in_progress` / `no_llm_input`, 503 `llm_unavailable`.
     */
    /** One extracted recipe in full (compare before UPDATE); 404 `not_found` until processing finished; older server: missing route. */
    suspend fun extracted(captureId: String, index: Int): ApiResult<ExtractedRecipe> =
        call(get(url("/v1/captures/$captureId/extracted/$index")), ExtractedRecipe.serializer())

    suspend fun forceLlmExtraction(captureId: String): ApiResult<CaptureView> =
        call(request(url("/v1/captures/$captureId/llm-extraction")).post(EMPTY), CaptureView.serializer())

    /**
     * Deletes a capture that never became a recipe, with its attachments; 204. 404 `not_found` also when already
     * deleted; 409 `capture_applied` / `extraction_in_progress`.
     */
    suspend fun deleteCapture(captureId: String): ApiResult<Unit> =
        execute(request(url("/v1/captures/$captureId")).delete()) { }

    // --- recipes ---

    suspend fun recipeCandidates(title: String?, url: String?) =
        call(get(url("/v1/recipes/candidates") {
            title?.takeIf { it.isNotBlank() }?.let { addQueryParameter("title", it) }
            url?.takeIf { it.isNotBlank() }?.let { addQueryParameter("url", it) }
        }), ListSerializer(RecipeMatch.serializer()))

    /** One page of the sync feed; pass the saved `nextCursor` (preferred) or `updatedSince`. */
    suspend fun sync(cursor: String? = null, updatedSince: String? = null, limit: Int? = null) =
        call(get(url("/v1/recipes") {
            updatedSince?.let { addQueryParameter("updatedSince", it) }
            cursor?.let { addQueryParameter("cursor", it) }
            limit?.let { addQueryParameter("limit", it.toString()) }
        }), SyncPage.serializer())

    /** [etag]: the last ETag seen → 304 [ApiResult.NotModified] when the head did not change. */
    suspend fun recipe(recipeId: String, etag: String? = null): ApiResult<RecipeView> =
        call(get(url("/v1/recipes/$recipeId")).apply { etag?.let { header("If-None-Match", it) } }, RecipeView.serializer())

    suspend fun revisions(recipeId: String) =
        call(get(url("/v1/recipes/$recipeId/revisions")), ListSerializer(RevisionView.serializer()))

    /** "Statystyki dla nerdów"; 404 also for a deleted / merged recipe. */
    suspend fun extractionStats(recipeId: String) =
        call(get(url("/v1/recipes/$recipeId/extraction-stats")), ExtractionStats.serializer())

    suspend fun search(q: String) =
        call(get(url("/v1/recipes/search") { addQueryParameter("q", q) }), ListSerializer(SearchHit.serializer()))

    /** Blob bytes (`thumbnailBlob`); immutable, the caller caches them. */
    suspend fun blob(sha256: String): ApiResult<ByteArray> =
        execute(request(url("/v1/blobs/$sha256")).header("Accept", "*/*").get()) { r -> r.body!!.bytes() }

    /**
     * A recipe photo from the phone (`POST /v1/blobs`, already scaled down by [com.gatar.recipedealer.recipes.RecipePhoto]);
     * the server re-encodes it as WebP of at most 1280 px. [UploadedPhoto.ref] goes into `images[0]` with the next save.
     */
    suspend fun uploadPhoto(jpeg: ByteArray): ApiResult<UploadedPhoto> =
        call(request(url("/v1/blobs")).post(MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("image", "photo.jpg", jpeg.toRequestBody(JPEG)).build()), UploadedPhoto.serializer())

    /**
     * Speech-to-text of a reel's audio or a dictated recipe (`POST /v1/transcriptions`, Mistral on the server, up to
     * 90 s there; [language] an ISO 639-1 hint); the text goes into the capture's `raw.text`. An older server answers 404 ([com.gatar.recipedealer.ui.isMissingRoute]).
     */
    suspend fun transcribe(audio: ByteArray, mediaType: String, language: String? = null): ApiResult<Transcript> =
        call(request(url("/v1/transcriptions")).post(MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("audio", "audio.m4a", audio.toRequestBody(mediaType.toMediaType()))
            .apply { language?.let { addFormDataPart("language", it) } }.build()),
            Transcript.serializer(), slowClient)

    // --- tags ---

    suspend fun tags() = call(get(url("/v1/tags")), TagCatalog.serializer())

    suspend fun createCategory(change: CategoryChange) =
        call(request(url("/v1/tags/categories")).post(json(encode(CategoryChange.serializer(), change))), TagCatalog.serializer())

    suspend fun updateCategory(category: String, change: CategoryChange) =
        call(request(url("/v1/tags/categories/$category")).patch(json(encode(CategoryChange.serializer(), change))),
            TagCatalog.serializer())

    /** Also deletes its tags and their assignments. */
    suspend fun deleteCategory(category: String) =
        call(request(url("/v1/tags/categories/$category")).delete(), TagCatalog.serializer())

    suspend fun createTag(category: String, change: TagChange) =
        call(request(url("/v1/tags/categories/$category/tags")).post(json(encode(TagChange.serializer(), change))),
            TagCatalog.serializer())

    suspend fun updateTag(category: String, tag: String, change: TagChange) =
        call(request(url("/v1/tags/categories/$category/tags/$tag")).patch(json(encode(TagChange.serializer(), change))),
            TagCatalog.serializer())

    suspend fun deleteTag(category: String, tag: String) =
        call(request(url("/v1/tags/categories/$category/tags/$tag")).delete(), TagCatalog.serializer())

    /** Replaces the recipe's tags (no edit lock); the answer lists them in catalog order. */
    /**
     * "Report illustration" of an AI sketch: 202 (also when this device already reported it); 409 `no_dish_image`,
     * 429 `too_many_reports`.
     */
    suspend fun reportDishImage(recipeId: String, comment: String?): ApiResult<Unit> =
        execute(request(url("/v1/recipes/$recipeId/dish-image/report"))
            .post(json(encode(DishImageReport.serializer(), DishImageReport(comment?.trim()?.ifEmpty { null }))))) { }

    /** "Wyślij opinię": 201; 403 `feedback_disabled`; 429 `feedback_limit_reached`; 404 without code = old backend. */
    suspend fun sendFeedback(feedback: FeedbackRequest): ApiResult<FeedbackCreated> =
        call(request(url("/v1/feedback")).post(json(encode(FeedbackRequest.serializer(), feedback))),
            FeedbackCreated.serializer())

    suspend fun setRecipeTags(recipeId: String, tags: List<String>) =
        call(request(url("/v1/recipes/$recipeId/tags")).put(json(encode(RecipeTags.serializer(), RecipeTags(tags)))),
            RecipeTags.serializer())

    // --- editing ---

    suspend fun lock(recipeId: String): ApiResult<EditLock> =
        call(request(url("/v1/recipes/$recipeId/lock")).post(EMPTY), EditLock.serializer())

    /** Heartbeat: extends the 5 min lease. */
    suspend fun renewLock(recipeId: String, lockId: String): ApiResult<EditLock> =
        call(request(url("/v1/recipes/$recipeId/lock/$lockId")).put(EMPTY), EditLock.serializer())

    /** Idempotent. */
    suspend fun releaseLock(recipeId: String, lockId: String): ApiResult<Unit> =
        execute(request(url("/v1/recipes/$recipeId/lock/$lockId")).delete()) { }

    /** 201 new USER revision (new head) / 200 identical to the head; the server releases the lock either way. */
    suspend fun saveRevision(recipeId: String, lockId: String, ifMatch: String, recipe: JsonObject): ApiResult<RecipeView> =
        call(request(url("/v1/recipes/$recipeId/revisions"))
            .header("Lock-Id", lockId)
            .header("If-Match", ifMatch)
            .post(json(ApiJson.encodeToString(JsonObject.serializer(), recipe))), RecipeView.serializer())

    /** Soft delete inside an edit session. */
    suspend fun deleteRecipe(recipeId: String, lockId: String, ifMatch: String? = null): ApiResult<Unit> =
        execute(request(url("/v1/recipes/$recipeId")).header("Lock-Id", lockId)
            .apply { ifMatch?.let { header("If-Match", it) } }.delete()) { }

    // --- plumbing ---

    private fun url(path: String, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        (base + path).toHttpUrl().newBuilder().apply(query).build()

    private fun request(url: HttpUrl, authorize: Boolean = true) = Request.Builder().url(url).apply {
        if (authorize && !token.isNullOrBlank()) header("Authorization", "Bearer $token")
        header("Accept", "application/json")
    }

    private fun get(url: HttpUrl) = request(url).get()

    private fun <T> encode(serializer: KSerializer<T>, value: T) = ApiJson.encodeToString(serializer, value)

    /** Calls that wait for a slow server-side step (transcription). */
    private val slowClient by lazy { client.newBuilder().readTimeout(150, TimeUnit.SECONDS).build() }

    private suspend fun <T> call(b: Request.Builder, serializer: KSerializer<T>, via: OkHttpClient = client): ApiResult<T> =
        execute(b, via) { r -> ApiJson.decodeFromString(serializer, r.body!!.string()) }

    private suspend fun <T> execute(b: Request.Builder, via: OkHttpClient = client, parse: (Response) -> T): ApiResult<T> =
        withContext(Dispatchers.IO) {
        try {
            via.newCall(b.build()).execute().use { r ->
                when (r.code) {
                    in 200..299 -> ApiResult.Ok(parse(r), r.code, r.header("ETag"))
                    304 -> ApiResult.NotModified
                    in 500..599 -> serverFailure(r.code, r.body?.string().orEmpty())
                    else -> failure(r.code, r.body?.string().orEmpty())
                }
            }.also { if (it is ApiResult.Unauthorized) onUnauthorized(it.reason, it.restorableUntil) }
        } catch (e: IOException) {
            ApiResult.Retry("${e.javaClass.simpleName}: ${e.message}")
        } catch (e: SerializationException) {
            ApiResult.Failed(0, "invalid_response", listOfNotNull(e.message))
        } catch (e: IllegalArgumentException) {
            ApiResult.Failed(0, "invalid_url", listOfNotNull(e.message))
        }
    }

    /**
     * `{"error": "<code>", "details": [...]}`, or the 409 lock shape `{"error": "locked", "lockedBy", "expiresAt"}`.
     * 401 / 403 with an endpoint-specific code (`invalid_code`, `owner_confirmation_required`, …) and 429 with a
     * code (login limits) are answers for the user, not a dead token or a reason to retry. 401 `device_revoked` is a
     * dead token with its reason.
     */
    private fun failure(code: Int, body: String): ApiResult<Nothing> {
        val o = runCatching { ApiJson.parseToJsonElement(body).jsonObject }.getOrNull()
        fun str(key: String) = (o?.get(key) as? JsonPrimitive)?.contentOrNull
        val error = str("error")
        if ((code == 401 || code == 403) && (error == null || error == ApiErrors.UNAUTHORIZED)) return ApiResult.Unauthorized(code)
        if (code == 403 && error == ApiErrors.HOUSEHOLD_DELETED) {
            return ApiResult.Unauthorized(code, RevokeReasons.PAUSED, str("restorableUntil"))
        }
        if (code == 401 && error == ApiErrors.DEVICE_REVOKED) return ApiResult.Unauthorized(code, str("reason") ?: RevokeReasons.DEVICE)
        if (code == 429 && error == null) return ApiResult.Retry("HTTP 429")
        if (code == 409 && error == "locked") return ApiResult.Locked(str("lockedBy"), str("expiresAt"))
        val details = (o?.get("details") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        return ApiResult.Failed(code, error, details).also { it.body = o }
    }

    /** 5xx is retryable, except the 503s that a retry does not help (no API key, a login switched off). */
    private fun serverFailure(code: Int, body: String): ApiResult<Nothing> {
        val f = failure(code, body)
        return if (f is ApiResult.Failed && f.error in FINAL_503) f else ApiResult.Retry("HTTP $code")
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        val JPEG = "image/jpeg".toMediaType()
        val EMPTY: RequestBody = ByteArray(0).toRequestBody(null)
        val FINAL_503 = setOf(ApiErrors.LLM_UNAVAILABLE, ApiErrors.GOOGLE_DISABLED, ApiErrors.EMAIL_LOGIN_DISABLED)
        fun json(s: String) = s.toRequestBody(JSON)
    }
}
