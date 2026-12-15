package com.gatar.recipedealer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatar.recipedealer.R
import com.gatar.recipedealer.crash.CrashConsent
import com.gatar.recipedealer.crash.CrashReporter

/**
 * After a crash, at the next start (docs/crash-reporting.md §1): "Wysyłaj zawsze" is the highlighted button (one tap,
 * an active choice, instead of a pre-ticked box), "Tylko tym razem" sends what waits now, "Nie wysyłaj" deletes it and
 * stops asking. Closing without an answer asks again at a later start, at most once a day.
 */
@Composable
fun CrashConsentDialog() {
    val ask by CrashReporter.ask.collectAsStateWithLifecycle()
    if (!ask) return
    val context = LocalContext.current.applicationContext
    AlertDialog(
        onDismissRequest = { CrashReporter.dismiss() },
        title = { Text(stringResource(R.string.crash_dialog_title)) },
        text = { Text(stringResource(R.string.crash_dialog_text)) },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = { CrashReporter.answer(context, CrashConsent.State.ALWAYS) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.crash_send_always))
                }
                TextButton(onClick = { CrashReporter.answer(context, CrashConsent.State.UNASKED, once = true) },
                    Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.crash_send_once))
                }
                TextButton(onClick = { CrashReporter.answer(context, CrashConsent.State.NEVER) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.crash_send_never))
                }
            }
        },
    )
}
