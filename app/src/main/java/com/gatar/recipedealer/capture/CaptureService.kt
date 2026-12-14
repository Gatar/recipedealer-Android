package com.gatar.recipedealer.capture

import com.gatar.recipedealer.R
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.gatar.recipedealer.Notifications
import com.gatar.recipedealer.container
import com.gatar.recipedealer.share.Route
import com.gatar.recipedealer.share.ShareRequest
import com.gatar.recipedealer.store.CaptureStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * `shortService` foreground service that runs the captures started by shares (several at once are fine). Stops
 * when the last one is done. Android 11–13 have no `shortService` type and no system limit: there it runs untyped
 * with its own limit of the same length ([LEGACY_LIMIT_MS], restarted by each new capture, as `startForeground` is). Its WebViews are off-screen (no window), created on the main thread.
 */
class CaptureService : LifecycleService() {
    private val running = mutableMapOf<String, Job>()
    private var legacyTimeout: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val id = intent?.getStringExtra(EXTRA_ID)
        val processor = container.processor
        val job = id?.let(processor::loadJob)
        if (job == null || running.containsKey(job.id)) {
            if (running.isEmpty()) stopSelf()
            return START_NOT_STICKY
        }
        val notification = Notifications.progress(this, running.size + 1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(Notifications.PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } else {
            startForeground(Notifications.PROGRESS_ID, notification)
            legacyTimeout?.cancel()
            legacyTimeout = lifecycleScope.launch { delay(LEGACY_LIMIT_MS); giveUp() }
        }
        running[job.id] = lifecycleScope.launch {
            try {
                val entry = processor.run(job)
                ResultNotifier.finish(this@CaptureService, entry, container::send)
            } finally {
                running.remove(job.id)
                if (running.isEmpty()) stopSelf() else updateProgress()
            }
        }
        return START_NOT_STICKY
    }

    private fun updateProgress() {
        getSystemService(android.app.NotificationManager::class.java)
            .notify(Notifications.PROGRESS_ID, Notifications.progress(this, running.size))
    }

    /** The short-service limit (~3 min) was reached: give up on what is still running. */
    override fun onTimeout(startId: Int) = giveUp()

    override fun onTimeout(startId: Int, fgsType: Int) = giveUp()

    private fun giveUp() {
        running.keys.toList().forEach { id ->
            container.store.updateState(id) { it.copy(status = CaptureStatus.FAILED, error = getString(R.string.capture_timeout)) }
        }
        running.values.forEach { it.cancel() }
        stopSelf()
    }

    companion object {
        private const val EXTRA_ID = "captureId"

        /** The `shortService` limit (about 3 minutes), applied by the service itself below Android 14. */
        internal const val LEGACY_LIMIT_MS = 3 * 60_000L

        /** Saves the job and starts processing it. Call from a visible activity (foreground-service start rules). */
        fun start(context: Context, request: ShareRequest, route: Route) {
            val processor = context.container.processor
            processor.saveJob(CaptureJob(request, route, context.container.store.filesDir(request.captureId)))
            restart(context, request.captureId)
        }

        /**
         * (Re)processes a capture whose job is saved. Should the system refuse the foreground service, the capture is
         * processed in the app scope instead (the process usually lives long enough) rather than left hanging.
         */
        fun restart(context: Context, captureId: String) {
            val c = context.container
            c.store.updateState(captureId) { it.copy(status = CaptureStatus.EXTRACTING, error = null) }
            try {
                context.startForegroundService(Intent(context, CaptureService::class.java).putExtra(EXTRA_ID, captureId))
            } catch (e: IllegalStateException) {
                Log.w("CaptureService", "foreground service refused, processing in the app scope", e)
                val job = c.processor.loadJob(captureId) ?: return
                c.appScope.launch(Dispatchers.Main) {
                    val entry = c.processor.run(job)
                    ResultNotifier.finish(context.applicationContext, entry, c::send)
                }
            }
        }
    }
}
