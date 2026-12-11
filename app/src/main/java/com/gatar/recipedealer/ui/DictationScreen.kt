package com.gatar.recipedealer.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gatar.recipedealer.BuildConfig
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.CaptureStates
import com.gatar.recipedealer.capture.Dictation
import com.gatar.recipedealer.capture.DictationRecorder
import com.gatar.recipedealer.container
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.store.CaptureStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** Where "Podyktuj przepis" is; see [Dictation]. */
sealed interface DictationPhase {
    data object Ready : DictationPhase
    data class Recording(val paused: Boolean) : DictationPhase
    data object Transcribing : DictationPhase
    data class Structuring(val transcript: String) : DictationPhase
    data class Finished(val recipeId: String) : DictationPhase
    /** The server wants a decision or help (decision screen). */
    data class NeedsUser(val captureId: String) : DictationPhase
    /** Still processing after the wait: the notification will tell. */
    data object Slow : DictationPhase
    /** [retry]: the recording is kept and transcription can run again. */
    /** [account]: preview mode, the transcription needs a login first (the recording stays for "Spróbuj ponownie"). */
    data class Error(val message: String, val retry: Boolean, val account: Boolean = false) : DictationPhase
}

class DictationViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app
    private val container = app.container
    private val _phase = MutableStateFlow<DictationPhase>(DictationPhase.Ready)
    val phase = _phase.asStateFlow()
    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs = _elapsedMs.asStateFlow()
    private val _amplitude = MutableStateFlow(0f)
    val amplitude = _amplitude.asStateFlow()

    private var recorder: DictationRecorder? = null
    private var ticker: Job? = null
    private val file = File(app.cacheDir, "dictation/recording.m4a")

    fun start() {
        if (_phase.value != DictationPhase.Ready) return
        file.parentFile?.mkdirs()
        file.delete()
        val r = runCatching { DictationRecorder(context, file, onMaxDuration = { finish() }).also { it.start() } }.getOrElse {
            _phase.value = DictationPhase.Error(context.getString(R.string.dictation_mic_failed), retry = false)
            return
        }
        recorder = r
        _elapsedMs.value = 0
        _phase.value = DictationPhase.Recording(paused = false)
        ticker = viewModelScope.launch {
            var last = System.currentTimeMillis()
            while (isActive) {
                delay(80)
                val now = System.currentTimeMillis()
                val p = _phase.value
                if (p is DictationPhase.Recording && !p.paused) {
                    _elapsedMs.value += now - last
                    _amplitude.value = r.amplitude()
                } else _amplitude.value = 0f
                last = now
            }
        }
    }

    fun togglePause() {
        val p = _phase.value as? DictationPhase.Recording ?: return
        val r = recorder ?: return
        runCatching { if (p.paused) r.resume() else r.pause() }
        _phase.value = DictationPhase.Recording(paused = !p.paused)
    }

    /** "Gotowe": stop, transcribe, send, wait for the server. */
    fun finish() {
        if (_phase.value !is DictationPhase.Recording) return
        ticker?.cancel()
        val ok = recorder?.stop() == true
        recorder = null
        if (!ok) {
            _phase.value = DictationPhase.Error(context.getString(R.string.dictation_too_short), retry = false)
            return
        }
        transcribe()
    }

    fun retry() {
        if ((_phase.value as? DictationPhase.Error)?.retry == true) transcribe() else reset()
    }

    fun reset() {
        recorder?.discard()
        recorder = null
        ticker?.cancel()
        file.delete()
        _elapsedMs.value = 0
        _phase.value = DictationPhase.Ready
    }

    private fun transcribe() = viewModelScope.launch {
        _phase.value = DictationPhase.Transcribing
        val client = container.backend() ?: run {
            _phase.value = if (container.settings.current.hasBackend && !container.settings.current.signedIn) {
                DictationPhase.Error(context.getString(R.string.gate_dictation), retry = true, account = true)
            } else DictationPhase.Error(context.getString(R.string.api_no_backend), retry = false)
            return@launch
        }
        val test = testRecording()
        val audio = withContext(Dispatchers.IO) { (test ?: file).readBytes() }
        val t0 = System.currentTimeMillis()
        val r = client.transcribe(audio, if (test?.extension == "wav") "audio/wav" else Dictation.MEDIA_TYPE, Locale.getDefault().language.takeIf { it.length == 2 })
        val ms = System.currentTimeMillis() - t0
        val transcript = when {
            r is ApiResult.Ok -> r.value
            isMissingRoute(r) -> return@launch fail(context.getString(R.string.dictation_unsupported), retry = false)
            else -> return@launch fail(apiErrorText(context, r) ?: "?", retry = r !is ApiResult.Unauthorized)
        }
        if (transcript.text.isBlank()) return@launch fail(context.getString(R.string.dictation_nothing_heard), retry = false)
        file.delete()
        _phase.value = DictationPhase.Structuring(transcript.text.trim())
        val id = Dictation.send(context, transcript.text, transcript.audioSeconds, ms)
        _phase.value = waitForServer(id)
    }

    private fun fail(message: String, retry: Boolean) {
        _phase.value = DictationPhase.Error(message, retry)
    }

    /**
     * Polls the upload, then the capture, until the server is done (up to ~4 minutes). The upload worker already
     * decides NEW for the first recipe; a capture with more recipes is decided NEW here as well.
     */
    private suspend fun waitForServer(id: String): DictationPhase {
        val deadline = System.currentTimeMillis() + 4 * 60_000
        while (System.currentTimeMillis() < deadline) {
            val state = container.store.get(id)?.state
            if (state?.status == CaptureStatus.FAILED) {
                return DictationPhase.Error(state.error ?: context.getString(R.string.dictation_send_failed), retry = false)
            }
            if (state?.status == CaptureStatus.SENT) {
                val view = (container.inbox.load(id) as? ApiResult.Ok)?.value
                when {
                    view == null || Inbox.isPending(view.status) -> Unit
                    view.status == CaptureStates.NEEDS_DECISION -> container.inbox.resolveAllAsNew(view)
                    view.status == CaptureStates.DONE && view.recipes.isNotEmpty() -> {
                        container.recipeSync.sync()
                        return DictationPhase.Finished(view.recipes.first().recipeId)
                    }
                    else -> return DictationPhase.NeedsUser(id)
                }
            }
            delay(2_000)
        }
        return DictationPhase.Slow
    }

    /**
     * Debug builds only: `files/dictation-test.m4a` or `.wav`, when present, replaces the recording (the emulator's
     * microphone hears nothing).
     */
    private fun testRecording(): File? = if (!BuildConfig.DEBUG) null
        else listOf("m4a", "wav").map { File(context.filesDir, "dictation-test.$it") }.firstOrNull { it.isFile }

    override fun onCleared() {
        recorder?.discard()
        if (_phase.value !is DictationPhase.Error) file.delete()
    }
}

/**
 * "Podyktuj przepis": a big microphone that breathes with the voice, a timer, pause and "Gotowe"; then an animation
 * through the server's steps, and the recipe editor with what was understood.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictationScreen(
    onBack: () -> Unit,
    onFinished: (String) -> Unit,
    onDecision: (String) -> Unit,
    onLogin: () -> Unit = {},
    vm: DictationViewModel = viewModel(),
) {
    val context = LocalContext.current
    val phase by vm.phase.collectAsStateWithLifecycle()
    val elapsed by vm.elapsedMs.collectAsStateWithLifecycle()
    val amplitude by vm.amplitude.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    // granted → the user taps once more to start (user, 2026-12-02): starting at once turned the next tap, meant as
    // "start", into "stop"; with "only this time" grants this happens on many first taps
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
    }
    fun startRecording() {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.start()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(phase) {
        when (val p = phase) {
            is DictationPhase.Finished -> onFinished(p.recipeId)
            is DictationPhase.NeedsUser -> onDecision(p.captureId)
            else -> Unit
        }
    }
    // a recording or a transcription in flight would be lost; once sent, leaving is safe (a notification follows)
    val losing = phase is DictationPhase.Recording || phase == DictationPhase.Transcribing
    BackHandler(enabled = losing) { confirmLeave = true }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.dictation_title)) },
                navigationIcon = {
                    IconButton(onClick = { if (losing) confirmLeave = true else onBack() }) {
                        Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (val p = phase) {
                DictationPhase.Ready -> {
                    Hint()
                    Spacer(Modifier.height(48.dp))
                    MicButton(level = 0f, active = false, onClick = ::startRecording)
                    Spacer(Modifier.height(24.dp))
                    Text(stringResource(R.string.dictation_tap_to_start), style = MaterialTheme.typography.titleMedium)
                    if (denied) {
                        Spacer(Modifier.height(16.dp))
                        Text(stringResource(R.string.dictation_permission_denied), color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center)
                    }
                }
                is DictationPhase.Recording -> {
                    Hint()
                    Spacer(Modifier.height(48.dp))
                    MicButton(level = if (p.paused) 0f else amplitude, active = !p.paused, onClick = vm::finish)
                    Spacer(Modifier.height(24.dp))
                    Text(clock(elapsed), style = MaterialTheme.typography.displaySmall)
                    Text(stringResource(if (p.paused) R.string.dictation_paused else R.string.dictation_listening),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(32.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedButton(onClick = vm::togglePause) {
                            Icon(if (p.paused) Icons.Default.PlayArrow else Icons.Default.Pause, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(if (p.paused) R.string.dictation_resume else R.string.dictation_pause))
                        }
                        Button(onClick = vm::finish) {
                            Icon(Icons.Default.Stop, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.dictation_done))
                        }
                    }
                }
                DictationPhase.Transcribing -> Processing(step = 1, transcript = null)
                is DictationPhase.Structuring -> Processing(step = 2, transcript = p.transcript)
                is DictationPhase.Finished, is DictationPhase.NeedsUser -> Processing(step = 3, transcript = null)
                DictationPhase.Slow -> {
                    Spacer(Modifier.height(48.dp))
                    Text(stringResource(R.string.dictation_slow), textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = onBack) { Text(stringResource(R.string.close)) }
                }
                is DictationPhase.Error -> {
                    Spacer(Modifier.height(48.dp))
                    Text(p.message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(24.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedButton(onClick = onBack) { Text(stringResource(R.string.close)) }
                        if (p.account && !context.container.settings.current.signedIn) {
                            Button(onClick = onLogin) { Text(stringResource(R.string.login)) }
                        } else Button(onClick = vm::retry) {
                            Text(stringResource(if (p.retry) R.string.dictation_retry else R.string.dictation_again))
                        }
                    }
                }
            }
        }
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.dictation_leave_title)) },
            text = { Text(stringResource(R.string.dictation_leave_text)) },
            confirmButton = { TextButton(onClick = { confirmLeave = false; vm.reset(); onBack() }) { Text(stringResource(R.string.dictation_leave)) } },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun Hint() {
    Text(stringResource(R.string.dictation_hint), textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** The microphone; while recording, a ring grows with the voice's loudness and the button breathes slowly. */
@Composable
private fun MicButton(level: Float, active: Boolean, onClick: () -> Unit) {
    val ring by animateFloatAsState(1f + 0.6f * level, tween(120), label = "ring")
    val breath by rememberInfiniteTransition(label = "breath").animateFloat(
        1f, if (active) 1.06f else 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b",
    )
    val primary = MaterialTheme.colorScheme.primary
    Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
        if (active) {
            Box(Modifier.size(120.dp).scale(ring).alpha(0.25f).background(primary, CircleShape))
        }
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(120.dp).scale(breath),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = if (active) MaterialTheme.colorScheme.error else primary),
        ) {
            Icon(if (active) Icons.Default.Stop else Icons.Default.Mic, stringResource(R.string.new_recipe_dictate), Modifier.size(56.dp))
        }
    }
}

/**
 * The wait: a spinning arc around an icon that changes with the step (sound waves → sparkle), the steps with ticks,
 * and the recognized text below once there is one, so the user sees that something was understood.
 */
@Composable
private fun Processing(step: Int, transcript: String?) {
    val spin by rememberInfiniteTransition(label = "spin").animateFloat(
        0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "s",
    )
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.9f, 1.1f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "p",
    )
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Spacer(Modifier.height(32.dp))
    Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
            drawArc(track, 0f, 360f, false, style = stroke)
            drawArc(primary, spin, 100f, false, style = stroke)
            drawArc(primary.copy(alpha = 0.4f), spin + 180f, 50f, false, style = stroke)
        }
        AnimatedContent(step, transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(400)) }, label = "icon") { s ->
            Icon(if (s <= 1) Icons.Default.GraphicEq else Icons.Default.AutoAwesome, null,
                Modifier.size(64.dp).scale(pulse), tint = primary)
        }
    }
    Spacer(Modifier.height(32.dp))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Step(stringResource(R.string.dictation_step_recording), done = true, current = false)
        Step(stringResource(R.string.dictation_step_transcribing), done = step > 1, current = step == 1)
        Step(stringResource(R.string.dictation_step_structuring), done = step > 2, current = step == 2)
        Step(stringResource(R.string.dictation_step_editor), done = false, current = step == 3)
    }
    if (transcript != null) {
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.dictation_heard), style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(4.dp))
        Text("„$transcript”", Modifier.heightIn(max = 160.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Step(label: String, done: Boolean, current: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            when {
                done -> Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                current -> {
                    val blink by rememberInfiniteTransition(label = "dot").animateFloat(
                        0.3f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "d",
                    )
                    Box(Modifier.size(10.dp).alpha(blink).background(MaterialTheme.colorScheme.primary, CircleShape))
                }
                else -> Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape))
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(label, style = if (current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
            color = if (done || current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
