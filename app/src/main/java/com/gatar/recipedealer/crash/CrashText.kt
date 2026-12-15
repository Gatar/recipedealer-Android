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
     * The whole trace, printed like `Throwable.printStackTrace`: every frame, `Suppressed:` (indented; coroutines put
     * the real cause there) and `Caused by:` with `... n more` for the frames shared with the enclosing trace. Every
     * message cut to [MAX_MESSAGE_CHARS]; only a trace over [MAX_TRACE_BYTES] (a deep recursion) loses its middle.
     */
    fun stackTrace(t: Throwable, withMessages: Boolean = true): String {
        val out = StringBuilder()
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        seen.add(t)
        header(out, t, "", "", withMessages)
        val trace = t.stackTrace
        for (frame in trace) out.append("\tat ").append(frame).append('\n')
        for (s in t.suppressed) enclosed(out, s, trace, "Suppressed: ", "\t", seen, withMessages)
        t.cause?.let { enclosed(out, it, trace, "Caused by: ", "", seen, withMessages) }
        return middle(out.toString(), MAX_TRACE_BYTES)
    }

    private fun header(out: StringBuilder, t: Throwable, caption: String, prefix: String, withMessages: Boolean) {
        out.append(prefix).append(caption).append(t.javaClass.name)
        if (withMessages) t.message?.let { out.append(": ").append(it.take(MAX_MESSAGE_CHARS)) }
        out.append('\n')
    }

    private fun enclosed(out: StringBuilder, t: Throwable, enclosing: Array<StackTraceElement>, caption: String,
                         prefix: String, seen: MutableSet<Throwable>, withMessages: Boolean) {
        if (!seen.add(t)) {
            out.append(prefix).append(caption).append("[CIRCULAR REFERENCE: ").append(t.javaClass.name).append("]\n")
            return
        }
        header(out, t, caption, prefix, withMessages)
        val trace = t.stackTrace
        var i = trace.size - 1
        var j = enclosing.size - 1
        while (i >= 0 && j >= 0 && trace[i] == enclosing[j]) {
            i--; j--
        }
        val common = trace.size - 1 - i
        for (k in 0..i) out.append(prefix).append("\tat ").append(trace[k]).append('\n')
        if (common > 0) out.append(prefix).append("\t... ").append(common).append(" more\n")
        for (s in t.suppressed) enclosed(out, s, trace, "Suppressed: ", prefix + "\t", seen, withMessages)
        t.cause?.let { enclosed(out, it, trace, "Caused by: ", prefix, seen, withMessages) }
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
