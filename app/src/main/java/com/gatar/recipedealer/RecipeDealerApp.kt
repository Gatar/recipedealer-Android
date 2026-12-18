package com.gatar.recipedealer

import com.gatar.recipedealer.settings.AppLanguage
import kotlinx.coroutines.launch
import com.gatar.recipedealer.account.RestoreKeys
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.webkit.WebView
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.BackendClient
import com.gatar.recipedealer.api.RevokeReasons
import com.gatar.recipedealer.api.Me
import com.gatar.recipedealer.api.Session
import com.gatar.recipedealer.api.TagCatalog
import com.gatar.recipedealer.settings.AppEnvironment
import com.gatar.recipedealer.settings.AppSettings
import com.gatar.recipedealer.capture.CaptureProcessor
import com.gatar.recipedealer.crash.CrashReporter
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.recipes.ImageCache
import com.gatar.recipedealer.recipes.RecipeCache
import com.gatar.recipedealer.recipes.SampleRecipes
import com.gatar.recipedealer.recipes.RecipeSync
import com.gatar.recipedealer.recipes.SyncWorker
import com.gatar.recipedealer.recipes.TagCatalogStore
import com.gatar.recipedealer.capture.ImageSourceExtractor
import com.gatar.recipedealer.capture.PdfSourceExtractor
import com.gatar.recipedealer.model.SourceType
import com.gatar.recipedealer.ocr.OcrEngine
import com.gatar.recipedealer.web.ExtractorScripts
import com.gatar.recipedealer.web.TextSourceExtractor
import com.gatar.recipedealer.web.Transcriber
import com.gatar.recipedealer.web.WebSourceExtractor
import com.gatar.recipedealer.settings.ClientSwitches
import com.gatar.recipedealer.settings.EnvironmentStore
import com.gatar.recipedealer.settings.SettingsRepository
import com.gatar.recipedealer.store.CaptureStore
import com.gatar.recipedealer.ui.isMissingRoute
import com.gatar.recipedealer.upload.UploadQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class RecipeDealerApp : Application() {
    lateinit var container: AppContainer
        private set

    // Android 11–12: notifications and background texts in the language chosen in Settings
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLanguage.wrap(base))

    override fun onCreate() {
        super.onCreate()
        // first, so a crash while the rest starts is recorded too (docs/crash-reporting.md §2)
        CrashReporter.install(this)
        // Whole-page snapshots for the OCR fallback; must run before the first WebView is created.
        WebView.enableSlowWholeDocumentDraw()
        container = AppContainer(this)
        UploadQueue.resume(this, includeAuthFailures = false)
        com.gatar.recipedealer.capture.NetworkRetry.resume(this)
        SyncWorker.schedulePeriodic(this)
        Notifications.createChannels(this)
        container.appScope.launch(Dispatchers.IO) {
            CrashReporter.afterStart(this@RecipeDealerApp, container.clientSwitches.crashReportsCached)
        }
        // Debug builds: chrome://inspect / CDP via `adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>`.
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) WebView.setWebContentsDebuggingEnabled(true)
    }
}

val Context.container get() = (applicationContext as RecipeDealerApp).container

class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** Production or stage, fixed for the process (switching restarts the app); its own login, captures and cache. */
    val environments = EnvironmentStore(context)
    val environment get() = environments.current
    private val dataDir = environments.current.dataDir(context.filesDir)
    val settings = SettingsRepository(context, environments.current)
    val store = CaptureStore(File(dataDir, "captures"))
    /** Server switches without a login (`GET /v1/client-config`), per environment. */
    val clientSwitches = ClientSwitches.of(context, environments.current) { anonymousBackend().clientConfig() }
    val scripts = ExtractorScripts(context)
    val ocr = OcrEngine()
    val processor = CaptureProcessor(
        context, store,
        mapOf(
            SourceType.TEXT to TextSourceExtractor(context, scripts),
            SourceType.WEB to WebSourceExtractor(context, scripts, ocr, Transcriber(::transcribe), clientSwitches::socialVideoMedia),
            SourceType.IMAGE to ImageSourceExtractor(ocr),
            SourceType.PDF to PdfSourceExtractor(ocr),
        ),
    )
    val inbox = Inbox(store, ::backend)
    val recipes = RecipeCache(File(dataDir, "recipes/recipes.json"))
    val tags = TagCatalogStore(File(dataDir, "recipes/tags.json"))
    val recipeSync = RecipeSync(recipes, ::backend, tags = tags)
    val images = ImageCache(File(dataDir, "recipes/images"), ::backend)
    init {
        processor.markInterrupted()
    }

    /**
     * Preview mode (no login): a capture was delivered and waits for an account; the app opens the account gate
     * (accounts plan §3) the next time its screen is up, then clears this.
     */
    val accountGate = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * Preview mode: the bundled sample recipes, in the app's language, while nothing is cached (a fresh install, after
     * leaving a household); after a language change (the activity is recreated) the bundled ones switch language.
     */
    fun seedSamples() {
        if (settings.current.signedIn) return
        val pack = SampleRecipes.assetFor(java.util.Locale.getDefault().language)
        val json = runCatching { context.assets.open(pack).use { it.readBytes().decodeToString() } }.getOrNull()
            ?: return
        val stored = SampleRecipes.IMAGES.values.toSet().mapNotNull { asset ->
            runCatching {
                val bytes = context.assets.open(asset).use { it.readBytes() }
                val sha = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                images.put(sha, bytes)?.let { asset to sha }
            }.getOrNull()
        }.toMap()
        val sketches = SampleRecipes.IMAGES.mapNotNull { (title, asset) -> stored[asset]?.let { title to it } }.toMap()
        recipes.seedBundledSamples(SampleRecipes.parse(json, sketches))
    }

    /** Queue a capture for sending (backend from the settings, else the local sender). */
    fun send(id: String) = UploadQueue.enqueue(context, id)

    /** "Wyślij jako nowy": send, and decide NEW for every extracted recipe without asking. */
    fun sendAsNew(id: String) {
        store.updateState(id) { it.copy(asNew = true) }
        send(id)
    }

    /** Speech-to-text of a social video's audio on the server; the note says why there is no text. */
    private suspend fun transcribe(audio: ByteArray, mediaType: String): Transcriber.Result {
        val client = backend() ?: return Transcriber.Result(null, "no server")
        return when (val r = client.transcribe(audio, mediaType)) {
            is ApiResult.Ok -> Transcriber.Result(r.value.text, "${r.value.text.length} chars, ${r.value.audioSeconds ?: "?"} s")
            is ApiResult.Failed -> Transcriber.Result(null, if (isMissingRoute(r)) "server without transcription" else "HTTP ${r.code} ${r.error}")
            is ApiResult.Retry -> Transcriber.Result(null, r.reason)
            else -> Transcriber.Result(null, r.toString())
        }
    }

    /**
     * Client for the backend in the settings; null without one (local mode) and before a login: preview mode sends
     * nothing to the server (accounts plan §3; logins use [anonymousBackend]). A dead token → welcome screen.
     */
    fun backend(): BackendClient? = settings.current.takeIf { it.hasBackend && it.signedIn }?.let {
        BackendClient(it.baseUrl, it.token,
            onUnauthorized = { reason, until -> UploadQueue.pauseForAuth(context, reason, until) })
    }

    /** Client without a token: logins, pairing. */
    fun anonymousBackend(): BackendClient = BackendClient(settings.current.baseUrl, token = null)

    /**
     * A new Session (login, new household, pairing code): the new token; the queue blocked by auth goes again. A
     * session of another household than the cached one empties the cache first (installs from before households
     * cached the default household).
     */
    fun signIn(session: Session) {
        // a device paused in a deleted household leaves it for good (stage 8): its person is elsewhere now
        val old = settings.current
        if (old.authRejected && old.revokedReason == RevokeReasons.PAUSED && old.token.isNotBlank() && old.token != session.token) {
            val paused = BackendClient(old.baseUrl, old.token)
            appScope.launch { paused.disconnectPaused() }
        }
        val cached = settings.current.householdId.ifBlank { AppSettings.DEFAULT_HOUSEHOLD_ID }
        val household = session.me.household.householdId
        if (household != cached) forgetHouseholdData()
        settings.update {
            it.copy(token = session.token, householdId = household, authRejected = false, revokedReason = "",
                welcomeSkipped = false, restoreChecked = true)
        }
        recipes.removeBundledSamples()
        remember(session.me)
        Notifications.cancelAuth(context)
        UploadQueue.resume(context, includeAuthFailures = true)
        SyncWorker.syncNow(context)
    }

    /**
     * This phone's restore key belongs to the signed-in device (accounts plan §6): registers one when the server has
     * none for it (new device, the key was used on another phone, the backend's `restoreKey` false) or the key was
     * made for the other environment. Needs an activity context (Credential Manager).
     */
    suspend fun ensureRestoreKey(activity: Context) {
        val client = backend() ?: return
        val me = (client.me() as? ApiResult.Ok)?.value ?: return
        val hasKey = me.restoreKey ?: return
        if (hasKey && environments.restoreKeyFor == environment) return
        if (RestoreKeys.register(activity, client)) environments.restoreKeyFor = environment
    }

    /** The paused device works again: its household was restored (by this device's owner login or another one). */
    fun resumeAfterRestore(me: Me) {
        remember(me)
        UploadQueue.resumeAfterRestore(context)
        SyncWorker.syncNow(context)
    }

    /**
     * After "Usuń dom": the server pauses the devices (403 `household_deleted` with the restore date) or, for an empty
     * household, revokes them; one call lets the welcome screen say which.
     */
    fun afterHouseholdDeleted() {
        val client = backend() ?: return
        appScope.launch { client.me() }
    }

    /** The names this device shows while offline and after its token died. */
    fun remember(me: Me) {
        // production says per login whether the household may switch (default household); another household's
        // login must not keep an earlier yes (D4-6: crash tests seen in another household)
        if (environment == AppEnvironment.PROD && environments.productionAllowed != me.environmentSwitch) {
            environments.switchAllowed = me.environmentSwitch
        }
        val s = settings.current
        val limit = me.household.limits?.recipes
        if (s.personName == me.personName && s.deviceName == me.deviceName && s.householdName == me.household.name &&
            s.householdId == me.household.householdId && s.recipeLimit == limit) return
        settings.update {
            it.copy(personName = me.personName, deviceName = me.deviceName, householdName = me.household.name,
                householdId = me.household.householdId, recipeLimit = limit)
        }
    }

    /**
     * The household's recipe limit when it is reached (D5-20: then no new recipe can be added, every source says so),
     * else null. Counts the cached recipes without samples, like the server's `usage.recipes`; the limit comes from
     * the last `GET /v1/me`. The server still holds a capture back at the limit when this count is out of date.
     */
    fun recipeLimitReached(): Int? {
        val s = settings.current
        val limit = s.recipeLimit?.takeIf { s.signedIn } ?: return null
        val count = recipes.recipes.value.count { !it.sample && !it.bundled }
        return limit.takeIf { count >= it }
    }

    /** [recipeLimitReached], asking the server first when the stored limit says full (it may have been raised). */
    suspend fun checkRecipeLimit(): Int? {
        if (recipeLimitReached() == null) return null
        val client = backend() ?: return recipeLimitReached()
        (kotlinx.coroutines.withTimeoutOrNull(LIMIT_CHECK_MS) { client.me() } as? ApiResult.Ok)?.let { remember(it.value) }
        return recipeLimitReached()
    }

    /**
     * Forgets the token (after "Odłącz to urządzenie", "Usuń mnie z domu", deleting the household, or a dead token on
     * the welcome screen). [forgetData]: the cached recipes, tags and photos go too.
     */
    fun signOut(forgetData: Boolean = false) {
        if (forgetData) forgetHouseholdData()
        // the key opened this device; a new phone must not continue as it
        if (environments.restoreKeyFor == environment) {
            environments.restoreKeyFor = null
            appScope.launch { RestoreKeys.clear(context) }
        }
        settings.update {
            it.copy(token = "", personName = "", authRejected = false, revokedReason = "", welcomeSkipped = false,
                householdId = if (forgetData) "" else it.householdId)
        }
    }

    /** Recipes, tags, photos and waiting captures of the household; the device's own captures stay. */
    fun forgetHouseholdData() {
        recipes.clear()
        tags.put(TagCatalog())
        images.clear()
        inbox.clear()
    }

    /** The device name from the system settings ("Galaxy Tab A8"), else the model. */
    fun defaultDeviceName(): String =
        android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
            ?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
}

/** Offline the stored limit decides after this long. */
private const val LIMIT_CHECK_MS = 4_000L
