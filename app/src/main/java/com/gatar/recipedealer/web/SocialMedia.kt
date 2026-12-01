package com.gatar.recipedealer.web

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Social videos whose recipe may be spoken rather than written (2026-12-01): what the app can get without a login,
 * measured in the app's WebView on the emulator.
 * - Instagram: only `?l=1` ("continue in the browser") loads the player data; its DASH manifest has an audio-only track.
 * - Facebook: `<video src>` is a progressive MP4 (no separate audio).
 * - TikTok: the page JSON has ASR subtitles (WebVTT) and the video's `<video src>`.
 * - YouTube (Shorts and videos): no stream URLs (SABR), but auto-captions, fetched with the player's own token once
 *   captions are switched on.
 * Pure Kotlin, unit-tested; the page side is [SocialPage].
 */
object SocialMedia {
    enum class Platform { INSTAGRAM, FACEBOOK, TIKTOK, YOUTUBE }

    private val HOST = Regex("""^https?://([^/:?#]+)""", RegexOption.IGNORE_CASE)

    fun platform(url: String?): Platform? {
        val host = url?.let { HOST.find(it)?.groupValues?.get(1) }?.lowercase() ?: return null
        fun on(vararg domains: String) = domains.any { host == it || host.endsWith(".$it") }
        return when {
            on("instagram.com") -> Platform.INSTAGRAM
            on("facebook.com", "fb.watch", "fb.com") -> Platform.FACEBOOK
            on("tiktok.com") -> Platform.TIKTOK
            on("youtu.be") -> Platform.YOUTUBE
            on("youtube.com") && Regex("""youtube\.com/(shorts/|watch\?|live/)""", RegexOption.IGNORE_CASE).containsMatchIn(url) ->
                Platform.YOUTUBE
            else -> null
        }
    }

    /** The URL the WebView loads: Instagram shows the player data (and the full caption) only with `l=1`. */
    fun loadUrl(url: String): String {
        if (platform(url) != Platform.INSTAGRAM || Regex("""[?&]l=1(&|#|$)""").containsMatchIn(url)) return url
        val hash = url.indexOf('#').takeIf { it >= 0 }
        val base = hash?.let { url.substring(0, it) } ?: url
        val sep = if ('?' in base) "&" else "?"
        return base + sep + "l=1" + (hash?.let { url.substring(it) } ?: "")
    }

    /** [loadUrl] undone, so the capture keeps the post's own address. */
    fun withoutLoadParam(url: String?): String? = url
        ?.replace(Regex("""([?&])l=1(&|(?=#)|$)""")) { m -> if (m.groupValues[2] == "&") m.groupValues[1] else "" }
        ?.removeSuffix("?")?.removeSuffix("&")

    /** WebVTT (TikTok ASR) → plain text, one cue per line, repeated cues dropped. */
    fun vttToText(vtt: String): String {
        val lines = mutableListOf<String>()
        for (block in vtt.replace("\r\n", "\n").split(Regex("""\n\s*\n"""))) {
            val text = block.lines().filterNot { it.isBlank() || it.startsWith("WEBVTT") || it.startsWith("NOTE") || "-->" in it || it.trim().all(Char::isDigit) }
                .joinToString(" ") { it.replace(Regex("""<[^>]+>"""), "").trim() }.trim()
            if (text.isNotEmpty() && lines.lastOrNull() != text) lines += text
        }
        return lines.joinToString("\n")
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** YouTube `fmt=json3` captions (`events[].segs[].utf8`) → plain text, one event per line. */
    fun json3ToText(body: String): String {
        val events = runCatching { (json.parseToJsonElement(body) as JsonObject)["events"] as? JsonArray }.getOrNull() ?: return ""
        val lines = mutableListOf<String>()
        for (event in events) {
            val segs = (event as? JsonObject)?.get("segs") as? JsonArray ?: continue
            val text = segs.joinToString("") { ((it as? JsonObject)?.get("utf8") as? JsonPrimitive)?.contentOrNull.orEmpty() }
                .replace('\n', ' ').replace(Regex("""\s+"""), " ").trim()
            if (text.isNotEmpty() && lines.lastOrNull() != text) lines += text
        }
        return lines.joinToString("\n")
    }

    /** What goes into `raw.text`: the caption, then what is said in the video, each under a heading the LLM sees. */
    fun rawText(caption: String?, transcript: String?): String? = when {
        transcript.isNullOrBlank() -> caption
        caption.isNullOrBlank() -> "$TRANSCRIPT_HEADING\n$transcript"
        else -> "$caption\n\n$TRANSCRIPT_HEADING\n$transcript"
    }

    const val TRANSCRIPT_HEADING = "Spoken in the video (automatic transcript):"
}
