package com.gatar.recipedealer.crash

import java.util.Collections
import java.util.IdentityHashMap

/** Stack traces and dumps in the size the server accepts (docs/crash-reporting.md §2). */
object CrashText {
    const val MAX_MESSAGE_CHARS = 1024
    const val MAX_TRACE_BYTES = 64 * 1024
    const val MAX_DUMP_BYTES = 256 * 1024
    /** Room for the cut marker and multi-byte characters split at a cut. */
    private const val MARGIN = 64

    /** The deepest cause of [t] (cycles stop the walk). */
    fun deepest(t: Throwable): Throwable {
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current = t
        while (seen.add(current)) current = current.cause ?: break
        return current
    }

    /**
     * Printed like `Throwable.printStackTrace` (with `Caused by:` and `... n more`), every message cut to
     * [MAX_MESSAGE_CHARS], suppressed exceptions left out; then [middle] to [MAX_TRACE_BYTES].
     */
    fun stackTrace(t: Throwable, withMessages: Boolean = true): String {
        val out = StringBuilder()
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        var current: Throwable? = t
        var enclosing: Array<StackTraceElement>? = null
        while (current != null && seen.add(current)) {
            if (enclosing != null) out.append("Caused by: ")
            out.append(current.javaClass.name)
            if (withMessages) current.message?.let { out.append(": ").append(it.take(MAX_MESSAGE_CHARS)) }
            out.append('\n')
            val trace = current.stackTrace
            var common = 0
            if (enclosing != null) {
                var i = trace.size - 1
                var j = enclosing.size - 1
                while (i >= 0 && j >= 0 && trace[i] == enclosing[j]) {
                    common++; i--; j--
                }
            }
            for (k in 0 until trace.size - common) out.append("\tat ").append(trace[k]).append('\n')
            if (common > 0) out.append("\t... ").append(common).append(" more\n")
            enclosing = trace
            current = current.cause
        }
        return middle(out.toString(), MAX_TRACE_BYTES)
    }

    /**
     * [text] within [maxBytes] of UTF-8: the start and the end kept (the top of the stack and the deepest cause), the
     * middle replaced by a marker.
     */
    fun middle(text: String, maxBytes: Int): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        val half = (maxBytes - MARGIN) / 2
        val cut = bytes.size - 2 * half
        return String(bytes, 0, half, Charsets.UTF_8) + "\n… [$cut bytes cut] …\n" +
            String(bytes, bytes.size - half, half, Charsets.UTF_8)
    }
}
