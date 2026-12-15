package com.gatar.recipedealer.crash

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.gatar.recipedealer.BuildConfig
import com.gatar.recipedealer.settings.AppEnvironment
import com.gatar.recipedealer.settings.EnvironmentStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.system.exitProcess

/**
 * Crash reports to our own backend, only with the user's consent (docs/crash-reporting.md in the meta-repo):
 * the JVM crash handler writes a report file, `ApplicationExitInfo` adds ANRs, native crashes and low-memory kills at
 * the next start, the dialog asks after a crash, [CrashReportWorker] sends. Debug builds record only on stage.
 */
object CrashReporter {
    lateinit var consent: CrashConsent
        private set
    lateinit var store: CrashStore
        private set
    private lateinit var environment: AppEnvironment
    @Volatile private var recording = false

    private val _ask = MutableStateFlow(false)
    /** The consent dialog should be shown. */
    val ask: StateFlow<Boolean> = _ask.asStateFlow()

    private const val WORK = "crash-reports"
    private const val MAX_TRACE_READ = 1024 * 1024
    /** A raw tombstone is read up to this; gzip brings a phone's (often over 400 KB) under the limit below. */
    private const val MAX_TOMBSTONE_READ = 16 * 1024 * 1024
    /** Gzipped bytes whose base64 fits the server's 1 MiB (backend 734005b; an older one refuses the report). */
    private const val MAX_TOMBSTONE_GZIP = 1024 * 1024 / 4 * 3 - 16

    /** First thing in `Application.onCreate`: touches nothing of the app container. */
    fun install(context: Context) {
        environment = EnvironmentStore(context).current
        consent = CrashConsent(context.getSharedPreferences(CrashConsent.PREFS, Context.MODE_PRIVATE))
        store = CrashStore(File(context.filesDir, "crash-reports"))
        recording = !(BuildConfig.DEBUG && environment == AppEnvironment.PROD)
        CrashContext.init(context)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                record(thread, error)
            } catch (_: Throwable) {
                // never let the report hide the crash
            } finally {
                if (previous != null) previous.uncaughtException(thread, error)
                else {
                    Process.killProcess(Process.myPid())
                    exitProcess(10)
                }
            }
        }
    }

    private fun record(thread: Thread, error: Throwable) {
        if (!recording || consent.current == CrashConsent.State.NEVER) return
        val deepest = CrashText.deepest(error)
        val report = try {
            base(CrashKinds.CRASH, System.currentTimeMillis()).copy(
                foreground = null, thread = thread.name, exceptionClass = deepest.javaClass.name,
                stackTrace = CrashText.stackTrace(error), context = CrashContext.snapshot())
        } catch (_: OutOfMemoryError) {
            // little memory left: no messages, no context
            base(CrashKinds.CRASH, System.currentTimeMillis()).copy(exceptionClass = deepest.javaClass.name,
                stackTrace = CrashText.stackTrace(error, withMessages = false))
        }
        store.write(StoredCrash(environment.name, Process.myPid(), askable = true, report = report))
        consent.addHandledPid(Process.myPid())
    }

    private fun base(kind: String, at: Long) = CrashReportBody(
        kind = kind,
        occurredAt = Instant.ofEpochMilli(at).toString(),
        appVersion = BuildConfig.VERSION_NAME,
        versionCode = BuildConfig.VERSION_CODE,
        buildType = BuildConfig.BUILD_TYPE,
        androidSdk = Build.VERSION.SDK_INT,
        deviceManufacturer = Build.MANUFACTURER.take(100),
        deviceModel = Build.MODEL.take(100),
        appLanguage = Locale.getDefault().toLanguageTag().take(35),
    )

    /**
     * After the start, off the main thread: earlier exits, old files, then the dialog or the upload. [switchOn]: the
     * last `crashReports` the server gave (false = no dialog, no upload).
     */
    fun afterStart(context: Context, switchOn: Boolean) {
        if (recording) runCatching { collectExitInfo(context) }
        store.prune()
        when (consent.current) {
            CrashConsent.State.NEVER -> store.deleteAll()
            CrashConsent.State.ALWAYS -> if (switchOn) schedule(context)
            CrashConsent.State.UNASKED -> {
                if (switchOn && store.all().any { it.crash.approved }) schedule(context)
                refreshAsk(switchOn)
            }
        }
    }

    private fun refreshAsk(switchOn: Boolean) {
        _ask.value = switchOn && consent.current == CrashConsent.State.UNASKED &&
            System.currentTimeMillis() - consent.lastAskedAt >= CrashConsent.DAY_MS &&
            store.all().any { it.crash.askable && !it.crash.approved }
    }

    /** An answer in the dialog: "Wysyłaj zawsze", "Tylko tym razem" ([once]) or "Nie wysyłaj". */
    fun answer(context: Context, state: CrashConsent.State, once: Boolean = false) {
        _ask.value = false
        if (once) {
            store.approveAll()
            consent.dismissed()
            schedule(context)
            return
        }
        setConsent(context, state)
    }

    /** The dialog closed without an answer: asked again at a later start, at most once a day. */
    fun dismiss() {
        _ask.value = false
        consent.dismissed()
    }

    /** The switch in Settings: on = always, off = never (pending reports go). */
    fun setConsent(context: Context, state: CrashConsent.State) {
        consent.set(state)
        _ask.value = false
        when (state) {
            CrashConsent.State.ALWAYS -> schedule(context)
            CrashConsent.State.NEVER -> {
                WorkManager.getInstance(context).cancelUniqueWork(WORK)
                store.deleteAll()
            }
            CrashConsent.State.UNASKED -> {}
        }
    }

    fun schedule(context: Context) {
        val request = OneTimeWorkRequestBuilder<CrashReportWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        // APPEND: a run already in progress may have listed the files before this report was written
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /** ANRs, native crashes, crashes the handler missed and low-memory kills on screen, since the last look. */
    private fun collectExitInfo(context: Context) {
        val am = context.getSystemService(ActivityManager::class.java) ?: return
        val infos = am.getHistoricalProcessExitReasons(null, 0, 0)
        val since = consent.exitInfoSince
        val newest = infos.maxOfOrNull { it.timestamp } ?: 0L
        if (since == null) {
            consent.exitInfoSince = maxOf(newest, System.currentTimeMillis())
            return
        }
        if (consent.current != CrashConsent.State.NEVER) {
            // the app's own process only (WebView's sandboxed renderers are the package's too)
            val fresh = infos.filter { it.timestamp > since && it.processName == context.packageName }
            // some phones (Samsung, Android 17) also record a native crash as REASON_CRASH of the same pid
            val handled = consent.handledPids() +
                fresh.filter { it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE }.map { it.pid }
            fresh.sortedBy { it.timestamp }.forEach { info ->
                report(info, handled)?.let { store.write(it) }
            }
        }
        consent.exitInfoSince = maxOf(newest, since)
    }

    private fun report(info: ApplicationExitInfo, handled: Set<Int>): StoredCrash? {
        val visible = info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
        val kind = when (info.reason) {
            ApplicationExitInfo.REASON_ANR -> CrashKinds.ANR
            ApplicationExitInfo.REASON_CRASH_NATIVE -> CrashKinds.NATIVE_CRASH
            ApplicationExitInfo.REASON_CRASH -> CrashKinds.CRASH.takeIf { info.pid !in handled }
            ApplicationExitInfo.REASON_LOW_MEMORY -> CrashKinds.LOW_MEMORY.takeIf { visible }
            else -> null
        } ?: return null
        var report = base(kind, info.timestamp).copy(
            foreground = visible,
            exitDescription = info.description?.let { CrashText.middle(it, 1024) },
            context = CrashContext.parseSummary(info.processStateSummary),
        )
        when (kind) {
            CrashKinds.ANR -> report = report.copy(anrTrace = trace(info)?.let {
                CrashText.middle(it.decodeToString(), CrashText.MAX_DUMP_BYTES)
            })
            CrashKinds.NATIVE_CRASH -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val read = readTrace(info, MAX_TOMBSTONE_READ)
                val gzipped = read.getOrNull()?.let(::gzip)
                report = report.copy(
                    nativeTombstone = gzipped?.takeIf { it.size <= MAX_TOMBSTONE_GZIP }
                        ?.let { Base64.encodeToString(it, Base64.NO_WRAP) },
                    exitDescription = listOfNotNull(info.description, tombstoneNote(read, gzipped?.size))
                        .joinToString("; ").ifEmpty { null }?.let { CrashText.middle(it, 1024) },
                )
            }
        }
        return StoredCrash(environment.name, info.pid, askable = kind != CrashKinds.LOW_MEMORY, report = report)
    }

    private fun readTrace(info: ApplicationExitInfo, max: Int = MAX_TRACE_READ): Result<ByteArray?> =
        runCatching { info.traceInputStream?.use { it.readUpTo(max) } }

    private fun trace(info: ApplicationExitInfo): ByteArray? = readTrace(info).getOrNull()

    /** The tombstone goes gzipped (base64 `H4sI…`); `scripts/retrace-crash.sh --tombstone` unpacks it. */
    internal fun gzip(bytes: ByteArray): ByteArray =
        java.io.ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    /**
     * Why a native crash report carries no tombstone (null when it carries one), in its exit description: the
     * dashboard shows whether Android gave none, it could not be read, or it was over the server's limit.
     */
    internal fun tombstoneNote(read: Result<ByteArray?>, gzippedSize: Int?): String? {
        read.exceptionOrNull()?.let { return "tombstone unreadable: ${it.javaClass.name}" }
        val bytes = read.getOrNull() ?: return "no tombstone from Android"
        if (gzippedSize != null && gzippedSize <= MAX_TOMBSTONE_GZIP) return null
        val size = if (bytes.size >= MAX_TOMBSTONE_READ) "at least ${bytes.size}" else "${bytes.size}"
        return "tombstone of $size bytes ($gzippedSize gzipped) left out (limit $MAX_TOMBSTONE_GZIP gzipped)"
    }

    /** `readNBytes` needs API 33. */
    private fun InputStream.readUpTo(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /**
     * Test crashes of every kind the reports know (Settings → "Serwer", only where the environment switch shows:
     * the default household, and stage). None of them touches the server or the data.
     */
    object Debug {
        /** A crash on the main thread with a cause chain and a suppressed exception, like a coroutine failure. */
        fun crash(): Nothing {
            val cause = IllegalArgumentException("Test cause: the deepest exception of the chain")
            val error = IllegalStateException("Test crash on the main thread (Settings)", cause)
            error.addSuppressed(UnsupportedOperationException("Test suppressed exception"))
            throw error
        }

        /** An uncaught exception on a background thread. */
        fun crashInBackground() {
            Thread({ throw IllegalStateException("Test crash on a background thread (Settings)") }, "crash-test").start()
        }

        /** Blocks the main thread; Android declares an ANR once the screen is touched during it (20 s: emulators wait 15 s). */
        fun hang() = Thread.sleep(20_000)

        /** SIGSEGV to this process: a native crash, reported at the next start (a tombstone from Android 12). */
        fun nativeCrash() = Process.sendSignal(Process.myPid(), 11) // SIGSEGV

        /** Allocates until the heap runs out: an OutOfMemoryError crash (the handler's minimal report). */
        fun outOfMemory() {
            val hoard = ArrayList<ByteArray>()
            while (true) hoard.add(ByteArray(8 * 1024 * 1024))
        }
    }
}
