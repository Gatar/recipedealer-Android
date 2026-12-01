package com.gatar.recipedealer.web

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.webkit.CookieManager
import com.gatar.recipedealer.upload.HttpCaptureSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** Speech-to-text on the server (`POST /v1/transcriptions`); null text = not available (offline, old server, error). */
fun interface Transcriber {
    suspend fun transcribe(audio: ByteArray, mediaType: String): Result

    data class Result(val text: String?, val note: String)
}

/**
 * The sound of a social video for [Transcriber]: download the audio track (Instagram) or the video (Facebook,
 * TikTok) with the page's cookies, then keep only the audio track (AAC in MP4, no re-encoding), so a 34 s Facebook
 * reel of 8 MB becomes ~0.5 MB.
 */
object SocialAudio {
    /** Larger videos are long ones, not reels; transcribing them would cost more than it is worth. */
    const val MAX_DOWNLOAD_BYTES = 40L * 1024 * 1024
    /** The server's limit is 15 MB. */
    const val MAX_AUDIO_BYTES = 14L * 1024 * 1024

    sealed interface Outcome {
        data class Audio(val bytes: ByteArray, val mediaType: String) : Outcome
        data class Skipped(val reason: String) : Outcome
    }

    suspend fun fetch(url: String, referer: String, userAgent: String, workDir: File): Outcome = withContext(Dispatchers.IO) {
        workDir.mkdirs()
        val source = File(workDir, "social-source.mp4")
        val audio = File(workDir, "social-audio.m4a")
        try {
            val request = Request.Builder().url(url).header("User-Agent", userAgent).header("Referer", referer).apply {
                CookieManager.getInstance().getCookie(url)?.let { header("Cookie", it) }
            }.build()
            HttpCaptureSender.defaultClient.newCall(request).execute().use { r ->
                if (!r.isSuccessful) return@withContext Outcome.Skipped("download HTTP ${r.code}")
                val body = r.body ?: return@withContext Outcome.Skipped("download: no body")
                if (body.contentLength() > MAX_DOWNLOAD_BYTES) return@withContext Outcome.Skipped("download: ${body.contentLength()} bytes")
                source.outputStream().use { out ->
                    val copied = body.byteStream().copyTo(out)
                    if (copied > MAX_DOWNLOAD_BYTES) return@withContext Outcome.Skipped("download: too large")
                }
            }
            if (!extractAudio(source, audio)) return@withContext Outcome.Skipped("no AAC audio track")
            if (audio.length() > MAX_AUDIO_BYTES) return@withContext Outcome.Skipped("audio: ${audio.length()} bytes")
            Outcome.Audio(audio.readBytes(), "audio/mp4")
        } catch (e: IOException) {
            Outcome.Skipped("download: ${e.javaClass.simpleName}: ${e.message}")
        } catch (e: RuntimeException) {
            Outcome.Skipped("audio: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            source.delete()
            audio.delete()
        }
    }

    /** Copies the first AAC track of [input] into an MP4 file; false when there is none. */
    private fun extractAudio(input: File, output: File): Boolean {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(input.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC
            } ?: return false
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val index = muxer.addTrack(format)
                muxer.start()
                val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 256 * 1024
                val buffer = ByteBuffer.allocate(maxOf(size, 64 * 1024))
                val info = android.media.MediaCodec.BufferInfo()
                var samples = 0
                while (true) {
                    val n = extractor.readSampleData(buffer, 0)
                    if (n < 0) break
                    info.set(0, n, extractor.sampleTime, if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                        android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(index, buffer, info)
                    samples++
                    extractor.advance()
                }
                muxer.stop()
                return samples > 0
            } finally {
                muxer.release()
            }
        } finally {
            extractor.release()
        }
    }
}
