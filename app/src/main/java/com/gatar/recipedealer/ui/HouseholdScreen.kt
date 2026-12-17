package com.gatar.recipedealer.ui

import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.gatar.recipedealer.AppContainer
import com.gatar.recipedealer.R
import com.gatar.recipedealer.api.ApiErrors
import com.gatar.recipedealer.api.ApiResult
import com.gatar.recipedealer.api.BackendClient
import com.gatar.recipedealer.api.DeviceChange
import com.gatar.recipedealer.api.HouseholdView
import com.gatar.recipedealer.api.LoginRoles
import com.gatar.recipedealer.api.Me
import com.gatar.recipedealer.api.PairingCode
import com.gatar.recipedealer.api.Person
import com.gatar.recipedealer.api.PersonDevice
import com.gatar.recipedealer.api.Plans
import com.gatar.recipedealer.api.Ticket
import com.gatar.recipedealer.container
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.Duration
import java.time.Instant

/** A destructive action waiting for "OK" in a dialog. */
class Confirm(val text: String, val button: String, val action: suspend (BackendClient) -> ApiResult<*>, val after: () -> Unit = {})

/** A name to change in a dialog (household, person, device). */
class Rename(val title: String, val label: String, val initial: String, val maxLength: Int,
             val save: suspend (BackendClient, String) -> ApiResult<*>)

/** A login the [IdentityDialog] asks for; [onTicket] gets it. */
class IdentityRequest(
    val title: String,
    val text: String,
    val purpose: String,
    val allowGoogle: Boolean,
    /** The owner logs in on another person's phone: e-mail code first, Google with a warning. */
    val foreignDevice: Boolean,
    /** Show the owner's addresses as a hint (owner confirmation). */
    val ownerHint: Boolean,
    val onTicket: (Ticket) -> Unit,
)

/**
 * What the Settings tabs "Moje konto" and "Mój dom" show (online only): the caller (`GET /v1/me`), the household's
 * persons with their devices, and the dialogs of their actions (`docs/api.md` Households). An owner action the server
 * answers with 403 `owner_confirmation_required` asks for the owner's login (`POST
 * /v1/household/owner-confirmation`) and then runs again by itself (plan §7).
 */
@Stable
class AccountState(private val context: Context, private val container: AppContainer, private val scope: CoroutineScope) {
    var me by mutableStateOf<Me?>(null)
    var persons by mutableStateOf<List<Person>>(emptyList())
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var confirm by mutableStateOf<Confirm?>(null)
    var rename by mutableStateOf<Rename?>(null)
    var pairing by mutableStateOf<PairingCode?>(null)
    var identity by mutableStateOf<IdentityRequest?>(null)
    var identityError by mutableStateOf<String?>(null)
    /** A person other than the owner chose "Działam jako właściciel": owner actions show, each needs the owner's login. */
    var actAsOwner by mutableStateOf(false)

    /** Owner actions are offered: the owner, or the owner acting on another person's device. */
    val ownerMode get() = me?.let { it.owner || (actAsOwner && it.household.ownerPersonId != null) } == true

    suspend fun reload() {
        val client = container.backend() ?: run { error = apiErrorText(context, Inbox.NO_BACKEND); return }
        busy = true
        val r = client.me()
        if (r !is ApiResult.Ok) {
            error = apiErrorText(context, r)
            busy = false
            return
        }
        me = r.value
        container.remember(r.value)
        val p = client.persons()
        persons = (p as? ApiResult.Ok)?.value.orEmpty()
        error = apiErrorText(context, p)
        busy = false
    }

    fun run(action: suspend (BackendClient) -> ApiResult<*>, after: () -> Unit = {}) {
        val client = container.backend() ?: return
        busy = true
        error = null
        scope.launch {
            val r = action(client)
            when {
                r is ApiResult.Ok -> {
                    after()
                    if (container.settings.current.needsLogin) { busy = false; return@launch }
                    reload()
                }
                r is ApiResult.Failed && r.error == ApiErrors.OWNER_CONFIRMATION_REQUIRED -> {
                    busy = false
                    askOwner { run(action, after) }
                }
                else -> {
                    error = apiErrorText(context, r)
                    busy = false
                }
            }
        }
    }

    /** The owner's login on this device, then [then] (the action that asked for it). */
    private fun askOwner(then: () -> Unit) {
        val self = me ?: return
        identityError = null
        identity = IdentityRequest(
            title = context.getString(R.string.owner_confirm_title),
            text = context.getString(if (self.owner) R.string.owner_confirm_text else R.string.owner_confirm_text_foreign,
                self.household.ownerName ?: "?"),
            purpose = IdentityPurposes.OWNER,
            allowGoogle = true,
            foreignDevice = !self.owner,
            ownerHint = true,
            onTicket = { t ->
                container.backend()?.let { client ->
                    scope.launch {
                        val r = client.confirmOwner(t.ticket)
                        if (r is ApiResult.Ok) {
                            identity = null
                            then()
                        } else identityError = apiErrorText(context, r)
                    }
                }
            },
        )
    }

    /** A login of someone, then [action] with its ticket (new address, accepting a handover, claiming the household). */
    fun withLogin(title: Int, text: Int, purpose: String, allowGoogle: Boolean = true,
                  action: suspend (BackendClient, Ticket) -> ApiResult<*>) {
        identityError = null
        identity = IdentityRequest(context.getString(title), context.getString(text), purpose, allowGoogle,
            foreignDevice = false, ownerHint = false,
            onTicket = { t -> identity = null; run({ c -> action(c, t) }) })
    }

    /** Result line of the last export ("saved"), and its error; both under the export button. */
    var exportDone by mutableStateOf<String?>(null)
    var exportError by mutableStateOf<String?>(null)

    /**
     * Downloads the household data export into the file the user chose ([uri], system save dialog). A failed export
     * deletes the half-written file; the server counts only a completed one against its limit.
     */
    fun export(uri: Uri) {
        val client = container.backend() ?: return
        busy = true
        exportError = null
        exportDone = null
        scope.launch {
            val r = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { client.exportHousehold(it) }
            }.getOrNull()
            busy = false
            if (r is ApiResult.Ok) {
                exportDone = context.getString(R.string.export_done)
                return@launch
            }
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            exportError = when {
                r == null -> context.getString(R.string.export_file_failed)
                isMissingRoute(r) -> context.getString(R.string.export_not_supported)
                else -> apiErrorText(context, r)
            }
        }
    }

    fun disconnect() {
        confirm = Confirm(context.getString(R.string.account_disconnect_confirm), context.getString(R.string.account_disconnect),
            { it.disconnectDevice() }, after = { container.signOut() })
    }

    fun leave() {
        confirm = Confirm(context.getString(R.string.account_leave_confirm, me?.household?.name.orEmpty()),
            context.getString(R.string.account_leave), { it.leaveHousehold() }, after = { container.signOut(forgetData = true) })
    }
}

@Composable
fun rememberAccountState(): AccountState {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    return remember { AccountState(context, container, scope) }
}

/** "Moje konto": the person's name, this device's name, disconnecting this device, leaving the household. */
@Composable
fun AccountTab(state: AccountState) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val settings = context.container.settings.current
    val self = state.me
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    EditableValue(stringResource(R.string.account_person), self?.personName ?: settings.personName, enabled = self != null && !state.busy) {
        self ?: return@EditableValue
        state.rename = Rename(resources.getString(R.string.account_person_rename), resources.getString(R.string.who_name),
            self.personName, 50) { c, name -> c.renamePerson(self.personId, name) }
    }
    EditableValue(stringResource(R.string.account_device), self?.deviceName ?: settings.deviceName, enabled = self != null && !state.busy) {
        self ?: return@EditableValue
        state.rename = Rename(resources.getString(R.string.account_device_rename), resources.getString(R.string.account_device),
            self.deviceName, 100) { c, name -> c.updateDevice(DeviceChange(deviceName = name)) }
    }
    if (self != null) {
        LabeledValue(stringResource(R.string.account_household), self.household.name +
            if (self.owner) " · " + stringResource(R.string.role_owner) else "")
    } else if (state.busy) {
        Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall)
    }
    HorizontalDivider()
    ExportSection(state, enabled = self != null && !state.busy)
    HorizontalDivider()
    OutlinedButton(enabled = self != null && !state.busy, onClick = state::disconnect) { Text(stringResource(R.string.account_disconnect)) }
    Text(stringResource(R.string.account_disconnect_desc), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (self != null) {
        if (self.owner) {
            Text(stringResource(R.string.account_owner_cannot_leave), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            OutlinedButton(enabled = !state.busy, onClick = state::leave) {
                Text(stringResource(R.string.account_leave), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/**
 * "Eksport danych domu" (terms section 7): any person, the whole household as a ZIP into a file chosen in the system
 * save dialog; once per 30 days per household, another one by e-mail (the 429 text says when and where).
 */
@Composable
private fun ExportSection(state: AccountState, enabled: Boolean) {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let(state::export)
    }
    Text(stringResource(R.string.export_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.export_desc), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton(enabled = enabled, onClick = { save.launch("recipedealer-export-${LocalDate.now()}.zip") }) {
        Text(stringResource(R.string.export_action))
    }
    state.exportDone?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    state.exportError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
}

/**
 * "Mój dom": the household's name (anyone renames it), its owner and the owner's addresses, the plan and its
 * counters, the persons with their devices, "Dodaj urządzenie lub domownika" (anyone), handover and claiming banners,
 * owner actions (each with the owner's confirmation), deleting the household.
 */
@Composable
fun HouseholdTab(state: AccountState) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
    val self = state.me
    if (self == null) {
        if (state.busy) Text(stringResource(R.string.loading), style = MaterialTheme.typography.bodySmall)
        return
    }
    val h = self.household
    val ownerMode = state.ownerMode

    if (self.canClaimOwner) {
        Banner(stringResource(R.string.claim_text)) {
            Button(enabled = !state.busy, onClick = {
                state.withLogin(R.string.claim_title, R.string.claim_login_text, IdentityPurposes.LOGIN) { c, t -> c.claimOwner(t.ticket) }
            }) { Text(stringResource(R.string.claim_action)) }
        }
    }
    h.ownerTransfer?.let { transfer ->
        if (self.transferToMe) {
            Banner(stringResource(R.string.transfer_incoming, h.ownerName ?: "?", transfer.expiresAt?.let(::formatInstant) ?: "?")) {
                Button(enabled = !state.busy, onClick = {
                    state.withLogin(R.string.transfer_accept_title, R.string.transfer_accept_text, IdentityPurposes.LOGIN) { c, t ->
                        c.acceptTransfer(t.ticket)
                    }
                }) { Text(stringResource(R.string.transfer_accept)) }
            }
        } else if (self.owner) {
            Banner(stringResource(R.string.transfer_outgoing, transfer.toName ?: "?", transfer.expiresAt?.let(::formatInstant) ?: "?")) {
                OutlinedButton(enabled = !state.busy, onClick = { state.run({ it.cancelTransfer() }) }) {
                    Text(stringResource(R.string.transfer_cancel))
                }
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(h.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        IconButton(enabled = !state.busy, onClick = {
            state.rename = Rename(resources.getString(R.string.household_rename), resources.getString(R.string.household_name), h.name, 100) { c, name ->
                c.renameHousehold(name)
            }
        }) { Icon(Icons.Default.Edit, stringResource(R.string.household_rename)) }
    }

    OwnerSection(state, self)
    HorizontalDivider()
    Button(enabled = !state.busy, onClick = {
        state.run({ c -> c.createPairingCode().also { r -> if (r is ApiResult.Ok) state.pairing = r.value } })
    }) { Text(stringResource(R.string.pair_add)) }
    Text(stringResource(R.string.pair_add_desc), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    HorizontalDivider()
    Limits(h)

    HorizontalDivider()
    Text(stringResource(R.string.household_members), style = MaterialTheme.typography.titleMedium)
    state.persons.forEach { p -> PersonCard(state, p, self, ownerMode) }

    if (!self.owner && h.ownerPersonId != null) {
        HorizontalDivider()
        TextButton(onClick = { state.actAsOwner = !state.actAsOwner }) {
            Text(stringResource(if (state.actAsOwner) R.string.owner_act_off else R.string.owner_act_on, h.ownerName ?: "?"))
        }
    }

    if (ownerMode && h.householdId != AppSettings.DEFAULT_HOUSEHOLD_ID) {
        HorizontalDivider()
        OutlinedButton(
            enabled = !state.busy,
            onClick = {
                state.confirm = Confirm(resources.getString(R.string.household_delete_confirm, h.name),
                    resources.getString(R.string.household_delete),
                    { it.deleteHousehold() }, after = { container.afterHouseholdDeleted() })
            },
        ) { Text(stringResource(R.string.household_delete), color = MaterialTheme.colorScheme.error) }
    }
}

/** The owner and its logins (visible to everyone); in owner mode: change the primary login, the backup address. */
@Composable
private fun OwnerSection(state: AccountState, self: Me) {
    val context = LocalContext.current
    val h = self.household
    Text(stringResource(R.string.owner_title), style = MaterialTheme.typography.titleMedium)
    if (h.ownerPersonId == null) {
        Text(stringResource(R.string.owner_none), style = MaterialTheme.typography.bodyMedium)
        return
    }
    LabeledValue(stringResource(R.string.owner_person), h.ownerName.orEmpty())
    val primary = h.ownerLogins.firstOrNull { it.role == LoginRoles.PRIMARY }
    val backup = h.ownerLogins.firstOrNull { it.role == LoginRoles.BACKUP }
    LabeledValue(stringResource(R.string.owner_primary), primary?.let { loginLabel(context, it) }.orEmpty())
    if (backup != null || state.ownerMode) LabeledValue(stringResource(R.string.owner_backup), backup?.let { loginLabel(context, it) }.orEmpty())
    if (!state.ownerMode) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(enabled = !state.busy, onClick = {
            state.withLogin(R.string.owner_change_primary, R.string.owner_change_primary_text, IdentityPurposes.NEW_ADDRESS) { c, t ->
                c.addLogin(t.ticket, LoginRoles.PRIMARY)
            }
        }) { Text(stringResource(R.string.owner_change_primary)) }
        OutlinedButton(enabled = !state.busy, onClick = {
            state.withLogin(if (backup == null) R.string.owner_add_backup else R.string.owner_change_backup,
                R.string.owner_backup_text, IdentityPurposes.NEW_ADDRESS, allowGoogle = false) { c, t ->
                c.addLogin(t.ticket, LoginRoles.BACKUP)
            }
        }) { Text(stringResource(if (backup == null) R.string.owner_add_backup else R.string.owner_change_backup)) }
        if (backup != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !state.busy, onClick = { state.run({ it.promoteLogin(backup.loginId) }) }) {
                    Text(stringResource(R.string.owner_promote_backup))
                }
                OutlinedButton(enabled = !state.busy, onClick = { state.run({ it.removeLogin(backup.loginId) }) }) {
                    Text(stringResource(R.string.owner_remove_backup))
                }
            }
        }
        Text(stringResource(R.string.owner_identity_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One person with its devices; the menus offer what the caller may do (the server checks it again). */
@Composable
private fun PersonCard(state: AccountState, person: Person, self: Me, ownerMode: Boolean) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    val isSelf = person.personId == self.personId
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(person.name + if (isSelf) " " + stringResource(R.string.household_self) else "",
                        style = MaterialTheme.typography.titleMedium)
                    if (person.owner) {
                        Text(stringResource(R.string.role_owner), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val items = buildList {
                    if (isSelf || ownerMode) add(R.string.person_rename to {
                        state.rename = Rename(resources.getString(R.string.person_rename), resources.getString(R.string.who_name),
                            person.name, 50) { c, name -> c.renamePerson(person.personId, name) }
                    })
                    if (ownerMode && !person.owner) add(R.string.transfer_propose to {
                        state.confirm = Confirm(resources.getString(R.string.transfer_propose_confirm, person.name),
                            resources.getString(R.string.transfer_propose), { it.proposeTransfer(person.personId) })
                    })
                    if (ownerMode && !person.owner && !isSelf) add(R.string.household_remove to {
                        state.confirm = Confirm(resources.getString(R.string.household_remove_confirm, person.name),
                            resources.getString(R.string.household_remove), { it.removePerson(person.personId) })
                    })
                }
                ActionsMenu(items, enabled = !state.busy)
            }
            if (person.devices.isEmpty()) {
                Text(stringResource(R.string.household_no_devices), style = MaterialTheme.typography.bodyMedium)
            }
            person.devices.forEach { d ->
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.deviceName + if (d.current) " " + stringResource(R.string.household_this_device) else "",
                            style = MaterialTheme.typography.bodyMedium)
                        Text(
                            listOfNotNull(d.deviceModel?.takeIf { it != d.deviceName },
                                d.lastUsedAt?.let { stringResource(R.string.household_last_used, formatInstant(it)) })
                                .joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (unused(d)) {
                            Text(stringResource(R.string.device_unused), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    val mine = isSelf || ownerMode
                    if (mine) {
                        ActionsMenu(listOf(
                            R.string.device_rename to {
                                state.rename = Rename(resources.getString(R.string.device_rename), resources.getString(R.string.account_device),
                                    d.deviceName, 100) { c, name -> c.renameDevice(d.deviceId, name) }
                            },
                            R.string.household_revoke to {
                                state.confirm = Confirm(
                                    if (d.current) resources.getString(R.string.account_disconnect_confirm)
                                    else resources.getString(R.string.household_revoke_confirm, d.deviceName),
                                    resources.getString(R.string.household_revoke),
                                    { it.revokeDevice(d.deviceId) },
                                    // this device's token is dead now: back to the welcome screen, the cache stays
                                    after = { if (d.current) container.signOut() },
                                )
                            },
                        ), enabled = !state.busy)
                    }
                }
            }
        }
    }
}

/** Not used for 90 days: the plan suggests disconnecting it (§6). */
private fun unused(d: PersonDevice): Boolean = !d.current && d.lastUsedAt?.let {
    runCatching { Duration.between(Instant.parse(it), Instant.now()).toDays() >= 90 }.getOrDefault(false)
} == true

@Composable
private fun ActionsMenu(items: List<Pair<Int, () -> Unit>>, enabled: Boolean) {
    if (items.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.household_member_actions))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            items.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { open = false; action() })
            }
        }
    }
}

@Composable
private fun Banner(text: String, action: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.bodyMedium)
            action()
        }
    }
}

@Composable
private fun EditableValue(label: String, value: String, enabled: Boolean, onEdit: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { LabeledValue(label, value) }
        IconButton(onClick = onEdit, enabled = enabled) { Icon(Icons.Default.Edit, label) }
    }
}

/** The dialogs of both tabs: confirmations, renaming, the pairing code, logins. */
@Composable
fun AccountDialogs(state: AccountState) {
    state.confirm?.let { c ->
        AlertDialog(
            onDismissRequest = { state.confirm = null },
            text = { Text(c.text) },
            confirmButton = { TextButton(onClick = { state.confirm = null; state.run(c.action, c.after) }) { Text(c.button) } },
            dismissButton = { TextButton(onClick = { state.confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    state.pairing?.let { code ->
        PairingCodeDialog(code, state.me?.household?.name.orEmpty(), onClose = { state.pairing = null })
    }
    state.rename?.let { r ->
        var name by remember(r) { mutableStateOf(r.initial) }
        val canSave = name.isNotBlank() && name.trim() != r.initial
        fun save() {
            state.rename = null
            state.run({ c -> r.save(c, name.trim()) })
        }
        AlertDialog(
            onDismissRequest = { state.rename = null },
            title = { Text(r.title) },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { if (it.length <= r.maxLength) name = it },
                    label = { Text(r.label) },
                    singleLine = true,
                    // with a large font the keyboard covers the dialog's buttons (D5-6): the keyboard's ✓ saves
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (canSave) save() }),
                )
            },
            confirmButton = {
                TextButton(enabled = canSave, onClick = ::save) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { state.rename = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    state.identity?.let { req ->
        IdentityDialog(
            title = req.title,
            text = req.text,
            purpose = req.purpose,
            onTicket = req.onTicket,
            onDismiss = { state.identity = null },
            allowGoogle = req.allowGoogle,
            foreignDevice = req.foreignDevice,
            ownerLogins = if (req.ownerHint) state.me?.household?.ownerLogins.orEmpty() else emptyList(),
            error = state.identityError,
        )
    }
}

/**
 * The plan and its counters: recipes, AI recipes (free: in the household's whole life, earlier households of the
 * owner's login included; premium: this month), extra AI recipes, readings without a recipe in 24 h, devices, and AI
 * recipes per person (names in the nominative, no gendered forms).
 */
@Composable
private fun Limits(h: HouseholdView) {
    val context = LocalContext.current
    val resources = LocalResources.current
    fun limit(count: Int, max: Int?) =
        if (max == null) resources.getString(R.string.household_unlimited, count.toString())
        else resources.getString(R.string.household_count_of, count, max)
    val limits = h.limits ?: return
    val usage = h.usage ?: return
    LabeledValue(stringResource(R.string.household_plan), when {
        h.plan != Plans.PREMIUM -> stringResource(R.string.plan_free)
        h.premiumUntil != null -> stringResource(R.string.plan_premium_until, formatDate(h.premiumUntil))
        else -> stringResource(R.string.plan_premium)
    })
    LabeledValue(stringResource(R.string.household_recipes), limit(usage.recipes, limits.recipes))
    when {
        limits.aiMonthly != null -> LabeledValue(stringResource(R.string.household_ai_monthly), limit(usage.aiThisMonth, limits.aiMonthly))
        limits.aiTotal != null -> LabeledValue(stringResource(R.string.household_ai_total),
            limit(usage.aiTotal + usage.aiCarried, limits.aiTotal) +
                if (usage.aiCarried > 0) " " + stringResource(R.string.household_ai_carried, usage.aiCarried) else "")
        else -> LabeledValue(stringResource(R.string.household_ai_monthly), limit(usage.aiThisMonth, null))
    }
    if (usage.aiCredits > 0) LabeledValue(stringResource(R.string.household_ai_credits), usage.aiCredits.toString())
    LabeledValue(stringResource(R.string.household_ai_misses), limit(usage.aiMissesToday, limits.aiMissesPerDay))
    Text(stringResource(if (limits.aiMonthly != null) R.string.household_ai_hint_monthly else R.string.household_ai_hint_total),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LabeledValue(stringResource(R.string.household_devices), limit(usage.devices, limits.devices))
    if (usage.aiByPerson.isNotEmpty()) {
        LabeledValue(stringResource(R.string.household_ai_by_user), usage.aiByPerson.joinToString("\n") {
            resources.getString(R.string.household_ai_user, it.name, it.aiThisMonth, it.aiTotal)
        })
    }
}
