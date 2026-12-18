package com.gatar.recipedealer.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gatar.recipedealer.BuildConfig
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.FeedbackRequest
import com.gatar.recipedealer.capture.Dictation
import com.gatar.recipedealer.capture.DictationRecorder
import com.gatar.recipedealer.container
import com.gatar.recipedealer.ui.icons.Mic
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

/** Where "Wyślij opinię" was opened (`origin` of `POST /v1/feedback`). */
enum class FeedbackOrigin(val wire: String) { SETTINGS("settings"), MENU("menu") }

/** The steps of the feedback dialog (docs/feedback.md §1). */
sealed interface FeedbackPhase {
    data object Choose : FeedbackPhase
    data object Recording : FeedbackPhase
    data object Transcribing : FeedbackPhase
    /** [retry]: the recording is still on the phone and can be sent to transcription again. */
    data class VoiceError(val message: String, val retry: Boolean) : FeedbackPhase
    /** Typing, or correcting the text read from the recording ([voice]). */
    data class Edit(val voice: Boolean, val error: String? = null) : FeedbackPhase
    data object Sending : FeedbackPhase
    data object Sent : FeedbackPhase
}

/**
 * "Wyślij opinię": typed, or recorded (at most [MAX_RECORDING_MS]) and turned into text by the server
 * (`POST /v1/transcriptions`, Mistral; the server keeps no audio). The user sees and may correct the text, then only
 * the text goes to `POST /v1/feedback`. The recording lives in `cacheDir` until it is transcribed, discarded or the
 * dialog closes; it is never sent as feedback.
 */
class FeedbackViewModel(app: Application) : AndroidViewModel(app) {
    private val context = app
    private val container = app.container
    private val _phase = MutableStateFlow<FeedbackPhase>(FeedbackPhase.Choose)
    val phase = _phase.asStateFlow()
    private val _elapsedMs = MutableStateFlow(0L)
    val elapsedMs = _elapsedMs.asStateFlow()
    private val _text = MutableStateFlow("")
    val text = _text.asStateFlow()

    private var recorder: DictationRecorder? = null
    private var ticker: Job? = null
    private var audioSeconds: Double? = null
    private val file = File(app.cacheDir, "feedback/recording.m4a")

    fun setText(value: String) {
        _text.value = value.take(MAX_TEXT_CHARS)
    }

    fun write() {
        discardRecording()
        audioSeconds = null
        _phase.value = FeedbackPhase.Edit(voice = false)
    }

    fun startRecording() {
        if (_phase.value !is FeedbackPhase.Choose && _phase.value !is FeedbackPhase.VoiceError) return
        file.parentFile?.mkdirs()
        file.delete()
        val r = runCatching {
            DictationRecorder(context, file, onMaxDuration = { finishRecording() }, maxDurationMs = MAX_RECORDING_MS)
                .also { it.start() }
        }.getOrElse {
            _phase.value = FeedbackPhase.VoiceError(context.getString(R.string.dictation_mic_failed), retry = false)
            return
        }
        recorder = r
        _elapsedMs.value = 0
        _phase.value = FeedbackPhase.Recording
        ticker = viewModelScope.launch {
            var last = System.currentTimeMillis()
            while (isActive) {
                delay(200)
                val now = System.currentTimeMillis()
                _elapsedMs.value += now - last
                last = now
            }
        }
    }

    /** "Gotowe" (or the time limit): stop and transcribe. */
    fun finishRecording() {
        if (_phase.value != FeedbackPhase.Recording) return
        ticker?.cancel()
        val ok = recorder?.stop() == true
        recorder = null
        if (!ok) {
            file.delete()
            _phase.value = FeedbackPhase.VoiceError(context.getString(R.string.dictation_too_short), retry = false)
            return
        }
        transcribe()
    }

    fun retryTranscription() {
        if ((_phase.value as? FeedbackPhase.VoiceError)?.retry == true) transcribe()
    }

    private fun transcribe() = viewModelScope.launch {
        _phase.value = FeedbackPhase.Transcribing
        val client = container.backend() ?: run {
            _phase.value = FeedbackPhase.VoiceError(context.getString(R.string.api_no_backend), retry = false)
            return@launch
        }
        val test = testRecording()
        val audio = withContext(Dispatchers.IO) { (test ?: file).readBytes() }
        val r = client.transcribe(audio, if (test?.extension == "wav") "audio/wav" else Dictation.MEDIA_TYPE,
            Locale.getDefault().language.takeIf { it.length == 2 })
        val transcript = when {
            r is ApiResult.Ok -> r.value
            isMissingRoute(r) -> return@launch voiceError(context.getString(R.string.dictation_unsupported), retry = false)
            else -> return@launch voiceError(apiErrorText(context, r) ?: "?", retry = r !is ApiResult.Unauthorized)
        }
        if (transcript.text.isBlank()) return@launch voiceError(context.getString(R.string.dictation_nothing_heard), retry = false)
        file.delete()
        audioSeconds = transcript.audioSeconds ?: (_elapsedMs.value / 1000.0)
        setText(transcript.text.trim())
        _phase.value = FeedbackPhase.Edit(voice = true)
    }

    private fun voiceError(message: String, retry: Boolean) {
        if (!retry) file.delete()
        _phase.value = FeedbackPhase.VoiceError(message, retry)
    }

    fun send(origin: FeedbackOrigin) {
        val edit = _phase.value as? FeedbackPhase.Edit ?: return
        val body = _text.value.trim()
        if (body.isEmpty()) return
        _phase.value = FeedbackPhase.Sending
        viewModelScope.launch {
            val client = container.backend() ?: run {
                _phase.value = edit.copy(error = context.getString(R.string.api_no_backend))
                return@launch
            }
            val r = client.sendFeedback(FeedbackRequest(
                text = body,
                source = if (edit.voice) "voice" else "text",
                audioSeconds = if (edit.voice) audioSeconds else null,
                appVersion = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                buildType = BuildConfig.BUILD_TYPE,
                language = Locale.getDefault().toLanguageTag(),
                origin = origin.wire,
            ))
            _phase.value = when {
                r is ApiResult.Ok -> FeedbackPhase.Sent.also { _text.value = "" }
                else -> edit.copy(error = feedbackErrorText(r))
            }
        }
    }

    private fun feedbackErrorText(r: ApiResult<*>): String = when {
        isMissingRoute(r) -> context.getString(R.string.feedback_unsupported)
        r is ApiResult.Failed && r.error == FEEDBACK_DISABLED -> context.getString(R.string.feedback_disabled)
        r is ApiResult.Failed && r.error == FEEDBACK_LIMIT -> context.getString(R.string.feedback_limit)
        else -> apiErrorText(context, r) ?: "?"
    }

    /** Back to the start; the recording and the text go. */
    fun reset() {
        discardRecording()
        audioSeconds = null
        _text.value = ""
        _elapsedMs.value = 0
        _phase.value = FeedbackPhase.Choose
    }

    private fun discardRecording() {
        ticker?.cancel()
        recorder?.discard()
        recorder = null
        file.delete()
    }

    /** Debug builds: the dictation's test recording replaces the microphone (the emulator hears nothing). */
    private fun testRecording(): File? = if (!BuildConfig.DEBUG) null
        else listOf("m4a", "wav").map { File(context.filesDir, "dictation-test.$it") }.firstOrNull { it.isFile }

    override fun onCleared() {
        discardRecording()
    }

    companion object {
        const val MAX_RECORDING_MS = 3 * 60 * 1000
        const val MAX_TEXT_CHARS = 4000
        const val FEEDBACK_DISABLED = "feedback_disabled"
        const val FEEDBACK_LIMIT = "feedback_limit_reached"
    }
}

/**
 * The "Wyślij opinię" popup: first "Napisz" or "Nagraj", then the text (typed, or read from the recording and open
 * to corrections), "Wyślij", thanks. Closing it at any step drops the recording and the text; a rotation keeps
 * them. Taps outside do not close it (a recording or a long text would be lost).
 */
@Composable
fun FeedbackDialog(origin: FeedbackOrigin, onDismiss: () -> Unit, vm: FeedbackViewModel = viewModel(key = "feedback")) {
    val context = LocalContext.current
    val phase by vm.phase.collectAsStateWithLifecycle()
    val text by vm.text.collectAsStateWithLifecycle()
    val elapsed by vm.elapsedMs.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    // granted → the user taps "Nagraj" once more, as in the dictation (an automatic start surprised users)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
    }
    // a fresh dialog starts empty; a recreated one (rotation) keeps the view model's step and text
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!started) vm.reset()
        started = true
    }
    fun close() {
        vm.reset()
        onDismiss()
    }
    fun record() {
        denied = false
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startRecording()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    AlertDialog(
        onDismissRequest = ::close,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(if (phase == FeedbackPhase.Sent) R.string.feedback_thanks_title else R.string.feedback_title)) },
        text = {
            // scrolls on short screens (landscape), else the buttons get squashed
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val p = phase) {
                    FeedbackPhase.Choose -> {
                        Text(stringResource(R.string.feedback_intro), style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = vm::write, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Edit, null, Modifier.padding(end = 8.dp))
                            Text(stringResource(R.string.feedback_write))
                        }
                        Button(onClick = ::record, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Mic, null, Modifier.padding(end = 8.dp))
                            Text(stringResource(R.string.feedback_record))
                        }
                        if (denied) {
                            Text(stringResource(R.string.feedback_permission_denied), color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    FeedbackPhase.Recording -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Default.Mic, null, tint = MaterialTheme.colorScheme.error)
                            Text(stringResource(R.string.feedback_recording, clock(elapsed), clock(FeedbackViewModel.MAX_RECORDING_MS.toLong())),
                                style = MaterialTheme.typography.titleMedium)
                        }
                        Text(stringResource(R.string.feedback_recording_hint), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FeedbackPhase.Transcribing, FeedbackPhase.Sending -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                            Text(stringResource(if (p == FeedbackPhase.Sending) R.string.feedback_sending else R.string.feedback_transcribing))
                        }
                    }
                    is FeedbackPhase.VoiceError -> {
                        Text(p.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        if (p.retry) {
                            OutlinedButton(onClick = vm::retryTranscription, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.dictation_retry))
                            }
                        }
                        OutlinedButton(onClick = ::record, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.dictation_again))
                        }
                        OutlinedButton(onClick = vm::write, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.feedback_write_instead))
                        }
                    }
                    is FeedbackPhase.Edit -> {
                        if (p.voice) {
                            Text(stringResource(R.string.feedback_voice_review), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        OutlinedTextField(
                            value = text,
                            onValueChange = vm::setText,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                            placeholder = { Text(stringResource(R.string.feedback_placeholder)) },
                            supportingText = { Text("${text.length} / ${FeedbackViewModel.MAX_TEXT_CHARS}") },
                        )
                        p.error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    FeedbackPhase.Sent -> Text(stringResource(R.string.feedback_thanks), style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            when (phase) {
                FeedbackPhase.Recording -> Button(onClick = vm::finishRecording) { Text(stringResource(R.string.dictation_done)) }
                is FeedbackPhase.Edit -> Button(onClick = { vm.send(origin) }, enabled = text.isNotBlank()) {
                    Text(stringResource(R.string.feedback_send))
                }
                FeedbackPhase.Sent -> Button(onClick = ::close) { Text(stringResource(R.string.close)) }
                else -> Unit
            }
        },
        dismissButton = {
            if (phase != FeedbackPhase.Sent && phase != FeedbackPhase.Sending) {
                TextButton(onClick = ::close) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
