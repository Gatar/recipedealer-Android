package com.gatar.recipedealer.ui

import android.content.Context
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiErrors
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.CaptureStates
import com.gatar.recipedealer.api.CaptureView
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
    is ApiResult.Retry -> context.getString(R.string.api_offline, r.reason)
    is ApiResult.Locked -> context.getString(R.string.edit_locked_by, r.lockedBy ?: "?")
    is ApiResult.Failed -> accountErrorText(context, r) ?: when (r.error) {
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

/** Login, registration, password, household: the Polish text says it all, without the server's English details. */
private fun accountErrorText(context: Context, r: ApiResult.Failed): String? = when (r.error) {
    ApiErrors.HOUSEHOLD_LIMIT_REACHED -> context.getString(R.string.auth_household_limit_reached)
    ApiErrors.INVALID_INVITATION_CODE -> context.getString(R.string.auth_invalid_invitation_code)
    ApiErrors.OWNER_REQUIRED -> context.getString(R.string.api_owner_required)
    ApiErrors.LAST_OWNER -> context.getString(R.string.api_last_owner)
    ApiErrors.DEFAULT_HOUSEHOLD -> context.getString(R.string.api_default_household)
    ApiErrors.EMAIL_EXISTS -> context.getString(R.string.api_email_exists)
    ApiErrors.EMAIL_REQUIRED -> context.getString(R.string.api_email_required)
    ApiErrors.MEMBER_EMAIL_REQUIRED -> context.getString(R.string.api_member_email_required)
    ApiErrors.INVALID_LOGIN_CODE -> context.getString(R.string.auth_invalid_login_code)
    ApiErrors.INVALID_CREDENTIALS -> context.getString(
        if (r.code == 403) R.string.auth_wrong_current_password else R.string.auth_invalid_credentials)
    ApiErrors.REGISTRATION_DISABLED -> context.getString(R.string.auth_registration_disabled)
    ApiErrors.INVALID_REGISTRATION_CODE -> context.getString(R.string.auth_invalid_registration_code)
    ApiErrors.USER_EXISTS -> context.getString(R.string.auth_user_exists)
    ApiErrors.USER_LIMIT_REACHED -> context.getString(R.string.auth_user_limit_reached)
    ApiErrors.TOO_MANY_REQUESTS -> context.getString(R.string.auth_too_many_requests)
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
 * `CaptureView.reason`; the server's `message` is shown next to it unless [noRecipeText] explains the reason better.
 * With `AWAITING_EXTRACTION` the server (2026-12-01) may say why there is no recipe ([noRecipeReason]).
 */
fun backendReasonText(context: Context, reason: String?, noRecipeReason: String? = null): String? =
    noRecipeText(context, reason, noRecipeReason) ?: when (reason) {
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
