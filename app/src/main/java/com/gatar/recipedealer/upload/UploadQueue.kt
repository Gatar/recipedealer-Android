package com.gatar.recipedealer.upload

import com.gatar.recipedealer.AppContainer
import com.gatar.recipedealer.crash.CrashContext
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.R
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.gatar.recipedealer.Notifications
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.CaptureStates
import com.gatar.recipedealer.api.Resolution
import com.gatar.recipedealer.recipes.SyncWorker
import com.gatar.recipedealer.container
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.settings.AppSettings
import com.gatar.recipedealer.store.CaptureStatus
import java.util.concurrent.TimeUnit

/**
 * Offline queue: one unique WorkManager job per capture (same captureId on every retry → idempotent PUT),
 * network constraint, exponential backoff for 429 / 5xx / network errors.
 */
object UploadQueue {
    private const val TAG = "upload"
    private const val KEY_ID = "captureId"
    const val MAX_ATTEMPTS = 12

    fun senderFor(s: AppSettings): CaptureSender =
        if (s.hasBackend) HttpCaptureSender(s.baseUrl, s.token, s.translateTo) else LocalCaptureSender()

    /** [quiet]: a resume at app start; preview mode then does not open the account gate again. */
    fun enqueue(context: Context, id: String, quiet: Boolean = false) {
        val c = context.container
        if (c.settings.current.hasBackend && !c.settings.current.signedIn) {
            // preview mode (accounts plan §3): kept here, nothing goes to the server; a login resumes it
            c.store.updateState(id) { it.copy(status = CaptureStatus.QUEUED, error = null, needsAuth = true) }
            if (!quiet) c.accountGate.value = true
            return
        }
        context.container.store.updateState(id) { it.copy(status = CaptureStatus.QUEUED, error = null, needsAuth = false) }
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInputData(workDataOf(KEY_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("upload-$id", ExistingWorkPolicy.KEEP, request)
    }

    /** Queued captures whose work may be gone (app start, a changed backend) and, after a token change, those blocked by auth. */
    fun resume(context: Context, includeAuthFailures: Boolean) {
        context.container.store.entries.value
            .filter { it.capture != null && (it.state.status == CaptureStatus.QUEUED || (includeAuthFailures && it.state.needsAuth)) }
            .forEach { enqueue(context, it.id, quiet = true) }
    }

    /**
     * 401 / 403: stop the queue until a new login; the app opens the welcome screen. Notifies once per rejection.
     * [revokedReason] (401 `device_revoked`): the device, its person or its household was removed; the welcome screen
     * says which.
     */
    fun pauseForAuth(context: Context, revokedReason: String? = null, restorableUntil: String? = null) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
        val settings = context.container.settings
        if (settings.current.authRejected) {
            // a later answer may know more: the restore date of a paused device, or the device was disconnected
            if (revokedReason != null && (revokedReason != settings.current.revokedReason ||
                    (restorableUntil != null && restorableUntil != settings.current.restorableUntil))) {
                settings.update { it.copy(revokedReason = revokedReason, restorableUntil = restorableUntil.orEmpty()) }
            }
            return
        }
        settings.update {
            it.copy(authRejected = true, revokedReason = revokedReason.orEmpty(), restorableUntil = restorableUntil.orEmpty())
        }
        Notifications.authNeeded(context)
    }

    /** A paused device works again (its household was restored): the queue goes on. */
    fun resumeAfterRestore(context: Context) {
        context.container.settings.update { it.copy(authRejected = false, revokedReason = "", restorableUntil = "") }
        Notifications.cancelAuth(context)
        resume(context, includeAuthFailures = true)
    }

    internal fun id(data: androidx.work.Data) = data.getString(KEY_ID)

    fun scheduleStatusNow(context: Context, id: String) = scheduleStatus(context, id, delaySeconds = 0)

    fun scheduleStatus(context: Context, id: String, delaySeconds: Long = 30) {
        val request = OneTimeWorkRequestBuilder<StatusWorker>()
            .setInputData(workDataOf(KEY_ID to id))
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("status-$id", ExistingWorkPolicy.REPLACE, request)
    }
}

class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = UploadQueue.id(inputData) ?: return Result.failure()
        val c = applicationContext.container
        val entry = c.store.get(id) ?: return Result.failure()
        if (entry.state.status == CaptureStatus.SENT) return Result.success()
        CrashContext.captureStarted(id, entry.capture?.source?.type?.name, entry.capture?.source?.url, null, null, "upload")
        try {
            return upload(c, id, entry)
        } finally {
            CrashContext.captureEnded(id)
        }
    }

    private suspend fun upload(c: AppContainer, id: String, entry: CaptureEntry): Result {
        return when (val r = CaptureUploadRunner(c.store, Texts.of(applicationContext)).upload(id, UploadQueue.senderFor(c.settings.current))) {
            is SendResult.Accepted -> {
                if (r.destination != LocalCaptureSender.DESTINATION) {
                    // the server stores a decision sent before processing ends: the usual single recipe needs nothing more
                    if (entry.state.asNew) c.backend()?.resolve(id, 0, Resolution.new())
                    UploadQueue.scheduleStatus(applicationContext, id)
                }
                Result.success()
            }
            is SendResult.Retry -> if (runAttemptCount + 1 >= UploadQueue.MAX_ATTEMPTS) {
                c.store.updateState(id) {
                    it.copy(status = CaptureStatus.FAILED, error = applicationContext.getString(R.string.upload_failed_attempts, UploadQueue.MAX_ATTEMPTS,
                        CaptureUploadRunner.retryReason(r.reason, Texts.of(applicationContext))))
                }
                Result.failure()
            } else Result.retry()
            is SendResult.Unauthorized -> {
                UploadQueue.pauseForAuth(applicationContext, r.reason)
                Result.failure()
            }
            is SendResult.Invalid, SendResult.TooLarge -> Result.failure()
        }
    }
}

/**
 * `GET /v1/captures/{id}` after the upload until processing ends; then a notification when the user has to decide
 * (`needs_decision`) or help (`needs_attention`), so the capture does not wait silently.
 */
class StatusWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val id = UploadQueue.id(inputData) ?: return Result.failure()
        val c = applicationContext.container
        val before = c.store.get(id)?.state?.backendStatus
        val view = when (val r = c.inbox.load(id)) {
            is ApiResult.Ok -> r.value
            is ApiResult.Retry -> return if (runAttemptCount < 8) Result.retry() else Result.success()
            is ApiResult.Unauthorized -> { UploadQueue.pauseForAuth(applicationContext, r.reason, r.restorableUntil); return Result.failure() }
            else -> return Result.success()
        }
        val pending = view.status == CaptureStates.ACCEPTED || view.status == CaptureStates.PROCESSING
        if (pending) return if (runAttemptCount < 8) Result.retry() else Result.success()
        if (view.status == CaptureStates.NEEDS_DECISION && c.store.get(id)?.state?.asNew == true) {
            // "Wyślij jako nowy": the rest of the candidates (a page with several recipes) without asking
            val r = c.inbox.resolveAllAsNew(view)
            if (r is ApiResult.Ok) {
                // the server tags the new recipes before `done`: sync then
                if (Inbox.isPending(r.value.status)) return Result.retry()
                SyncWorker.syncNow(applicationContext)
                return Result.success()
            }
            c.inbox.load(id)
        }
        // also without "Wyślij jako nowy": the backend turns a candidate that matches no recipe into a new one by itself
        if (view.status == CaptureStates.DONE) SyncWorker.syncNow(applicationContext)
        if (view.status != before && Inbox.needsUser(view)) {
            c.store.get(id)?.let { Notifications.decisionNeeded(applicationContext, it.id, it.title ?: view.title, view) }
        }
        return Result.success()
    }
}
