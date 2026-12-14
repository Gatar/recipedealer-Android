package com.gatar.recipedealer.upload

import android.content.Context
import androidx.annotation.StringRes
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiErrors
import com.gatar.recipedealer.store.CaptureStatus
import com.gatar.recipedealer.store.CaptureStore
import kotlinx.coroutines.CancellationException
import java.io.File

/** Texts stored with a capture's state, in the app's language when they are written. */
fun interface Texts {
    fun get(@StringRes id: Int, vararg args: Any): String

    companion object {
        fun of(context: Context) = Texts { id, args -> context.getString(id, *args) }
    }
}

/** Sends one stored capture with the given sender and records the outcome in the store. */
class CaptureUploadRunner(private val store: CaptureStore, private val texts: Texts) {
    suspend fun upload(id: String, sender: CaptureSender): SendResult {
        val entry = store.get(id) ?: return SendResult.Invalid(listOf("unknown capture $id"))
        val capture = entry.capture ?: return SendResult.Invalid(listOf("capture $id has no data yet"))
        val dir = store.filesDir(id)
        val files = capture.attachments.associate { it.name to File(dir, it.name) }
        val result = try {
            sender.send(capture, files)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SendResult.Retry("${e.javaClass.simpleName}: ${e.message}")
        }
        store.updateState(id) { s ->
            val attempts = s.attempts + 1
            when (result) {
                is SendResult.Accepted -> s.copy(status = CaptureStatus.SENT, error = null, attempts = attempts,
                    destination = result.destination, needsAuth = false)
                is SendResult.Invalid -> s.copy(status = CaptureStatus.FAILED, attempts = attempts, error = invalidText(result, texts))
                is SendResult.Unauthorized -> s.copy(status = CaptureStatus.FAILED, attempts = attempts, needsAuth = true,
                    error = texts.get(R.string.upload_unauthorized, result.code))
                SendResult.TooLarge -> s.copy(status = CaptureStatus.FAILED, attempts = attempts,
                    error = texts.get(R.string.upload_too_large))
                is SendResult.Retry -> s.copy(status = CaptureStatus.QUEUED, attempts = attempts,
                    error = texts.get(R.string.upload_retrying, retryReason(result.reason, texts)))
            }
        }
        return result
    }

    companion object {
        /** The reason of a [SendResult.Retry] as the user reads it. */
        fun retryReason(reason: String, texts: Texts): String =
            if (reason == HttpCaptureSender.TOO_MANY_CAPTURES) texts.get(R.string.upload_too_many_captures) else reason

        /** Text for a refused upload; the server's English details only for unknown refusals. */
        fun invalidText(r: SendResult.Invalid, texts: Texts): String = when (r.error) {
            ApiErrors.TOO_MANY_PAGES -> {
                // "the capture has 34 pages (PDF pages and photos together); at most 10 per capture"
                val numbers = r.details.firstNotNullOfOrNull { PAGES.find(it) }?.groupValues
                if (numbers != null) texts.get(R.string.upload_too_many_pages, numbers[1], numbers[2])
                else texts.get(R.string.upload_too_many_pages_plain)
            }
            else -> texts.get(R.string.upload_refused, r.details.joinToString("; "))
        }

        private val PAGES = Regex("""has (\d+) pages.*at most (\d+)""")
    }
}
