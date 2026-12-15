package com.gatar.recipedealer.crash

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.container
import com.gatar.recipedealer.ui.isMissingRoute

/**
 * Sends the reports of the current environment that may go (consent "always", or approved once), up to
 * [CrashConsent.MAX_PER_DAY] a day; reports of the other environment wait until it is chosen again. With the device
 * token when signed in, else without one (preview mode: the second exception from "nothing before a login",
 * accounts.md). 400 / 413: dropped; 429: kept for the next start; an older backend or no network: retried.
 */
class CrashReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val consent = CrashReporter.consent
        val store = CrashReporter.store
        if (consent.current == CrashConsent.State.NEVER) {
            store.deleteAll()
            return Result.success()
        }
        val c = applicationContext.container
        if (!c.clientSwitches.crashReports()) return Result.success()
        val env = c.environment.name
        val always = consent.current == CrashConsent.State.ALWAYS
        val due = store.all().filter { it.crash.environment == env && (always || it.crash.approved) }
        if (due.isEmpty()) return Result.success()
        val client = c.backend() ?: c.anonymousBackend()
        for (entry in due) {
            if (!consent.trySend()) return Result.success()
            when (val r = client.sendCrashReport(CrashJson.encodeToString(CrashReportBody.serializer(), entry.crash.report))) {
                is ApiResult.Ok -> store.delete(entry)
                is ApiResult.Failed -> when {
                    r.code == 429 -> return Result.success()
                    isMissingRoute(r) -> return Result.retry()
                    else -> store.delete(entry)
                }
                is ApiResult.Retry -> return Result.retry()
                else -> return Result.success()
            }
        }
        return Result.success()
    }
}
