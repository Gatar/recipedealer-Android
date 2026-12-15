package com.gatar.recipedealer.crash

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The parts of crash reporting that need no device: texts, the file store, consent bookkeeping, the summary. */
class CrashReportingTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun body(kind: String = CrashKinds.CRASH) = CrashReportBody(kind, "2026-12-15T10:00:00Z", "2.8.0", 58,
        "release", 35, "Google", "Pixel 9")

    @Test fun stackTraceKeepsCausesCutsMessagesAndElidesCommonFrames() {
        val cause = IllegalStateException("x".repeat(5000))
        val error = RuntimeException("wrap", cause)
        val text = CrashText.stackTrace(error)
        assertTrue(text.startsWith("java.lang.RuntimeException: wrap\n\tat "))
        assertTrue(text.contains("Caused by: java.lang.IllegalStateException: " + "x".repeat(CrashText.MAX_MESSAGE_CHARS) + "\n"))
        assertFalse(text.contains("x".repeat(CrashText.MAX_MESSAGE_CHARS + 1)))
        assertTrue(text.contains(Regex("""\t\.\.\. \d+ more""")))
        assertEquals(cause, CrashText.deepest(error))
        assertFalse(CrashText.stackTrace(error, withMessages = false).contains("wrap"))
    }

    @Test fun stackTraceMatchesTheJvmPrintoutWithSuppressedAndCauses() {
        fun inner(): Throwable = IllegalArgumentException("root cause")
        val suppressed = IllegalStateException("from a coroutine", inner())
        val cause = RuntimeException("middle", inner())
        cause.addSuppressed(suppressed)
        val top = Exception("top", cause)
        top.addSuppressed(UnsupportedOperationException("second"))
        val expected = java.io.StringWriter().also { top.printStackTrace(java.io.PrintWriter(it)) }.toString()
        assertEquals(expected, CrashText.stackTrace(top))
        assertTrue(expected.contains("\tSuppressed: java.lang.IllegalStateException: from a coroutine"))
    }

    @Test fun middleKeepsStartAndEndWithinTheLimit() {
        val text = "HEAD" + "é".repeat(100_000) + "TAIL"
        val cut = CrashText.middle(text, 10_000)
        assertTrue(cut.toByteArray().size <= 10_000)
        assertTrue(cut.startsWith("HEAD") && cut.endsWith("TAIL") && cut.contains("bytes cut"))
        assertEquals("short", CrashText.middle("short", 10))
    }

    @Test fun storeKeepsTheNewestTenAndDropsOldOnes() {
        var now = 1_000_000_000_000L
        val store = CrashStore(tmp.newFolder("crash"), now = { now })
        repeat(12) { i ->
            now += 1000
            store.write(StoredCrash("PROD", i, report = body()))
        }
        val all = store.all()
        assertEquals(CrashStore.MAX_FILES, all.size)
        assertEquals(listOf(2, 11), listOf(all.first().crash.pid, all.last().crash.pid))

        store.approveAll()
        assertTrue(store.all().all { it.crash.approved })
        now += CrashStore.MAX_AGE_MS + 2000
        store.prune()
        assertTrue(store.all().isEmpty())
    }

    @Test fun reportJsonLeavesOutNulls() {
        val json = CrashJson.encodeToString(CrashReportBody.serializer(), body().copy(thread = "main"))
        assertTrue(json.contains("\"thread\":\"main\""))
        assertFalse(json.contains("null"))
        assertFalse(json.contains("context"))
    }

    @Test fun consentStatesDailyLimitAndHandledPids() {
        var now = 5_000_000L
        val consent = CrashConsent(MemoryPrefs(), now = { now })
        assertEquals(CrashConsent.State.UNASKED, consent.current)
        assertNull(consent.exitInfoSince)
        consent.set(CrashConsent.State.ALWAYS)
        assertEquals(CrashConsent.State.ALWAYS, consent.state.value)
        assertEquals(now, consent.lastAskedAt)

        repeat(CrashConsent.MAX_PER_DAY) { assertTrue(consent.trySend()) }
        assertFalse(consent.trySend())
        now += CrashConsent.DAY_MS + 1
        assertTrue(consent.trySend())

        repeat(25) { consent.addHandledPid(it) }
        assertEquals((5 until 25).toSet(), consent.handledPids())
    }

    @Test fun processSummaryRoundTrip() {
        val data = CrashContext.parseSummary("recipe/{id}|cap-1|web".toByteArray())
        assertEquals("recipe/{id}", data?.screen)
        assertEquals(CrashCapture(captureId = "cap-1", stage = "web"), data?.captures?.single())
        assertNull(CrashContext.parseSummary("||".toByteArray()))
        assertNull(CrashContext.parseSummary(null))
    }

    @Test fun tombstoneNoteSaysWhyANativeReportHasNoTombstone() {
        assertNull(CrashReporter.tombstoneNote(Result.success(ByteArray(460_000)), 90_000))
        assertEquals("no tombstone from Android", CrashReporter.tombstoneNote(Result.success(null), null))
        assertEquals("tombstone unreadable: java.lang.SecurityException",
            CrashReporter.tombstoneNote(Result.failure(SecurityException("denied")), null))
        assertTrue(CrashReporter.tombstoneNote(Result.success(ByteArray(3_000_000)), 900_000)!!
            .startsWith("tombstone of 3000000 bytes (900000 gzipped) left out (limit "))
        assertTrue(CrashReporter.tombstoneNote(Result.success(ByteArray(16 * 1024 * 1024)), 900_000)!!
            .startsWith("tombstone of at least 16777216 bytes"))
    }

    @Test fun tombstoneIsGzippedAndRestorable() {
        val raw = ByteArray(460_000) { (it % 251).toByte() }
        val gzipped = CrashReporter.gzip(raw)
        assertTrue(gzipped.size < raw.size / 4)
        assertEquals("H4sI", java.util.Base64.getEncoder().encodeToString(gzipped).take(4))
        assertTrue(raw.contentEquals(java.util.zip.GZIPInputStream(gzipped.inputStream()).readBytes()))
    }

    /** SharedPreferences in memory (no Robolectric in the JVM tests). */
    private class MemoryPrefs : SharedPreferences {
        val map = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String, defValue: String?) = map[key] as String? ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String, defValue: Int) = map[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long) = map[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float) = map[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = map[key] as Boolean? ?: defValue
        override fun contains(key: String) = key in map
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val changes = mutableMapOf<String, Any?>()
            val removed = mutableSetOf<String>()
            override fun putString(key: String, value: String?) = apply { changes[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { changes[key] = values }
            override fun putInt(key: String, value: Int) = apply { changes[key] = value }
            override fun putLong(key: String, value: Long) = apply { changes[key] = value }
            override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
            override fun remove(key: String) = apply { removed += key }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { removed.forEach { map.remove(it) }; map.putAll(changes) }
        }
    }
}
