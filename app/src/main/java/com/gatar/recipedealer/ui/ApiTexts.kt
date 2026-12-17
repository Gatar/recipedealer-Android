package com.gatar.recipedealer.ui

import android.content.Context
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiErrors
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.CaptureStates
import com.gatar.recipedealer.api.CaptureView
import com.gatar.recipedealer.api.nextExportAt
import com.gatar.recipedealer.inbox.Inbox

/**
 * A 404 without the backend's own `not_found` code: the route itself is missing (a backend from before the
 * feature), not the object it names.
 */
fun isMissingRoute(r: ApiResult<*>) = r is ApiResult.Failed && r.code == 404 && r.error != ApiErrors.NOT_FOUND

/** Polish text for a failed backend call; null for success. */
fun apiErrorText(context: Context, r: ApiResult<*>): String? = when (r) {
    is ApiResult.Ok, ApiResult.NotModified -> null
    is ApiResult.Unauthorized -> context.getString(R.string.health_unauthorized)
    // no exception names on screen (D5-9): an exception is a connection problem; an HTTP status stays
    is ApiResult.Retry -> if (r.reason.startsWith("HTTP")) context.getString(R.string.api_offline, r.reason)
        else context.getString(R.string.api_no_connection)
    is ApiResult.Locked -> context.getString(R.string.edit_locked_by, r.lockedBy ?: "?")
    is ApiResult.Failed -> accountErrorText(context, r) ?: limitErrorText(context, r) ?: when (r.error) {
        Inbox.NO_BACKEND.error -> context.getString(R.string.api_no_backend)
        ApiErrors.RECIPE_GONE -> context.getString(R.string.api_recipe_gone)
        ApiErrors.ALREADY_RESOLVED -> context.getString(R.string.api_already_resolved)
        ApiErrors.NOT_FOUND -> context.getString(R.string.api_not_found)
        ApiErrors.EXTRACTION_IN_PROGRESS -> context.getString(R.string.api_extraction_in_progress)
        ApiErrors.NO_LLM_INPUT -> context.getString(R.string.api_no_llm_input)
        ApiErrors.LLM_UNAVAILABLE -> context.getString(R.string.api_llm_unavailable)
        ApiErrors.CAPTURE_APPLIED -> context.getString(R.string.api_capture_applied)
        ApiErrors.CAPTURE_ID_TAKEN -> context.getString(R.string.api_capture_id_taken)
        ApiErrors.RECIPE_LIMIT_REACHED -> context.getString(R.string.api_recipe_limit_reached)
        ApiErrors.LLM_BUDGET_EXCEEDED -> context.getString(R.string.api_llm_budget_exceeded)
        else -> null
    }.let { text -> listOfNotNull(text ?: "HTTP ${r.code}: ${r.error ?: "?"}", r.details.joinToString("\n").ifEmpty { null }).joinToString("\n") }
}

/** Plan limits and the retry rule (backend 2026-12-08): the Polish text says it all, without the English details. */
private fun limitErrorText(context: Context, r: ApiResult.Failed): String? = when (r.error) {
    ApiErrors.LLM_BUDGET_EXCEEDED -> r.details.firstNotNullOfOrNull { aiLimitText(context, it) }
        ?: context.getString(R.string.api_llm_budget_exceeded)
    ApiErrors.NOT_RETRYABLE -> context.getString(R.string.api_not_retryable)
    ApiErrors.RETRY_LIMIT_REACHED -> context.getString(R.string.api_retry_limit_reached)
    ApiErrors.RECIPE_TOO_LARGE -> context.getString(R.string.api_recipe_too_large)
    else -> null
}

/**
 * Which AI limit stopped a reading, from the server's English message (`ProcessingService` constants, also the
 * details of a 409 `llm_budget_exceeded`); null for another message.
 */
private fun aiLimitText(context: Context, message: String?): String? = when {
    message == null -> null
    message.startsWith(AI_LIMIT_MESSAGE) -> context.getString(R.string.limit_ai_recipes)
    message.startsWith(MISS_LIMIT_MESSAGE) -> context.getString(R.string.limit_ai_misses)
    message.startsWith(BUDGET_MESSAGE) -> context.getString(R.string.limit_ai_budget)
    else -> null
}

private const val AI_LIMIT_MESSAGE = "The household used the AI recipes of its plan"
private const val MISS_LIMIT_MESSAGE = "Too many AI readings found no recipe"
private const val BUDGET_MESSAGE = "The household used its monthly budget"
/** `EmailCodes.tooMany` on the server: too many code mails, not wrong attempts. */
private const val TOO_MANY_CODES = "too many codes"
private const val RECIPE_LIMIT_MESSAGE = "The household has reached its recipe limit"

/**
 * A Polish text that says everything the server's English `message` says, so the message is not shown: why no
 * recipe was found, or which limit a waiting capture waits for. Null otherwise.
 */
fun replacesMessage(context: Context, reason: String?, noRecipeReason: String?, message: String?): String? =
    noRecipeText(context, reason, noRecipeReason) ?: when (reason) {
        Inbox.LLM_BUDGET_EXCEEDED -> aiLimitText(context, message)
        // waiting before the AI step (no recipe read yet); a NEW refused at the limit has its own text
        Inbox.RECIPE_LIMIT_REACHED -> context.getString(R.string.limit_recipes_waiting)
            .takeIf { message?.startsWith(RECIPE_LIMIT_MESSAGE) == true }
        else -> null
    }

/** Logins, sessions, households: the Polish text says it all, without the server's English details. */
/** 429 on sending a code mail: the user may still enter a code from an earlier mail. */
fun tooManyCodes(r: ApiResult<*>) =
    r is ApiResult.Failed && r.error == ApiErrors.TOO_MANY_REQUESTS && r.details.any { it.startsWith(TOO_MANY_CODES) }

private fun accountErrorText(context: Context, r: ApiResult.Failed): String? = when (r.error) {
    ApiErrors.HOUSEHOLD_LIMIT_REACHED -> context.getString(R.string.auth_household_limit_reached)
    ApiErrors.EXPORT_LIMIT_REACHED -> r.nextExportAt()?.let { context.getString(R.string.export_limit, longDate(it)) }
        ?: context.getString(R.string.export_limit_no_date)
    ApiErrors.EXPORT_RUNNING -> context.getString(R.string.export_running)
    ApiErrors.DEFAULT_HOUSEHOLD -> context.getString(R.string.api_default_household)
    // the server's details tell the limit on code mails ("too many codes") from the one on wrong codes (D3-5)
    ApiErrors.TOO_MANY_REQUESTS -> context.getString(
        if (tooManyCodes(r)) R.string.auth_too_many_codes else R.string.auth_too_many_requests)
    ApiErrors.GOOGLE_DISABLED -> context.getString(R.string.auth_google_disabled)
    ApiErrors.INVALID_GOOGLE_TOKEN -> context.getString(R.string.auth_invalid_google_token)
    GOOGLE_FAILED -> context.getString(R.string.auth_google_failed, r.details.firstOrNull() ?: "?")
    ApiErrors.EMAIL_LOGIN_DISABLED -> context.getString(R.string.auth_email_login_disabled)
    ApiErrors.EMAIL_DOMAIN_INVALID -> context.getString(R.string.auth_email_domain_invalid, "?")
    ApiErrors.INVALID_CODE -> context.getString(R.string.auth_invalid_code)
    ApiErrors.INVALID_TICKET -> context.getString(R.string.auth_ticket_expired)
    ApiErrors.INVALID_PAIRING_CODE -> context.getString(R.string.auth_invalid_pairing_code)
    ApiErrors.EMAIL_HAS_HOUSEHOLD -> context.getString(R.string.auth_email_has_household)
    ApiErrors.HOUSEHOLD_DELETED -> context.getString(R.string.auth_household_deleted)
    ApiErrors.NOTHING_TO_RESTORE -> context.getString(R.string.api_nothing_to_restore)
    ApiErrors.RESTORE_PERIOD_OVER -> context.getString(R.string.api_restore_period_over)
    ApiErrors.HOUSEHOLD_NOT_DELETED -> context.getString(R.string.api_household_not_deleted)
    ApiErrors.DEVICE_LIMIT_REACHED -> context.getString(R.string.auth_device_limit_reached)
    ApiErrors.OWNER_CONFIRMATION_REQUIRED -> context.getString(R.string.api_owner_confirmation_required)
    ApiErrors.OWNER_IDENTITY_REQUIRED -> context.getString(R.string.api_owner_identity_required)
    ApiErrors.OWNER_REQUIRED -> context.getString(R.string.api_owner_required)
    ApiErrors.OWNER_MISSING -> context.getString(R.string.api_owner_missing)
    ApiErrors.OWNER_EXISTS -> context.getString(R.string.api_owner_exists)
    ApiErrors.OWNER_CLAIM_NOT_ALLOWED -> context.getString(R.string.api_owner_claim_not_allowed)
    ApiErrors.OWNER_CANNOT_LEAVE -> context.getString(R.string.api_owner_cannot_leave)
    ApiErrors.LAST_PERSON -> context.getString(R.string.api_last_person)
    ApiErrors.ALREADY_PRIMARY -> context.getString(R.string.api_already_primary)
    ApiErrors.PRIMARY_LOGIN_REQUIRED -> context.getString(R.string.api_primary_login_required)
    else -> null
}

/** `CaptureView.status` for the user. */
fun backendStatusLabel(context: Context, status: String): String = when (status) {
    CaptureStates.ACCEPTED -> context.getString(R.string.backend_accepted)
    CaptureStates.PROCESSING -> context.getString(R.string.backend_processing)
    CaptureStates.NEEDS_DECISION -> context.getString(R.string.backend_needs_decision)
    CaptureStates.NEEDS_ATTENTION -> context.getString(R.string.backend_needs_attention)
    CaptureStates.DONE -> context.getString(R.string.backend_done)
    else -> status
}

/** How "Ponownie odczytaj AI" ended, from the capture after [Inbox.rereadAndWait]. */
fun rereadResultText(context: Context, v: CaptureView): String = context.getString(when {
    Inbox.isPending(v.status) -> R.string.reread_still_running
    v.status == CaptureStates.NEEDS_ATTENTION -> R.string.reread_failed
    v.message?.startsWith(Inbox.NO_COMPLETE_RECIPE) == true -> R.string.reread_no_change
    else -> R.string.reread_done
})

/**
 * `CaptureView.reason`; the server's `message` is shown next to it unless [replacesMessage] explains the reason better.
 * With `AWAITING_EXTRACTION` the server (2026-12-01) may say why there is no recipe ([noRecipeReason]).
 */
fun backendReasonText(context: Context, reason: String?, noRecipeReason: String? = null, message: String? = null): String? =
    replacesMessage(context, reason, noRecipeReason, message) ?: when (reason) {
    Inbox.PROCESSING_FAILED -> context.getString(R.string.reason_processing_failed)
    Inbox.AWAITING_EXTRACTION -> context.getString(R.string.reason_awaiting_extraction)
    Inbox.LLM_UNAVAILABLE -> context.getString(R.string.reason_llm_unavailable)
    Inbox.LLM_REQUEST_REJECTED -> context.getString(R.string.reason_llm_request_rejected)
    Inbox.TARGET_GONE -> context.getString(R.string.reason_target_gone)
    Inbox.RECIPE_LIMIT_REACHED -> context.getString(R.string.reason_recipe_limit_reached)
    Inbox.LLM_BUDGET_EXCEEDED -> context.getString(R.string.reason_llm_budget_exceeded)
    else -> reason
}

/** Why the server found no recipe, in Polish; null without a known reason (older backend, other states). */
fun noRecipeText(context: Context, reason: String?, noRecipeReason: String?): String? {
    if (reason != Inbox.AWAITING_EXTRACTION) return null
    return when (noRecipeReason) {
        "only_title" -> context.getString(R.string.no_recipe_only_title)
        "elsewhere" -> context.getString(R.string.no_recipe_elsewhere)
        "incomplete" -> context.getString(R.string.no_recipe_incomplete)
        "not_food" -> context.getString(R.string.no_recipe_not_food)
        else -> null
    }
}

/** "11 stycznia 2027" / "11 January 2027" in the app's language; the ISO text itself when it does not parse. */
fun longDate(iso: String): String = runCatching {
    java.time.Instant.parse(iso).atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG).withLocale(java.util.Locale.getDefault()))
}.getOrDefault(iso)
