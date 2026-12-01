package com.gatar.recipedealer.capture

import android.app.PendingIntent
import android.content.Context
import com.gatar.recipedealer.Notifications
import com.gatar.recipedealer.R
import com.gatar.recipedealer.model.Capture
import com.gatar.recipedealer.model.SourceType
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.web.AiChat
import com.gatar.recipedealer.web.BrowserActivity
import com.gatar.recipedealer.web.SocialMedia
import com.gatar.recipedealer.web.WebFailure

object ResultNotifier {
    /** Notifies the result and sends the capture when [autoSend] is on or [sendsItself]. */
    fun finish(context: Context, entry: CaptureEntry, autoSend: Boolean, send: (String) -> Unit) {
        val sending = entry.capture?.let { autoSend || sendsItself(it) } ?: false
        notify(context, entry, sending)
        if (sending) send(entry.id)
    }

    fun notify(context: Context, entry: CaptureEntry, sending: Boolean = false) {
        val capture = entry.capture ?: return
        if (isUsable(capture)) {
            Notifications.saved(context, entry, summary(context, capture, sending), offerSend = !sending)
        } else if (capture.source.type == SourceType.WEB) {
            val consent = capture.diagnostics.notes.any { it.startsWith(WebFailure.CONSENT) }
            val text = context.getString(if (consent) R.string.notif_failed_consent_text else R.string.notif_failed_web_text)
            val open = PendingIntent.getActivity(context, entry.id.hashCode(), BrowserActivity.intent(context, entry.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            Notifications.failed(context, entry, text, open)
        } else {
            Notifications.failed(context, entry, context.getString(R.string.notif_failed_text))
        }
    }

    /**
     * IMAGE / PDF are always worth sending (the backend reads the raw material), and so is a WEB capture of an
     * Instagram / Facebook caption (`raw.text`); others need a structured part.
     */
    fun isUsable(c: Capture) = when (c.source.type) {
        SourceType.IMAGE, SourceType.PDF -> c.attachments.isNotEmpty() || !c.raw.ocr?.text.isNullOrBlank() ||
            !c.raw.pdfText.isNullOrBlank()
        SourceType.WEB -> c.completeness.hasIngredients || c.completeness.hasSteps || !c.raw.text.isNullOrBlank() ||
            isChatConversation(c)
        else -> c.completeness.hasIngredients || c.completeness.hasSteps
    }

    /**
     * A social video the phone could not structure, with its caption / transcript in `raw.text`: there is nothing to
     * review before the server reads it, so it is sent at once whatever the auto-send setting (user, 2026-12-01).
     */
    fun sendsItself(c: Capture) = c.source.type == SourceType.WEB && !c.completeness.hasIngredients && !c.completeness.hasSteps &&
        (SocialMedia.platform(c.source.url) != null && !c.raw.text.isNullOrBlank() || isChatConversation(c))

    /** An AI chat whose turns the phone read ([com.gatar.recipedealer.web.AiChat]): the server picks the final version. */
    private fun isChatConversation(c: Capture) = AiChat.isChat(c.source.url) && !c.raw.web?.readableText.isNullOrBlank()

    fun summary(context: Context, c: Capture, sending: Boolean = false): String {
        if (c.source.type == SourceType.WEB && !c.completeness.hasIngredients && !c.completeness.hasSteps) {
            if (isChatConversation(c) && c.raw.text.isNullOrBlank()) {
                return context.getString(if (sending) R.string.notif_summary_chat_sent else R.string.notif_summary_chat)
            }
            return context.getString(if (sending) R.string.notif_summary_caption_sent else R.string.notif_summary_caption)
        }
        val ingredients = c.recipe.ingredientGroups.sumOf { it.items.size }
        val steps = c.recipe.stepGroups.sumOf { it.items.size }
        return context.getString(R.string.notif_summary, ingredients, steps, (c.completeness.score * 100).toInt())
    }
}
