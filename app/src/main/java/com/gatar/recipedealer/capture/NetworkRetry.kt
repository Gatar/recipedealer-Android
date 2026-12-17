package com.gatar.recipedealer.capture

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gatar.recipedealer.container
import com.gatar.recipedealer.store.CaptureStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * A web page shared while the phone was offline (A2-05): the page could not load, so the capture waits
 * ([com.gatar.recipedealer.store.CaptureState.waitingForNetwork], its job kept) and is read again by [NetworkRetryWorker]
 * once the phone is online; a usable result is then sent as usual.
 */
object NetworkRetry {
    private const val WORK = "capture-network-retry"

    /** A validated internet connection (not just a network without internet). */
    fun online(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<NetworkRetryWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
    }

    /** App start: captures still waiting (the work may be gone). */
    fun resume(context: Context) {
        if (context.container.store.entries.value.any { it.state.waitingForNetwork }) schedule(context)
    }
}

class NetworkRetryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext.container
        for (entry in c.store.entries.value.filter { it.state.waitingForNetwork }) {
            val job = c.processor.loadJob(entry.id)
            if (job == null) {
                c.store.updateState(entry.id) { it.copy(waitingForNetwork = false) }
                continue
            }
            c.store.updateState(entry.id) { it.copy(status = CaptureStatus.EXTRACTING, error = null, waitingForNetwork = false) }
            // the page loads in an off-screen WebView, which lives on the main thread
            val result = withContext(Dispatchers.Main) { c.processor.run(job) }
            ResultNotifier.finish(applicationContext, result, c::send)
        }
        // offline again meanwhile (or a network without internet): try later
        return if (c.store.entries.value.any { it.state.waitingForNetwork } && runAttemptCount < MAX_ATTEMPTS) Result.retry()
            else Result.success()
    }

    private companion object {
        const val MAX_ATTEMPTS = 8
    }
}
