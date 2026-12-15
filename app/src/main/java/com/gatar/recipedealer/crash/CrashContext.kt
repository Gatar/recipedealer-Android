package com.gatar.recipedealer.crash

import android.app.ActivityManager
import android.content.Context
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * What the app was doing, for a crash report (docs/crash-reporting.md §2): the screen (route template, no ids), an open
 * recipe and the captures in progress (several can run at once). Kept in memory for the crash handler; a short summary
 * also goes to `ActivityManager.setProcessStateSummary`, which an ANR or a native crash brings back at the next start
 * through `ApplicationExitInfo`.
 */
object CrashContext {
    @Volatile private var activityManager: ActivityManager? = null
    @Volatile private var screen: String? = null
    @Volatile private var recipeId: String? = null
    private val captures = ConcurrentHashMap<String, CrashCapture>()

    private const val MAX_CAPTURES = 3
    private const val MAX_URL_CHARS = 2000
    /** The platform's limit for the process state summary. */
    private const val MAX_SUMMARY_BYTES = 128

    fun init(context: Context) {
        activityManager = context.getSystemService(ActivityManager::class.java)
    }

    /** A screen came up: its route template (`recipe/{id}`) and the recipe it shows, if any. */
    fun screen(route: String?, recipeId: String? = null) {
        screen = route
        this.recipeId = recipeId
        summarize()
    }

    fun captureStarted(id: String, sourceType: String?, url: String?, mimeType: String?, size: Long?, stage: String?) {
        captures[id] = CrashCapture(id, sourceType, url?.take(MAX_URL_CHARS), mimeType, size, stage)
        summarize()
    }

    fun stage(id: String, stage: String) {
        captures.computeIfPresent(id) { _, c -> c.copy(stage = stage) }
        summarize()
    }

    /** The stage of the capture this coroutine works on ([Element]); nothing outside a capture. */
    suspend fun stage(stage: String) {
        coroutineContext[Element]?.let { stage(it.captureId, stage) }
    }

    fun captureEnded(id: String) {
        captures.remove(id)
        summarize()
    }

    /** Marks the coroutines of one capture, so code deep inside it can set the stage without knowing the id. */
    class Element(val captureId: String) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<Element>
    }

    fun snapshot(): CrashContextData? {
        val list = captures.values.take(MAX_CAPTURES)
        if (screen == null && recipeId == null && list.isEmpty()) return null
        return CrashContextData(screen, recipeId, list.ifEmpty { null })
    }

    /** `screen|captureId|stage`, at most 128 bytes. */
    private fun summarize() {
        val am = activityManager ?: return
        val first = captures.values.firstOrNull()
        val text = listOf(screen.orEmpty(), first?.captureId.orEmpty(), first?.stage.orEmpty()).joinToString("|")
        var bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_SUMMARY_BYTES) bytes = bytes.copyOf(MAX_SUMMARY_BYTES)
        runCatching { am.setProcessStateSummary(bytes) }
    }

    /** The context of a process that ended, from its state summary. */
    fun parseSummary(bytes: ByteArray?): CrashContextData? {
        val parts = bytes?.toString(Charsets.UTF_8)?.split('|') ?: return null
        val screen = parts.getOrNull(0)?.ifBlank { null }
        val capture = parts.getOrNull(1)?.ifBlank { null }
        val stage = parts.getOrNull(2)?.ifBlank { null }
        if (screen == null && capture == null) return null
        return CrashContextData(screen = screen,
            captures = capture?.let { listOf(CrashCapture(captureId = it, stage = stage)) })
    }
}
