package com.gatar.recipedealer.ui

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.gatar.recipedealer.BuildConfig
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiErrors
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.BackendClient
import com.gatar.recipedealer.api.CodePurposes
import com.gatar.recipedealer.api.Emails
import com.gatar.recipedealer.api.LoginKinds
import com.gatar.recipedealer.api.OwnerLogin
import com.gatar.recipedealer.api.Ticket
import com.gatar.recipedealer.api.failure
import com.gatar.recipedealer.container
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Google sign-in through Credential Manager ("Sign in with Google") with a server nonce (`POST
 * /v1/auth/google/nonce`, bound into the ID token), then `POST /v1/auth/google` → a [Ticket]. Null when the user
 * cancelled the account picker.
 */
suspend fun googleTicket(context: Context, client: BackendClient): ApiResult<Ticket>? {
    val nonce = when (val n = client.googleNonce()) {
        is ApiResult.Ok -> n.value.nonce
        else -> return n.failure()
    }
    val option = GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_SERVER_CLIENT_ID).setNonce(nonce).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    val idToken = try {
        val credential = CredentialManager.create(context).getCredential(context, request).credential
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return ApiResult.Failed(0, GOOGLE_FAILED, listOf("unexpected credential ${credential.type}"))
        }
        GoogleIdTokenCredential.createFrom(credential.data).idToken
    } catch (_: GetCredentialCancellationException) {
        return null
    } catch (e: GetCredentialException) {
        return ApiResult.Failed(0, GOOGLE_FAILED, listOfNotNull(e.type, e.message))
    } catch (e: Exception) {
        return ApiResult.Failed(0, GOOGLE_FAILED, listOfNotNull(e.message ?: e.javaClass.simpleName))
    }
    return client.googleLogin(idToken)
}

/** `ApiResult.Failed.error` of a Google sign-in that failed on the phone (no account, no Play services, …). */
const val GOOGLE_FAILED = "google_sign_in_failed"

/**
 * Login with an e-mail code: the address, "Wyślij kod", then the 6-digit code (paste works; it is sent as soon as
 * it has 6 digits), a countdown to "Wyślij ponownie" and the spam hint. Either of the two newest codes works.
 * [purpose] only changes the mail's text.
 */
@Composable
fun EmailCodeLogin(
    purpose: String,
    onTicket: (Ticket) -> Unit,
    initialEmail: String = "",
    enabled: Boolean = true,
) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf(initialEmail) }
    var sentTo by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableIntStateOf(0) }
    LaunchedEffect(sentTo, wait > 0) {
        while (wait > 0) { delay(1000); wait-- }
    }

    fun send() {
        val address = email.trim()
        busy = true
        error = null
        scope.launch {
            val r = container.anonymousBackend().startEmail(address, purpose)
            busy = false
            if (r is ApiResult.Ok) {
                sentTo = address
                code = ""
                wait = RESEND_SECONDS
            } else {
                error = accountErrorFor(context, r, address)
                // the message says to use a code already received: show the code field for it
                if (tooManyCodes(r)) { sentTo = address; code = ""; wait = RESEND_SECONDS }
            }
        }
    }

    fun verify(value: String) {
        val address = sentTo ?: return
        busy = true
        error = null
        scope.launch {
            val r = container.anonymousBackend().verifyEmail(address, value)
            busy = false
            if (r is ApiResult.Ok) onTicket(r.value) else {
                error = accountErrorFor(context, r, address)
                if (r is ApiResult.Failed && r.error == ApiErrors.INVALID_CODE) code = ""
            }
        }
    }

    val wrong = email.isNotBlank() && !Emails.valid(email)
    // small screens: the keyboard covered "Send code" until the user scrolled (D5-6)
    val sendButton = remember { BringIntoViewRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = email, onValueChange = { email = it; if (sentTo != null && it.trim() != sentTo) sentTo = null },
            label = { Text(stringResource(R.string.email_label)) },
            isError = wrong,
            supportingText = if (wrong) ({ Text(stringResource(R.string.email_wrong)) }) else null,
            singleLine = true,
            enabled = enabled && !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().onFocusChanged {
                if (it.isFocused) scope.launch { delay(KEYBOARD_SETTLE_MS); sendButton.bringIntoView() }
            },
        )
        if (sentTo == null) {
            Button(onClick = ::send, enabled = enabled && !busy && Emails.valid(email),
                modifier = Modifier.fillMaxWidth().bringIntoViewRequester(sendButton)) {
                Text(stringResource(if (busy) R.string.login_working else R.string.email_send_code))
            }
        } else {
            Text(stringResource(R.string.email_code_sent, sentTo!!), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(
                value = code,
                onValueChange = { v ->
                    val digits = v.filter(Char::isDigit).take(CODE_LENGTH)
                    code = digits
                    if (digits.length == CODE_LENGTH && !busy) verify(digits)
                },
                label = { Text(stringResource(R.string.email_code)) },
                placeholder = { Text("123456") },
                singleLine = true,
                enabled = enabled && !busy,
                // a one-time code, not a password: NumberPassword made Google Password Manager offer to save it
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode },
            )
            Text(stringResource(R.string.email_code_spam), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = ::send, enabled = enabled && !busy && wait == 0) {
                    Text(if (wait > 0) stringResource(R.string.email_resend_in, wait) else stringResource(R.string.email_resend))
                }
                if (busy) Text(stringResource(R.string.login_working), style = MaterialTheme.typography.bodySmall)
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    }
}

private const val CODE_LENGTH = 6
private const val RESEND_SECONDS = 60
/** The keyboard animates in for ~250 ms; scrolling earlier uses the old height. */
private const val KEYBOARD_SETTLE_MS = 400L

/** [apiErrorText] with the address's domain for `email_domain_invalid`. */
fun accountErrorFor(context: Context, r: ApiResult<*>, email: String? = null): String? =
    if (r is ApiResult.Failed && r.error == ApiErrors.EMAIL_DOMAIN_INVALID && email != null)
        context.getString(R.string.auth_email_domain_invalid, Emails.domain(email))
    else apiErrorText(context, r)

/** "Zaloguj się przez Google", with the hint for someone else's phone below it when [foreignHint]. */
@Composable
fun GoogleButton(onTicket: (Ticket) -> Unit, foreignHint: Boolean, enabled: Boolean = true, onError: (String?) -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(
            enabled = enabled && !busy,
            onClick = {
                busy = true
                onError(null)
                scope.launch {
                    val r = googleTicket(context, container.anonymousBackend())
                    busy = false
                    when (r) {
                        null -> Unit
                        is ApiResult.Ok -> onTicket(r.value)
                        else -> onError(apiErrorText(context, r))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(if (busy) R.string.login_working else R.string.login_google)) }
        if (foreignHint) {
            Text(stringResource(R.string.login_google_foreign), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * A login for one action on a device that already works: owner confirmation, a new address of the owner, accepting a
 * handover, claiming a migrated household. Google and an e-mail code; [allowGoogle] false for the backup address.
 * [foreignDevice]: the owner acts on another person's phone, so the code comes first and Google warns first that it
 * adds the account to this phone (plan §2, §7). [ownerLogins] are shown as a hint ("Zaloguj się jako właściciel: …").
 */
@Composable
fun IdentityDialog(
    title: String,
    text: String,
    purpose: String,
    onTicket: (Ticket) -> Unit,
    onDismiss: () -> Unit,
    allowGoogle: Boolean = true,
    foreignDevice: Boolean = false,
    ownerLogins: List<OwnerLogin> = emptyList(),
    error: String? = null,
) {
    val context = LocalContext.current
    var googleError by remember { mutableStateOf<String?>(null) }
    var warnGoogle by remember { mutableStateOf(false) }
    var googleConfirmed by remember { mutableStateOf(!foreignDevice) }
    val primaryEmail = ownerLogins.firstOrNull { it.kind == LoginKinds.EMAIL }?.email.orEmpty()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
                }
                Text(text, style = MaterialTheme.typography.bodyMedium)
                if (ownerLogins.isNotEmpty()) {
                    Text(stringResource(R.string.identity_owner_logins, ownerLogins.joinToString(", ") { loginLabel(context, it) }),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                @Composable
                fun google() {
                    if (!allowGoogle) return
                    if (googleConfirmed) {
                        GoogleButton(onTicket, foreignHint = false, onError = { googleError = it })
                    } else {
                        OutlinedButton(onClick = { warnGoogle = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.login_google))
                        }
                    }
                    googleError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                }
                if (!foreignDevice) {
                    google()
                    if (allowGoogle) OrDivider()
                }
                EmailCodeLogin(purpose, onTicket, initialEmail = primaryEmail)
                if (foreignDevice && allowGoogle) {
                    OrDivider()
                    google()
                }
            }
        }
    }
    if (warnGoogle) {
        AlertDialog(
            onDismissRequest = { warnGoogle = false },
            text = { Text(stringResource(R.string.login_google_foreign)) },
            confirmButton = {
                TextButton(onClick = { warnGoogle = false; googleConfirmed = true }) { Text(stringResource(R.string.login_google_anyway)) }
            },
            dismissButton = { TextButton(onClick = { warnGoogle = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** "a@gmail.com (Google)" / "b@wp.pl". */
fun loginLabel(context: Context, login: OwnerLogin): String =
    if (login.kind == LoginKinds.GOOGLE) context.getString(R.string.login_kind_google, login.email.orEmpty())
    else login.email.orEmpty()

/** ——— LUB ——— */
@Composable
fun OrDivider() {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(Modifier.weight(1f))
        Text(stringResource(R.string.login_or), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
        HorizontalDivider(Modifier.weight(1f))
    }
}

/** Purpose of the e-mail code for an [IdentityDialog]. */
object IdentityPurposes {
    const val OWNER = CodePurposes.OWNER_CONFIRMATION
    const val NEW_ADDRESS = CodePurposes.NEW_ADDRESS
    const val LOGIN = CodePurposes.LOGIN
}
