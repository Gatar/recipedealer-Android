package com.gatar.recipedealer.web

import com.gatar.recipedealer.crash.CrashContext
import android.content.Context
import android.view.View
import android.webkit.WebView
import com.gatar.recipedealer.capture.CaptureJob
import com.gatar.recipedealer.capture.Extraction
import com.gatar.recipedealer.capture.LanguageGuess
import com.gatar.recipedealer.capture.SourceExtractor
import com.gatar.recipedealer.model.Group
import com.gatar.recipedealer.model.OcrRaw
import com.gatar.recipedealer.model.OcrSource
import com.gatar.recipedealer.model.Stage
import com.gatar.recipedealer.ocr.OcrEngine
import com.gatar.recipedealer.ocr.Tiling
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Timing rules of §6.3 (measured in the PoC). */
object WebTiming {
    /** Extract on the hard timeout when the DOM never goes quiet (ad-heavy pages). */
    const val STABILIZE_TIMEOUT_MS = 15_000L
    /** Late content: re-extract every 5 s up to 30 s after the load. */
    const val LATE_INTERVAL_MS = 5_000L
    const val LATE_UNTIL_MS = 30_000L
    /** Cloudflare "Just a moment…" passes by itself in 2–7 s. */
    const val CHALLENGE_MAX_MS = 30_000L
    const val SNAPSHOT_MAX_TILES = 8
    /** After hiding a consent dialog, before the OCR snapshot. */
    const val REPAINT_MS = 700L
}

/** Why a web capture has no usable recipe – drives the failure notification. */
object WebFailure {
    const val CONSENT = "consentWall"
    const val BOT = "botChallenge"
}

/**
 * Runs the whole web algorithm on one [PageController]: stabilize → extract → Cloudflare wait → consent check →
 * late-content retries → OCR fallback. Used by the background service (off-screen WebView).
 */
class WebCaptureRunner(
    private val page: PageController,
    private val ocr: OcrEngine,
    private val transcriber: Transcriber? = null,
    private val workDir: java.io.File? = null,
    /** false (server switch): a social video gives only the post's caption and title, no audio, video or subtitles. */
    private val socialVideoMedia: Boolean = true,
) {
    suspend fun capture(url: String): Extraction = withContext(Dispatchers.Main) {
        val timings = linkedMapOf<String, Long>()
        val notes = mutableListOf<String>()
        val errors = mutableListOf<String>()
        val t0 = System.currentTimeMillis()
        fun elapsed() = System.currentTimeMillis() - t0

        val social = SocialMedia.platform(url)
        page.load(SocialMedia.loadUrl(url))
        val stabilized = page.awaitStable(WebTiming.STABILIZE_TIMEOUT_MS)
        timings["stabilize"] = elapsed()
        notes += "trigger=" + if (stabilized) "stable" else "timeout"
        var output = timed(timings, "extract") { page.runExtractor() }

        // Cloudflare: discard the challenge result, wait for the real page; never OCR the challenge page.
        while (output?.botChallenge() != null && elapsed() < WebTiming.CHALLENGE_MAX_MS) {
            notes += "botChallenge=${output.botChallenge()} at ${elapsed()} ms"
            page.awaitStable(minOf(WebTiming.STABILIZE_TIMEOUT_MS, WebTiming.CHALLENGE_MAX_MS - elapsed()))
            output = page.runExtractor()
        }
        if (output == null) {
            errors += "extractor returned nothing"
            return@withContext Extraction(errors = errors, notes = notes, timingsMs = timings)
        }
        val load = { LoadInfo(url, stabilized, elapsed(), timings, notes, errors) }
        if (output.botChallenge() != null) {
            notes += "${WebFailure.BOT}: still on the challenge page after ${elapsed()} ms"
            return@withContext WebResult.extraction(output, load())
        }
        if (page.consentWallShown()) {
            notes += WebFailure.CONSENT
            return@withContext WebResult.extraction(output, load())
        }

        // Late content: no ingredients or no steps yet → again every 5 s up to 30 s after the load.
        var best = WebResult.extraction(output, load())
        var retries = 0
        // social video pages never grow a recipe card later: their caption and video are read below
        while (social == null && (!best.recipe.hasIngredients || !best.recipe.hasSteps)) {
            val wait = minOf(WebTiming.LATE_INTERVAL_MS, WebTiming.LATE_UNTIL_MS - elapsed())
            if (wait <= 0) break
            delay(wait)
            retries++
            val again = page.runExtractor() ?: continue
            if (again.botChallenge() != null) continue
            val candidate = WebResult.extraction(again, load())
            if (score(candidate) > score(best)) {
                best = candidate
                notes += "late content found on retry $retries at ${elapsed()} ms"
            }
        }
        if (retries > 0) timings["lateRetries"] = retries.toLong()

        var caption: String? = null
        var transcript: String? = null
        var videoTitle: String? = null
        if (social != null && (!best.recipe.hasIngredients || !best.recipe.hasSteps)) {
            // switched off: Instagram / Facebook need nothing from the page script (caption from the metadata),
            // TikTok / YouTube still read caption and title from the page data, without subtitles
            val needsPage = socialVideoMedia || social == SocialMedia.Platform.TIKTOK || social == SocialMedia.Platform.YOUTUBE
            val media = if (!needsPage) null else timed(timings, "socialMedia") { SocialPage(page).media(social, socialVideoMedia) }
            notes += "socialMedia: " + when {
                !socialVideoMedia && media == null -> "switched off by the server"
                media == null -> "no answer"
                else -> listOfNotNull(media.caption?.let { "caption ${it.length}" }, media.transcript?.let { "subtitles ${it.length}" },
                    media.audioUrl?.let { "audio" }, media.videoUrl?.let { "video" }, media.note).joinToString(", ")
            }
            caption = when (social) {
                // their meta description is often the site's boilerplate: the platform's own field first
                SocialMedia.Platform.TIKTOK, SocialMedia.Platform.YOUTUBE ->
                    media?.caption?.trim()?.takeIf { it.isNotEmpty() } ?: SocialCaption.best(page.metaTexts())
                else -> SocialCaption.best(page.metaTexts())
            }
            videoTitle = media?.title?.let(SocialCaption::title)
            transcript = media?.transcript
                ?: media?.takeIf { socialVideoMedia }?.let { timed(timings, "transcription") { transcribe(it, url, notes) } }
        }
        val turns = if (social == null && AiChat.isChat(url)) timed(timings, "chatTurns") { AiChat.turns(page) } else emptyList()
        val conversation = AiChat.format(turns)
        if (AiChat.isChat(url)) notes += "chatTurns: ${turns.count { it.role == "user" }} user, ${turns.count { it.role == "assistant" }} assistant, " +
            "${turns.sumOf { it.text.length }} chars"
        best = when {
            // the body is an "open in the app" screen, a cookie dialog or a player: OCR would read that
            caption != null || transcript != null -> captionSource(best, caption, transcript, videoTitle, notes)
            conversation != null -> chatSource(best, conversation, AiChat.hasDrafts(turns), notes)
            !best.recipe.hasIngredients || !best.recipe.hasSteps -> ocrFallback(best, timings, notes, errors)
            else -> best
        }
        timings["total"] = elapsed()
        best.copy(timingsMs = timings + best.timingsMs.filterKeys { it.startsWith("extractor.") }, notes = notes.toList(),
            errors = (errors + best.errors).distinct())
    }

    /** Whole-page snapshot → ML Kit (tiled) → `loadText` on the OCR text; fills only what the page lacked. */
    private suspend fun ocrFallback(e: Extraction, timings: MutableMap<String, Long>, notes: MutableList<String>,
                                    errors: MutableList<String>): Extraction {
        CrashContext.stage("ocr")
        val t = System.currentTimeMillis()
        // a cookie dialog over the page would be read instead of the page
        page.hideConsentOverlays().takeIf { it > 0 }?.let {
            notes += "ocrFallback: hid $it consent overlay(s)"
            delay(WebTiming.REPAINT_MS) // the snapshot draws the last frame: let the page repaint without the dialog
        }
        val result = runCatching { ocr.recognize(page.snapshotSource(), WebTiming.SNAPSHOT_MAX_TILES) }
            .onFailure { errors += "ocr: ${it.message}" }.getOrNull() ?: return e
        timings["ocr"] = System.currentTimeMillis() - t
        notes += "ocrFallback: ${result.lines.size} lines"
        val raw = e.raw.copy(ocr = OcrRaw(OcrSource.WEBVIEW_SNAPSHOT, result.text, Tiling.toOcrLines(result.lines, 0), result.truncated))
        if (result.text.isBlank()) return e.copy(raw = raw)
        val structured = page.runOnText(result.text)?.let { ExtractorMerge.merge(it) } ?: return e.copy(raw = raw)
        var recipe = e.recipe
        val prov = e.provenance.toMutableMap()
        fun take(key: String, mine: List<Group>, theirs: List<Group>): List<Group> =
            if (mine.none { it.items.isNotEmpty() } && theirs.isNotEmpty()) theirs.also { prov[key] = Stage.OCR } else mine
        recipe = recipe.copy(
            ingredientGroups = take("ingredients", recipe.ingredientGroups, structured.recipe.ingredientGroups),
            stepGroups = take("steps", recipe.stepGroups, structured.recipe.stepGroups),
        )
        if (recipe.title == null && structured.recipe.title != null) {
            recipe = recipe.copy(title = structured.recipe.title)
            prov["title"] = Stage.OCR
        }
        return e.copy(recipe = recipe, provenance = prov, raw = raw)
    }

    /** Audio (Instagram) or video (Facebook, TikTok without subtitles) → server speech-to-text; null when not possible. */
    private suspend fun transcribe(media: SocialPage.Media, pageUrl: String, notes: MutableList<String>): String? {
        CrashContext.stage("transcription")
        val source = media.audioUrl ?: media.videoUrl ?: return null
        val transcriber = transcriber ?: return null.also { notes += "transcription: not available" }
        val dir = workDir ?: return null
        val audio = SocialAudio.fetch(source, pageUrl, page.webView.settings.userAgentString, dir)
        if (audio is SocialAudio.Outcome.Skipped) return null.also { notes += "transcription: ${audio.reason}" }
        audio as SocialAudio.Outcome.Audio
        val result = transcriber.transcribe(audio.bytes, audio.mediaType)
        notes += "transcription: ${audio.bytes.size} bytes, ${result.note}"
        return result.text?.takeIf { it.isNotBlank() }
    }

    /**
     * Social post: the caption and what is said in the video go to `raw.text` (the backend's LLM reads it); without a
     * transcript the caption also goes through the text heuristic (`loadText`, as a text share); the recipe's title is
     * the video's title or the caption's first line. The post keeps its own address (not Instagram's `?l=1`).
     */
    private suspend fun captionSource(e: Extraction, caption: String?, transcript: String?, videoTitle: String?,
                                      notes: MutableList<String>): Extraction {
        notes += "socialCaption: ${caption?.length ?: 0} chars, transcript: ${transcript?.length ?: 0} chars"
        // With a transcript the recipe may be partly spoken: no ingredients / steps from the caption alone, so the
        // server's heuristic step fails and the LLM reads caption and transcript together (user, 2026-12-01).
        val structured = caption?.takeIf { transcript == null }?.let { page.runOnText(SocialCaption.withoutBullets(it)) }
            ?.let { ExtractorMerge.merge(it) }
        val prov = e.provenance.toMutableMap()
        fun take(key: String, mine: List<Group>, theirs: List<Group>?): List<Group> =
            if (mine.none { it.items.isNotEmpty() } && !theirs.isNullOrEmpty()) theirs.also { prov[key] = Stage.HEURISTIC } else mine
        var recipe = e.recipe.copy(
            ingredientGroups = take("ingredients", e.recipe.ingredientGroups, structured?.recipe?.ingredientGroups),
            stepGroups = take("steps", e.recipe.stepGroups, structured?.recipe?.stepGroups),
        )
        (videoTitle ?: caption?.let(SocialCaption::title) ?: structured?.recipe?.title)?.let {
            recipe = recipe.copy(title = it)
            prov["title"] = Stage.HEURISTIC
        }
        recipe = recipe.copy(language = LanguageGuess.of(recipe, e.recipe.language))
        val web = e.raw.web?.let { it.copy(finalUrl = SocialMedia.withoutLoadParam(it.finalUrl), canonicalUrl = SocialMedia.withoutLoadParam(it.canonicalUrl)) }
        return e.copy(recipe = recipe, provenance = prov, url = SocialMedia.withoutLoadParam(e.url),
            raw = e.raw.copy(text = SocialMedia.rawText(caption, transcript), web = web))
    }

    /**
     * AI chat: the conversation with its roles replaces the page's readable text (Readability glued the answers
     * together). After more than one question the answers may be drafts and the phone's heuristic cannot tell the final
     * version: ingredients and steps stay empty, so the server's LLM reads the whole conversation (user, 2026-12-01).
     */
    private fun chatSource(e: Extraction, conversation: String, drafts: Boolean, notes: MutableList<String>): Extraction {
        val web = e.raw.web?.copy(readableText = conversation)
        if (!drafts) return e.copy(raw = e.raw.copy(web = web))
        notes += "chat with several questions: ingredients and steps left to the server"
        return e.copy(
            recipe = e.recipe.copy(ingredientGroups = emptyList(), stepGroups = emptyList()),
            provenance = e.provenance - "ingredients" - "steps",
            raw = e.raw.copy(web = web),
        )
    }

    private fun score(e: Extraction) =
        (if (e.recipe.hasIngredients) 4 else 0) + (if (e.recipe.hasSteps) 4 else 0) + (if (e.recipe.title != null) 2 else 0) +
            e.recipe.ingredientGroups.sumOf { it.items.size } * 0.001 + e.recipe.stepGroups.sumOf { it.items.size } * 0.001

    private inline fun <T> timed(timings: MutableMap<String, Long>, key: String, block: () -> T): T {
        val t = System.currentTimeMillis()
        return block().also { timings[key] = System.currentTimeMillis() - t }
    }
}

/** Off-screen WebView sized to the screen: no window, reports `visibilityState = "visible"`. */
fun offscreenWebView(context: Context): WebView {
    val dm = context.resources.displayMetrics
    return WebView(context).apply {
        measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        layout(0, 0, dm.widthPixels, dm.heightPixels)
    }
}

/** WEB route of the capture service. */
class WebSourceExtractor(
    private val context: Context,
    private val scripts: ExtractorScripts,
    private val ocr: OcrEngine,
    private val transcriber: Transcriber? = null,
    /** The server's switch (`GET /v1/client-config`): false = social videos give only the post's caption. */
    private val socialVideoMedia: suspend () -> Boolean = { true },
) : SourceExtractor {
    override suspend fun extract(job: CaptureJob): Extraction {
        val url = job.route.url ?: return Extraction(errors = listOf("no url"))
        val media = SocialMedia.platform(url) == null || socialVideoMedia()
        return withContext(Dispatchers.Main) {
            val webView = offscreenWebView(context)
            try {
                WebCaptureRunner(PageController(webView, scripts), ocr, transcriber, java.io.File(context.cacheDir, "social"),
                    socialVideoMedia = media).capture(url)
            } finally {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }
}
