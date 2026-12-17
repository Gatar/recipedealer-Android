package com.gatar.recipedealer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.gatar.recipedealer.api.CaptureStates
import com.gatar.recipedealer.api.CaptureView
import com.gatar.recipedealer.settings.AppEnvironment
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.ui.replacesMessage

object Notifications {
    private const val CH_PROGRESS = "capture_progress"
    private const val CH_RESULT = "capture_result"
    const val PROGRESS_ID = 1

    /** "STAGE" in the notification header while the app talks to stage; null on production. */
    private fun stageText(context: Context): String? =
        context.getString(R.string.env_banner).takeIf { context.container.environment == AppEnvironment.STAGE }

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, context.getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(
            NotificationChannel(CH_RESULT, context.getString(R.string.channel_result), NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun progress(context: Context, running: Int): Notification =
        NotificationCompat.Builder(context, CH_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_recipe)
            .setSubText(stageText(context))
            .setContentTitle(context.getString(R.string.notif_progress_title))
            .setContentText(context.resources.getQuantityString(R.plurals.notif_progress_text, running, running))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .build()

    /** "Saved · <title>" (the capture is being sent): tap → the capture. */
    fun saved(context: Context, entry: CaptureEntry, text: String?) {
        val title = context.getString(R.string.notif_saved, entry.title ?: context.getString(R.string.untitled))
        val b = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat_recipe)
            .setSubText(stageText(context))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openCapture(context, entry.id))
            .setAutoCancel(true)
        notify(context, entry.id, b.build())
    }

    /** Preview mode: the capture waits for an account. Tap → the account gate. */
    fun accountNeeded(context: Context, entry: CaptureEntry) {
        val text = context.getString(R.string.notif_account_text)
        val n = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat_recipe)
            .setSubText(stageText(context))
            .setContentTitle(context.getString(R.string.notif_account_title, entry.title ?: context.getString(R.string.untitled)))
            .setContentText(text)
            .setContentIntent(PendingIntent.getActivity(context, entry.id.hashCode() + 2,
                MainActivity.openLoginIntent(context, MainActivity.GATE_CAPTURE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .build()
        notify(context, entry.id, n)
    }

    /** Extraction failed: tap → [tapIntent] (the visible WebView for web pages, else the preview). */
    fun failed(context: Context, entry: CaptureEntry, text: String, tapIntent: PendingIntent? = null, title: String? = null) {
        val n = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat_recipe)
            .setSubText(stageText(context))
            .setContentTitle(title ?: context.getString(R.string.notif_failed, entry.title ?: context.getString(R.string.untitled)))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tapIntent ?: openCapture(context, entry.id))
            .setAutoCancel(true)
            .build()
        notify(context, entry.id, n)
    }

    /** The backend processed the capture: the user decides NEW / UPDATE (or has to help). Tap → decision screen. */
    fun decisionNeeded(context: Context, captureId: String, title: String?, view: CaptureView) {
        val attention = view.status == CaptureStates.NEEDS_ATTENTION
        val text = replacesMessage(context, view.reason, view.noRecipeReason, view.message)
            ?: view.message ?: context.getString(if (attention) R.string.notif_attention_text else R.string.notif_decision_text)
        val name = title ?: context.getString(R.string.untitled)
        val n = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat_recipe)
            .setSubText(stageText(context))
            .setContentTitle(context.getString(if (attention) R.string.notif_attention else R.string.notif_decision, name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(PendingIntent.getActivity(context, captureId.hashCode() + 1,
                MainActivity.openDecisionIntent(context, captureId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .build()
        notify(context, captureId, n)
    }

    /** 401 / 403 from the backend: the queue is stopped until the next login. Tap → login screen. */
    fun authNeeded(context: Context) {
        val n = NotificationCompat.Builder(context, CH_RESULT)
            .setSmallIcon(R.drawable.ic_stat_recipe)
            .setSubText(stageText(context))
            .setContentTitle(context.getString(R.string.notif_auth_title))
            .setContentText(context.getString(R.string.notif_auth_text))
            .setContentIntent(PendingIntent.getActivity(context, 2, MainActivity.openLoginIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(AUTH_ID, n)
    }

    fun cancelAuth(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(AUTH_ID)

    private const val AUTH_ID = 2

    fun cancel(context: Context, captureId: String) =
        context.getSystemService(NotificationManager::class.java).cancel(captureId, 0)

    private fun notify(context: Context, captureId: String, n: Notification) {
        // Without POST_NOTIFICATIONS the call is ignored; the capture is still in the list.
        context.getSystemService(NotificationManager::class.java).notify(captureId, 0, n)
    }

    fun openCapture(context: Context, captureId: String): PendingIntent =
        PendingIntent.getActivity(context, captureId.hashCode(), MainActivity.openCaptureIntent(context, captureId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}
