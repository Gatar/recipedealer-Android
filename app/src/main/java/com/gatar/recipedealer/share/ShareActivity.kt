package com.gatar.recipedealer.share

import android.content.Context
import com.gatar.recipedealer.settings.AppLanguage
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.gatar.recipedealer.MainActivity
import com.gatar.recipedealer.R
import com.gatar.recipedealer.capture.CaptureJob
import com.gatar.recipedealer.capture.CaptureProcessor
import com.gatar.recipedealer.capture.CaptureService
import com.gatar.recipedealer.container
import com.gatar.recipedealer.model.SourceType
import com.gatar.recipedealer.web.BrowserActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * Translucent trampoline for ACTION_SEND / ACTION_SEND_MULTIPLE. Reads the share, copies shared files into app
 * storage (URI grants end with this activity), hands the capture to [CaptureService] and finishes – the user stays
 * in the source app. With background mode off, the capture screen opens in the app instead.
 */
class ShareActivity : ComponentActivity() {
    // Android 11–12: the language chosen in Settings (13+: the system's per-app language)
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.gatar.recipedealer.crash.CrashContext.screen("ShareActivity")
        if (savedInstanceState != null) return
        val request = readRequest(intent)
        if (ShareRouter.route(request) == null && request.files.none(com.gatar.recipedealer.capture.DocxText::isDocx)) {
            Toast.makeText(this, R.string.share_nothing, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        lifecycleScope.launch {
            when (val it = CaptureLauncher.launch(this@ShareActivity, request, inApp = false)) {
                // several photos are read as pages of one recipe (D4-3): say so, the other dishes would vanish silently
                CaptureLauncher.Outcome.BACKGROUND -> if (request.files.count { f -> f.mimeType?.startsWith("image/") == true } > 1)
                    Toast.makeText(this@ShareActivity, R.string.share_toast_photos, Toast.LENGTH_LONG).show()
                    else Toast.makeText(this@ShareActivity, R.string.share_toast, Toast.LENGTH_SHORT).show()
                CaptureLauncher.Outcome.NOTHING -> Toast.makeText(this@ShareActivity, R.string.share_nothing, Toast.LENGTH_LONG).show()
                CaptureLauncher.Outcome.OPENED -> Unit
                is CaptureLauncher.Outcome.Refused -> Toast.makeText(this@ShareActivity, it.message, Toast.LENGTH_LONG).show()
            }
            finish()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION") overridePendingTransition(0, 0)
            }
        }
    }

    private fun readRequest(intent: Intent): ShareRequest {
        val uris = buildList {
            if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(::addAll)
            } else {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(::add)
            }
            if (ShareRouter.clipDataIsContent(intent.type, hasExtraStream = isNotEmpty())) {
                intent.clipData?.let { c -> for (i in 0 until c.itemCount) c.getItemAt(i).uri?.let(::add) }
            }
        }.distinct()
        val ignoredPreviews = if (uris.isEmpty()) intent.clipData?.let { c -> (0 until c.itemCount).count { c.getItemAt(it).uri != null } } ?: 0 else 0
        val extras = intent.extras?.keySet()?.sorted()?.map { key ->
            @Suppress("DEPRECATION") val v = intent.extras?.get(key)
            "$key=${v?.javaClass?.simpleName ?: "null"}"
        }.orEmpty() + listOfNotNull(ignoredPreviews.takeIf { it > 0 }?.let { "clipData: $it preview URI(s) ignored" })
        return ShareRequest(
            captureId = UUID.randomUUID().toString(),
            capturedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString(),
            action = intent.action,
            mimeType = intent.type,
            text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
            subject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
            title = intent.getCharSequenceExtra(Intent.EXTRA_TITLE)?.toString(),
            referrer = referrer?.takeIf { it.scheme == "android-app" }?.host,
            files = uris.map { CaptureLauncher.sharedFile(this, it, intent.type) },
            extras = extras,
        )
    }
}
