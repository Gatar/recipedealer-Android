package com.gatar.recipedealer.share

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.gatar.recipedealer.MainActivity
import com.gatar.recipedealer.capture.CaptureJob
import com.gatar.recipedealer.capture.CaptureProcessor
import com.gatar.recipedealer.capture.CaptureService
import com.gatar.recipedealer.capture.DocxText
import com.gatar.recipedealer.container
import com.gatar.recipedealer.model.SourceType
import com.gatar.recipedealer.web.BrowserActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Starts a capture from a share ([ShareActivity]) or from the app's own "Nowy przepis" picker: Word documents become
 * text, shared files are copied into app storage (URI grants end with the caller), then the capture runs in
 * [CaptureService] or, for a web page with background mode off, in the visible [BrowserActivity].
 */
object CaptureLauncher {
    enum class Outcome { BACKGROUND, OPENED, NOTHING }

    /** A request for the in-app sources (gallery, camera, file picker, typed address); [action] names the source. */
    fun inAppRequest(action: String, text: String? = null, files: List<SharedFile> = emptyList()) = ShareRequest(
        captureId = UUID.randomUUID().toString(),
        capturedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
        action = action,
        mimeType = files.firstOrNull()?.mimeType ?: "text/plain",
        text = text,
        subject = null,
        title = null,
        referrer = null,
        files = files,
    )

    fun sharedFile(context: Context, uri: Uri, fallbackType: String? = null) =
        SharedFile(uri.toString(), context.contentResolver.getType(uri) ?: fallbackType, displayName(context, uri))

    /**
     * [inApp]: the user is in the app, so the capture screen opens even in background mode (a share keeps the user
     * in the source app then). Returns [Outcome.NOTHING] when the request holds nothing usable.
     */
    suspend fun launch(context: Context, original: ShareRequest, inApp: Boolean): Outcome {
        val request = withContext(Dispatchers.IO) { wordToText(context, original) }
        val route = ShareRouter.route(request) ?: return Outcome.NOTHING
        val processor = context.container.processor
        val job = processor.start(request, route)
        val copied = withContext(Dispatchers.IO) { copyFiles(context, route.files, File(job.filesDir, CaptureProcessor.INCOMING)) }
        val local = request.copy(files = copied)
        val localRoute = route.copy(files = copied)
        val background = context.container.settings.current.backgroundMode
        return when {
            background && !inApp -> {
                CaptureService.start(context, local, localRoute)
                Outcome.BACKGROUND
            }
            route.type == SourceType.WEB && !background -> {
                processor.saveJob(CaptureJob(local, localRoute, job.filesDir))
                context.startActivity(BrowserActivity.intent(context, request.captureId))
                Outcome.OPENED
            }
            else -> {
                CaptureService.start(context, local, localRoute)
                context.startActivity(MainActivity.openCaptureIntent(context, request.captureId))
                Outcome.OPENED
            }
        }
    }

    /**
     * A Word document (.docx) is read on the phone into the request's text (a TEXT capture); its images are not
     * kept. An unreadable one is dropped, so the router reports "nothing to capture" when it was the only file.
     */
    private fun wordToText(context: Context, r: ShareRequest): ShareRequest {
        val docs = r.files.filter(DocxText::isDocx)
        if (docs.isEmpty()) return r
        val texts = docs.mapNotNull { f ->
            runCatching { context.contentResolver.openInputStream(Uri.parse(f.uri))!!.use(DocxText::read) }.getOrNull()
                ?.takeIf { it.isNotBlank() }
        }
        return r.copy(
            text = (listOfNotNull(r.text?.takeIf { it.isNotBlank() }) + texts).joinToString("\n\n").ifBlank { null },
            title = r.title ?: docs.first().displayName?.substringBeforeLast('.'),
            files = r.files - docs.toSet(),
        )
    }

    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    /** Copies each file to [dir]; the returned entries point at the local copies. Unreadable files are dropped. */
    private fun copyFiles(context: Context, files: List<SharedFile>, dir: File): List<SharedFile> {
        dir.mkdirs()
        return files.mapIndexedNotNull { i, f ->
            val target = File(dir, "%02d-%s".format(i, safeName(f.displayName ?: "file")))
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(f.uri))!!.use { input -> target.outputStream().use { input.copyTo(it) } }
                f.copy(uri = target.absolutePath)
            }.getOrNull()
        }
    }

    private fun safeName(s: String) = s.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(80)
}
