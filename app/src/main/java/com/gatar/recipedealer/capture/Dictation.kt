package com.gatar.recipedealer.capture

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import com.gatar.recipedealer.container
import com.gatar.recipedealer.model.Raw
import com.gatar.recipedealer.model.SourceType
import com.gatar.recipedealer.share.CaptureLauncher
import com.gatar.recipedealer.share.Route
import com.gatar.recipedealer.store.CaptureStatus
import java.io.File

/**
 * "Podyktuj przepis" (user, 2026-12-02): the phone records AAC in MP4, the server turns it into text
 * (`POST /v1/transcriptions`, Mistral), and the text goes to the server as a TEXT capture with only `raw.text` – no
 * on-device heuristic (spoken text has no headings), so the server's LLM structures it, tags and translates it like
 * any capture. Sent at once as a new recipe ([com.gatar.recipedealer.AppContainer.sendAsNew]).
 */
object Dictation {
    /** 64 kbit/s mono: the server's 15 MB limit is ~31 minutes; the recorder stops at 25. */
    const val MAX_DURATION_MS = 25 * 60 * 1000
    const val MEDIA_TYPE = "audio/mp4"

    /** Tells the server's LLM that the text is speech: transcription slips, no layout, the order may wander. */
    const val RAW_PREFIX = "Recipe dictated by the user (automatic transcript):\n"

    fun rawText(transcript: String) = RAW_PREFIX + transcript.trim()

    /**
     * Saves the capture and queues it as a new recipe; returns its id. [audioSeconds] and [transcribeMs] go to the
     * diagnostics only.
     */
    fun send(context: Context, transcript: String, audioSeconds: Double?, transcribeMs: Long): String {
        val c = context.container
        val request = CaptureLauncher.inAppRequest("app:dictation", text = transcript.trim())
        val route = Route(SourceType.TEXT, null, emptyList(), emptyList())
        c.processor.start(request, route)
        val capture = CaptureBuilder.build(
            request, route,
            Extraction(
                raw = Raw(text = rawText(transcript)),
                timingsMs = mapOf("transcription" to transcribeMs, "total" to transcribeMs),
                notes = listOf("dictation: ${audioSeconds ?: "?"} s of audio, ${transcript.length} chars of transcript"),
            ),
            c.processor.clientInfo(),
        )
        c.store.saveCapture(capture, CaptureStatus.DRAFT)
        c.sendAsNew(request.captureId)
        return request.captureId
    }
}

/** One recording into [file]; [amplitude] (0..1) for the animation while it runs. */
class DictationRecorder(
    context: Context,
    val file: File,
    onMaxDuration: () -> Unit,
    maxDurationMs: Int = Dictation.MAX_DURATION_MS,
) {
    private val recorder = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context)
        else @Suppress("DEPRECATION") MediaRecorder()).apply {
        setAudioSource(MediaRecorder.AudioSource.MIC)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        setAudioChannels(1)
        setAudioSamplingRate(32_000)
        setAudioEncodingBitRate(64_000)
        setMaxDuration(maxDurationMs)
        setOutputFile(file)
        setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onMaxDuration() }
        prepare()
    }
    private var released = false

    fun start() = recorder.start()
    fun pause() = recorder.pause()
    fun resume() = recorder.resume()

    fun amplitude(): Float = if (released) 0f else (runCatching { recorder.maxAmplitude }.getOrDefault(0) / 32767f).coerceIn(0f, 1f)

    /** Stops and releases; false when nothing usable was written (stopped right after the start). */
    fun stop(): Boolean {
        if (released) return file.length() > 0
        released = true
        val ok = runCatching { recorder.stop() }.isSuccess
        recorder.release()
        return ok && file.length() > 0
    }

    /** Releases without keeping the file. */
    fun discard() {
        if (!released) {
            released = true
            runCatching { recorder.stop() }
            recorder.release()
        }
        file.delete()
    }
}
