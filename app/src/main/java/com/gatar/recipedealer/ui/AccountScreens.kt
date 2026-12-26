package com.gatar.recipedealer.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import com.gatar.recipedealer.api.RotateRequest
import com.gatar.recipedealer.api.RestorePreview
import com.gatar.recipedealer.account.RestoreKeys
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gatar.recipedealer.MainActivity
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiErrors
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.CodePurposes
import com.gatar.recipedealer.api.HouseholdPreview
import com.gatar.recipedealer.api.HouseholdRestoreRequest
import com.gatar.recipedealer.api.PairRequest
import com.gatar.recipedealer.api.PairingCodes
import com.gatar.recipedealer.api.ReplaceCandidate
import com.gatar.recipedealer.api.RevokeReasons
import com.gatar.recipedealer.api.Session
import com.gatar.recipedealer.api.SessionRequest
import com.gatar.recipedealer.api.Ticket
import com.gatar.recipedealer.api.replaceCandidate
import com.gatar.recipedealer.container
import com.gatar.recipedealer.settings.AppEnvironment
import com.gatar.recipedealer.settings.AppSettings
import kotlinx.coroutines.launch

/** Where the welcome flow is (plan §2). */
private sealed interface Step {
    /** First start: looking for a restore key of an old phone (silent, accounts plan §6). */
    data object Restoring : Step
    data object Start : Step
    /** QR scanner or a typed pairing code. */
    data object Join : Step
    /** Google or an e-mail code. */
    data object Login : Step
    /** A login without a household: "Czy ktoś z domowników już używa aplikacji?" */
    data class AskExisting(val ticket: Ticket) : Step
    /** "Jak masz na imię?" → a new household with the caller as its owner. */
    data class NewHousehold(val ticket: Ticket) : Step
    /** "Kim jesteś?": a person of [household], after a login ([ticket]) or a pairing code ([code]). */
    data class Who(val household: HouseholdPreview, val ticket: Ticket? = null, val code: String? = null,
        val restore: RestorePreview? = null) : Step
    /** The owner's login opens a deleted household (stage 8): "Przywróć dom" or "Zacznij od nowa". */
    data class RestoreHousehold(val ticket: Ticket) : Step
}

/**
 * The welcome screen (route `login`, opened while there is no working token): "Dołącz do domu" (pairing code, QR),
 * "Zaloguj się lub załóż dom" (Google or e-mail code; a login without a household founds one after asking whether
 * someone already uses the app), "Pomiń" (offline use of the cache). A dead token says why first: this device was
 * disconnected, its person removed or its household deleted. Success stores the Session and goes back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(gate: String? = null, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    // "Pomiń" / back: preview mode (plan §3); the welcome screen stops opening by itself
    fun skip() {
        if (!container.settings.current.signedIn && !container.settings.current.authRejected) {
            container.settings.update { it.copy(welcomeSkipped = true, restoreChecked = true) }
            container.seedSamples()
        }
        onBack()
    }
    var step by remember {
        val s = container.settings.current
        mutableStateOf(if (!s.signedIn && !s.authRejected && !s.restoreChecked) Step.Restoring else Step.Start)
    }
    var error by remember { mutableStateOf<String?>(null) }
    fun go(to: Step) { error = null; step = to }
    fun back() = when (step) {
        Step.Start, Step.Restoring -> skip()
        is Step.NewHousehold -> go(Step.Login)
        else -> go(Step.Start)
    }
    BackHandler(enabled = step != Step.Start) { back() }

    // a paused device (its household deleted): the owner may have restored it meanwhile
    LaunchedEffect(Unit) {
        val s = container.settings.current
        if (s.authRejected && s.revokedReason == RevokeReasons.PAUSED) {
            val me = (container.backend()?.me() as? ApiResult.Ok)?.value ?: return@LaunchedEffect
            container.resumeAfterRestore(me)
            Toast.makeText(context, resources.getString(R.string.restore_household_done, me.household.name), Toast.LENGTH_LONG).show()
            onDone()
        }
    }

    fun done(session: Session, newHousehold: Boolean) {
        container.signIn(session)
        Toast.makeText(context,
            if (newHousehold) resources.getString(R.string.welcome_household_created)
            else resources.getString(R.string.welcome_signed_in, session.me.personName, session.me.household.name),
            Toast.LENGTH_LONG).show()
        onDone()
    }

    fun onTicket(t: Ticket) = when {
        t.deletedHousehold != null -> go(Step.RestoreHousehold(t))
        t.household != null -> go(Step.Who(t.household, ticket = t))
        t.addressTaken -> error = resources.getString(R.string.auth_address_taken)
        else -> go(Step.AskExisting(t))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.welcome_title)) },
                navigationIcon = {
                    IconButton(onClick = ::back) { Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (val s = step) {
                Step.Restoring -> RestoringStep(
                    onFound = { go(Step.Who(it.household, restore = it)) },
                    onNone = { notice -> go(Step.Start); error = notice },
                )
                Step.Start -> StartStep(gate, onJoin = { go(Step.Join) }, onLogin = { go(Step.Login) }, onSkip = ::skip)
                Step.Join -> JoinStep(onPreview = { household, code -> go(Step.Who(household, code = code)) })
                Step.Login -> {
                    Text(stringResource(R.string.welcome_login_desc), style = MaterialTheme.typography.bodyMedium)
                    GoogleButton(::onTicket, foreignHint = true, onError = { error = it })
                    OrDivider()
                    EmailCodeLogin(CodePurposes.LOGIN, ::onTicket)
                }
                is Step.AskExisting -> AskExistingStep(
                    onJoin = { go(Step.Join) },
                    onNew = { go(Step.NewHousehold(s.ticket)) },
                )
                is Step.NewHousehold -> NewHouseholdStep(s.ticket,
                    onDone = { done(it, newHousehold = true) },
                    onExpired = { go(Step.Login); error = resources.getString(R.string.auth_ticket_expired) })
                is Step.RestoreHousehold -> RestoreHouseholdStep(s.ticket,
                    onRestored = { token, me ->
                        if (token == null) container.resumeAfterRestore(me) else container.signIn(Session(token, me))
                        Toast.makeText(context, resources.getString(R.string.restore_household_done, me.household.name),
                            Toast.LENGTH_LONG).show()
                        onDone()
                    },
                    onExpired = { go(Step.Login); error = resources.getString(R.string.auth_ticket_expired) })
                is Step.Who -> WhoStep(s,
                    onDone = { done(it, newHousehold = false) },
                    onExpired = {
                        go(if (s.ticket != null) Step.Login else if (s.restore != null) Step.Start else Step.Join)
                        error = resources.getString(when {
                            s.ticket != null -> R.string.auth_ticket_expired
                            s.restore != null -> R.string.restore_expired
                            else -> R.string.auth_invalid_pairing_code
                        })
                    })
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun StartStep(gate: String?, onJoin: () -> Unit, onLogin: () -> Unit, onSkip: () -> Unit) {
    val container = LocalContext.current.container
    val settings = container.settings.current
    // the account gate (preview mode): why an account is needed now
    val gateText = when (gate) {
        MainActivity.GATE_CAPTURE -> stringResource(R.string.gate_capture)
        MainActivity.GATE_EDIT -> stringResource(R.string.gate_edit)
        MainActivity.GATE_DICTATION -> stringResource(R.string.gate_dictation)
        else -> null
    }
    gateText?.takeIf { !settings.authRejected }?.let {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
            Text(it, color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(12.dp))
        }
    }
    val name = settings.householdName.ifBlank { "?" }
    val paused = settings.authRejected && settings.revokedReason == RevokeReasons.PAUSED
    val notice = when {
        !settings.authRejected -> null
        paused -> stringResource(R.string.welcome_household_paused, name, longDate(settings.restorableUntil).ifBlank { "?" }) +
            "\n" + stringResource(R.string.welcome_paused_owner)
        settings.revokedReason == RevokeReasons.PERSON -> stringResource(R.string.welcome_person_removed, name)
        settings.revokedReason == RevokeReasons.HOUSEHOLD -> stringResource(R.string.welcome_household_deleted, name)
        settings.revokedReason.isNotBlank() -> stringResource(R.string.welcome_device_revoked, name)
        else -> stringResource(R.string.settings_rejected)
    }
    notice?.let {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Text(it + "\n" + stringResource(if (paused) R.string.welcome_paused_other else R.string.welcome_start_again),
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
        }
    }
    // stage has its own accounts: the way back must not depend on a stage login
    if (container.environment == AppEnvironment.STAGE) {
        Text(stringResource(R.string.env_login_stage), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { container.environments.switchTo(AppEnvironment.PROD) }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.env_back_to_prod))
        }
        HorizontalDivider()
    }
    Text(stringResource(R.string.welcome_desc), style = MaterialTheme.typography.bodyLarge)
    Button(onClick = onJoin, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_join)) }
    Text(stringResource(R.string.welcome_join_desc), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(onClick = onLogin, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_login)) }
    Text(stringResource(R.string.welcome_login_hint), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (gateText != null) R.string.gate_later else R.string.welcome_skip))
    }
    Text(stringResource(R.string.login_offline_hint), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The QR scanner or the code typed by hand → `POST /v1/auth/pair/preview` (does not use the code up). */
@Composable
private fun JoinStep(onPreview: (HouseholdPreview, String) -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun preview(value: String) {
        busy = true
        error = null
        scope.launch {
            val r = container.anonymousBackend().previewPairing(value.trim())
            busy = false
            if (r is ApiResult.Ok) onPreview(r.value.household, r.value.code) else error = apiErrorText(context, r)
        }
    }

    Text(stringResource(R.string.welcome_join_how), style = MaterialTheme.typography.bodyMedium)
    Button(
        enabled = !busy,
        onClick = { scanPairingCode(context, onCode = { code = PairingCodes.display(it); preview(it) }, onError = { error = it }) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(R.string.pair_scan)) }
    OrDivider()
    OutlinedTextField(
        value = code, onValueChange = { code = it },
        label = { Text(stringResource(R.string.pair_code)) },
        placeholder = { Text("ABCDE-FGHJK") },
        singleLine = true,
        enabled = !busy,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters,
            keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { preview(code) }, enabled = !busy && code.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(if (busy) R.string.login_working else R.string.next))
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
}

/** The most common mistake: a person logs in with its own account and gets an empty household next to the family's. */
@Composable
private fun AskExistingStep(onJoin: () -> Unit, onNew: () -> Unit) {
    Text(stringResource(R.string.welcome_ask_existing), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.welcome_ask_existing_desc), style = MaterialTheme.typography.bodyMedium)
    Button(onClick = onJoin, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_ask_existing_yes)) }
    OutlinedButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.welcome_ask_existing_no)) }
}

@Composable
private fun NewHouseholdStep(ticket: Ticket, onDone: (Session) -> Unit, onExpired: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val householdName = stringResource(R.string.household_default_name)
    Text(stringResource(R.string.welcome_your_name), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.welcome_new_household_desc), style = MaterialTheme.typography.bodyMedium)
    NameField(name, { name = it }, enabled = !busy)
    Button(
        enabled = !busy && name.isNotBlank(),
        onClick = {
            busy = true
            error = null
            scope.launch {
                // the server's default name is Polish ("Dom"): name the new household in the app's language (D5-4)
                val r = container.anonymousBackend().createSession(SessionRequest(ticket.ticket, deviceName(container),
                    deviceModel(), personName = name.trim(),
                    householdName = householdName, language = AppSettings.deviceLanguage()))
                busy = false
                when {
                    r is ApiResult.Ok -> onDone(r.value)
                    r is ApiResult.Failed && r.error == ApiErrors.INVALID_TICKET -> onExpired()
                    else -> error = apiErrorText(context, r)
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(if (busy) R.string.login_working else R.string.welcome_create_household)) }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
}

/**
 * "Kim jesteś?": the household's persons and "Nowa osoba". After a pairing code the owner is greyed out (a code is
 * not enough to act as the owner); after a login the owner is preselected. A new name that is already in the
 * household asks "To Ty?" first. In a full household the least recently used device is replaced, after asking.
 */
@Composable
private fun WhoStep(step: Step.Who, onDone: (Session) -> Unit, onExpired: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    val household = step.household
    val restore = step.restore
    // a pairing code is not enough to act as the owner; a restore key only for the owner's own old phone
    val ownerLocked = step.code != null || (restore != null && restore.personId != household.ownerPersonId)
    var selected by remember { mutableStateOf(restore?.personId ?: if (ownerLocked) null else household.ownerPersonId) }
    var newName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var duplicate by remember { mutableStateOf<String?>(null) }
    var replace by remember { mutableStateOf<ReplaceCandidate?>(null) }
    val full = household.devices.limit?.let { household.devices.count >= it } == true

    fun submit(replaceDeviceId: String? = null, asNew: Boolean = false) {
        val personId = selected
        val personName = if (personId == null) newName.trim() else null
        if (personId == null && !asNew) {
            household.persons.firstOrNull { it.name.trim().equals(personName, ignoreCase = true) }?.let {
                duplicate = it.personId
                return
            }
        }
        if (replaceDeviceId == null && full && household.devices.replaceCandidate != null) {
            replace = household.devices.replaceCandidate
            return
        }
        busy = true
        error = null
        scope.launch {
            val client = container.anonymousBackend()
            val r = if (restore != null) client.rotate(RotateRequest(restore.restoreTicket, personId = personId,
                deviceName = deviceName(container), deviceModel = deviceModel(), replaceDeviceId = replaceDeviceId))
            else if (step.ticket != null) client.createSession(SessionRequest(step.ticket.ticket, deviceName(container),
                deviceModel(), personId = personId, personName = personName, replaceDeviceId = replaceDeviceId))
            else client.pair(PairRequest(step.code!!, deviceName(container), deviceModel(), personId = personId,
                personName = personName, replaceDeviceId = replaceDeviceId))
            busy = false
            when {
                r is ApiResult.Ok -> onDone(r.value)
                r.replaceCandidate() != null -> replace = r.replaceCandidate()
                r is ApiResult.Failed && (r.error == ApiErrors.INVALID_TICKET || r.error == ApiErrors.INVALID_PAIRING_CODE ||
                    r.error == ApiErrors.INVALID_RESTORE_KEY) -> onExpired()
                else -> error = apiErrorText(context, r)
            }
        }
    }

    Text(stringResource(R.string.who_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.who_household, household.name), style = MaterialTheme.typography.bodyMedium)
    if (restore != null) {
        Text(stringResource(R.string.restore_from, restore.deviceName ?: "?"), style = MaterialTheme.typography.bodyMedium)
    }
    household.persons.forEach { p ->
        val isOwner = p.personId == household.ownerPersonId
        val enabled = !(ownerLocked && isOwner) && !busy
        Row(
            Modifier.fillMaxWidth().selectable(selected = selected == p.personId, enabled = enabled, role = Role.RadioButton,
                onClick = { selected = p.personId }).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected == p.personId, onClick = null, enabled = enabled)
            Column(Modifier.padding(start = 8.dp)) {
                Text(p.name, style = MaterialTheme.typography.bodyLarge,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                if (isOwner) {
                    Text(stringResource(if (ownerLocked) R.string.who_owner_locked else R.string.who_owner),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    // a restore key continues as a person of the household (the server makes no new person for it)
    if (restore == null) {
        Row(
            Modifier.fillMaxWidth().selectable(selected = selected == null, enabled = !busy, role = Role.RadioButton,
                onClick = { selected = null }).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected == null, onClick = null, enabled = !busy)
            Text(stringResource(R.string.who_new_person), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 8.dp))
        }
        if (selected == null) NameField(newName, { newName = it }, enabled = !busy)
    }
    if (full && household.devices.replaceCandidate != null) {
        Text(replaceText(household.devices.limit, household.devices.replaceCandidate), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Button(
        enabled = !busy && (selected != null || newName.isNotBlank()),
        onClick = { submit() },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(stringResource(if (busy) R.string.login_working else R.string.who_continue)) }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }

    duplicate?.let { personId ->
        val lockedOwner = ownerLocked && personId == household.ownerPersonId
        AlertDialog(
            onDismissRequest = { duplicate = null },
            text = {
                val existing = household.persons.firstOrNull { it.personId == personId }?.name ?: newName.trim()
                Text(stringResource(R.string.who_duplicate, existing) +
                    if (lockedOwner) "\n\n" + stringResource(R.string.who_owner_locked) else "")
            },
            confirmButton = {
                if (!lockedOwner) TextButton(onClick = { duplicate = null; selected = personId; submit() }) {
                    Text(stringResource(R.string.who_duplicate_yes))
                }
            },
            dismissButton = {
                TextButton(onClick = { duplicate = null; submit(asNew = true) }) { Text(stringResource(R.string.who_duplicate_no)) }
            },
        )
    }
    replace?.let { candidate ->
        AlertDialog(
            onDismissRequest = { replace = null },
            text = { Text(replaceText(household.devices.limit, candidate) + "\n\n" + stringResource(R.string.who_replace_question)) },
            confirmButton = {
                TextButton(onClick = { replace = null; submit(replaceDeviceId = candidate.deviceId, asNew = true) }) {
                    Text(stringResource(R.string.who_replace_yes))
                }
            },
            dismissButton = { TextButton(onClick = { replace = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * First start on a phone without a login: looks for a restore key the system brought from an old phone (accounts
 * plan §6). Without one nothing reaches the server. A key of the other environment switches to it (restart); one the
 * server knows opens "Kim jesteś?" with the old phone's person. [onNone] gets a notice to show, or null.
 */
@Composable
private fun RestoringStep(onFound: (RestorePreview) -> Unit, onNone: (String?) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    LaunchedEffect(Unit) {
        fun checked() = container.settings.update { it.copy(restoreChecked = true) }
        val local = RestoreKeys.sign(context, RestoreKeys.localRequestJson())
        if (local == null) { checked(); onNone(null); return@LaunchedEffect }
        val owner = RestoreKeys.environmentOf(RestoreKeys.userHandle(local))
        if (owner != null && owner != container.environment) {
            checked()
            container.environments.switchTo(owner)
            return@LaunchedEffect
        }
        val client = container.anonymousBackend()
        val options = when (val o = client.restoreOptions()) {
            is ApiResult.Ok -> o.value.requestJson
            else -> {
                if (o is ApiResult.Failed && isMissingRoute(o)) checked()
                onNone(null)
                return@LaunchedEffect
            }
        }
        val signed = RestoreKeys.sign(context, options)
        if (signed == null) { checked(); onNone(null); return@LaunchedEffect }
        when (val r = client.restore(signed)) {
            is ApiResult.Ok -> onFound(r.value)
            is ApiResult.Failed -> {
                checked()
                if (r.error == ApiErrors.INVALID_RESTORE_KEY) RestoreKeys.clear(context)
                onNone(when (r.error) {
                    ApiErrors.INVALID_RESTORE_KEY -> resources.getString(R.string.restore_refused)
                    else -> apiErrorText(context, r)
                })
            }
            else -> onNone(null)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        Text(stringResource(R.string.restore_checking), style = MaterialTheme.typography.bodyMedium)
    }
}

/** "Dom ma 10 urządzeń. Nowe urządzenie zastąpi „Pixel 7” (Ania), ostatnio używane 3 gru 2026." */
@Composable
private fun replaceText(limit: Int?, c: ReplaceCandidate): String = pluralStringResource(R.plurals.who_replace, limit ?: 0,
    limit ?: 0, c.deviceName ?: "?", c.personName ?: "?", c.lastUsedAt?.let(::formatDate) ?: "?")

@Composable
fun NameField(value: String, onChange: (String) -> Unit, enabled: Boolean = true, label: String = stringResource(R.string.who_name)) {
    OutlinedTextField(
        value = value, onValueChange = { if (it.length <= 50) onChange(it) },
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** This device's name: the stored one (a device that had a login), else the system's. */
private fun deviceName(container: com.gatar.recipedealer.AppContainer) =
    container.settings.current.deviceName.ifBlank { container.defaultDeviceName() }.take(100)

private fun deviceModel(): String = Build.MODEL.take(100)

/**
 * The owner's login opened a deleted household within its restore period (stage 8): restore it with its recipes, or
 * "Zacznij od nowa" (restored without recipes, after a confirmation). A paused device of that household sends its own
 * token and goes on with it (`token` null); another device becomes a new owner device.
 */
@Composable
private fun RestoreHouseholdStep(ticket: Ticket, onRestored: (String?, com.gatar.recipedealer.api.Me) -> Unit, onExpired: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    val deleted = ticket.deletedHousehold ?: return
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmFresh by remember { mutableStateOf(false) }

    fun restore(fresh: Boolean) {
        busy = true
        error = null
        scope.launch {
            val s = container.settings.current
            val client = (if (s.authRejected && s.revokedReason == RevokeReasons.PAUSED) container.backend() else null)
                ?: container.anonymousBackend()
            val r = client.restoreHousehold(HouseholdRestoreRequest(ticket.ticket, freshStart = fresh,
                deviceName = deviceName(container), deviceModel = deviceModel()))
            busy = false
            when {
                r is ApiResult.Ok -> onRestored(r.value.token, r.value.me)
                r is ApiResult.Failed && r.error == ApiErrors.INVALID_TICKET -> onExpired()
                else -> error = apiErrorText(context, r)
            }
        }
    }

    Text(stringResource(R.string.restore_household_title, deleted.name), style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.restore_household_desc, longDate(deleted.restorableUntil), deleted.recipes),
        style = MaterialTheme.typography.bodyMedium)
    Button(onClick = { restore(fresh = false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.restore_household_button))
    }
    OutlinedButton(onClick = { confirmFresh = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.restore_household_fresh))
    }
    Text(stringResource(R.string.restore_household_fresh_desc), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (busy) CircularProgressIndicator(Modifier.size(24.dp))
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    HorizontalDivider()
    Text(stringResource(R.string.restore_household_forever), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)

    if (confirmFresh) {
        AlertDialog(
            onDismissRequest = { confirmFresh = false },
            text = { Text(stringResource(R.string.restore_household_fresh_confirm, deleted.name, deleted.recipes)) },
            confirmButton = {
                TextButton(onClick = { confirmFresh = false; restore(fresh = true) }) {
                    Text(stringResource(R.string.restore_household_fresh), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmFresh = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
