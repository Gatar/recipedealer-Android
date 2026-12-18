package com.gatar.recipedealer.ui

import com.gatar.recipedealer.settings.AppLanguage
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gatar.recipedealer.BuildConfig
import com.gatar.recipedealer.R
import com.gatar.recipedealer.crash.CrashConsent
import com.gatar.recipedealer.crash.CrashReporter
import com.gatar.recipedealer.api.valueOrNull
import com.gatar.recipedealer.container
import com.gatar.recipedealer.settings.AppEnvironment
import com.gatar.recipedealer.settings.AppSettings
import com.gatar.recipedealer.settings.ColorTheme
import com.gatar.recipedealer.upload.HttpCaptureSender
import kotlinx.coroutines.launch

/**
 * Three tabs (user, 2026-11-26): "Ogólne" (connection test, color theme, switches, tag manager), "Moje konto" (the
 * person's and this device's names, disconnecting the device, leaving the household) and "Mój dom" (household, owner,
 * persons and devices, adding a device). Logged out, the account and household tabs only offer the welcome screen.
 * The token itself is not shown.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onTags: () -> Unit, onLogin: () -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val repo = container.settings
    val account by repo.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val state = rememberAccountState()
    // once per login (also after logging in from a tab), when a tab needs it; "Mój dom" every time it opens, so the
    // plan counters are current
    LaunchedEffect(account.token, account.needsLogin, tab) {
        if (account.needsLogin) {
            state.me = null
            state.error = null
        } else if (tab != 0 && (state.me == null || tab == HOUSEHOLD_TAB) && !state.busy) state.reload()
    }
    // back from another app or screen: a handover proposed meanwhile shows without restarting the app (PAIR-1)
    val resumeScope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (tab != 0 && !account.needsLogin && !state.busy && state.me != null) resumeScope.launch { state.reload() }
    }

    AccountDialogs(state)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Default.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                listOf(R.string.settings_tab_general, R.string.settings_tab_account, R.string.settings_tab_household)
                    .forEachIndexed { i, label ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(label), maxLines = 1) })
                    }
            }
            Column(
                Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    tab == 0 -> GeneralTab(onBack, onTags, onLogin)
                    account.needsLogin -> LoggedOut(account.authRejected, onLogin)
                    tab == 1 -> AccountTab(state)
                    else -> HouseholdTab(state)
                }
                // Google Play wants the privacy policy reachable in the app, also without an account (preview mode)
                if (tab == 1) LegalLinks()
            }
        }
    }
}

/** The privacy policy and the terms of service on the website, at the bottom of "Moje konto". */
@Composable
private fun LegalLinks() {
    val uri = LocalUriHandler.current
    HorizontalDivider()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { uri.openUri(legalUrl(PRIVACY_URL)) }) { Text(stringResource(R.string.legal_privacy)) }
        TextButton(onClick = { uri.openUri(legalUrl(TERMS_URL)) }) { Text(stringResource(R.string.legal_terms)) }
    }
}

private const val PRIVACY_URL = "https://recipedealer.com/privacy.html"
private const val TERMS_URL = "https://recipedealer.com/terms.html"

/** The pages are Polish with an English section (`#en`): every language but Polish opens the English one (D5-5). */
private fun legalUrl(url: String) = if (java.util.Locale.getDefault().language == "pl") url else "$url#en"

@Composable
private fun LoggedOut(rejected: Boolean, onLogin: () -> Unit) {
    Text(stringResource(if (rejected) R.string.settings_rejected else R.string.settings_logged_out),
        style = MaterialTheme.typography.bodyMedium)
    Button(onClick = onLogin) { Text(stringResource(R.string.login)) }
}

/**
 * "Ogólne": the server (fixed per release, only the connection test), the color theme, switches, tags and, while the
 * server's switch is on (docs/feedback.md), "Wyślij opinię".
 */
@Composable
private fun GeneralTab(onBack: () -> Unit, onTags: () -> Unit, onLogin: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val repo = context.container.settings
    val initial = remember { repo.current }
    val account by repo.settings.collectAsStateWithLifecycle()
    var background by remember { mutableStateOf(initial.backgroundMode) }
    var translateNew by remember { mutableStateOf(initial.translateNew) }
    val switches = context.container.clientSwitches
    var feedbackOn by remember { mutableStateOf(switches.feedbackCached) }
    var feedbackOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { feedbackOn = switches.feedback() }

    fun save() {
        repo.update {
            it.copy(backgroundMode = background, translateNew = translateNew)
        }
        Toast.makeText(context, R.string.settings_saved, Toast.LENGTH_SHORT).show()
    }

    ServerSection(account)
    HorizontalDivider()
    // "Wygląd": applied at once (not with "Zapisz"), so the choice can be seen right away
    Text(stringResource(R.string.settings_look), style = MaterialTheme.typography.titleMedium)
    ColorThemeSelect(account.colorTheme) { theme -> repo.update { it.copy(colorTheme = theme) } }
    LanguageSelect()
    SwitchRow(stringResource(R.string.detail_themed), stringResource(R.string.detail_themed_desc), account.detailThemed) { on ->
        repo.update { it.copy(detailThemed = on) }
    }
    HorizontalDivider()
    SwitchRow(stringResource(R.string.settings_background), stringResource(R.string.settings_background_desc), background) { background = it }
    SwitchRow(stringResource(R.string.settings_translate, AppSettings.deviceLanguageName()),
        stringResource(R.string.settings_translate_desc), translateNew) { translateNew = it }
    // applied at once, like the look: the consent itself (docs/crash-reporting.md §1)
    val crashConsent by CrashReporter.consent.state.collectAsStateWithLifecycle()
    SwitchRow(stringResource(R.string.settings_crash_reports), stringResource(R.string.settings_crash_reports_desc),
        crashConsent == CrashConsent.State.ALWAYS) { on ->
        CrashReporter.setConsent(context.applicationContext, if (on) CrashConsent.State.ALWAYS else CrashConsent.State.NEVER)
    }
    if (account.needsLogin) {
        // preview mode (plan §3): the way to an account, no popups
        Text(stringResource(R.string.preview_banner), style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onLogin) { Text(stringResource(R.string.login)) }
        HorizontalDivider()
    }
    if (repo.current.hasBackend && account.signedIn) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onTags).padding(vertical = 4.dp)) {
            Text(stringResource(R.string.tag_manager), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.tag_manager_desc), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (feedbackOn && repo.current.hasBackend && account.signedIn && !account.needsLogin) {
        Column(Modifier.fillMaxWidth().clickable { feedbackOpen = true }.padding(vertical = 4.dp)) {
            Text(stringResource(R.string.feedback_menu), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.feedback_settings_desc), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (feedbackOpen) FeedbackDialog(FeedbackOrigin.SETTINGS, onDismiss = { feedbackOpen = false })
    Button(onClick = { save(); onBack() }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_save))
    }
}

/**
 * "Serwer", folded by default (user, 2026-12-15: it should not scare anyone): the connection test for everyone; for
 * the users the production server allows (`environmentSwitch` of `GET /v1/me`, refreshed here; the default household)
 * and always on stage also production / stage (user, 2026-12-01; choosing restarts the app in the other environment)
 * and test crashes of every kind for the crash reports (docs/crash-reporting.md; none touches the server).
 */
@Composable
private fun ServerSection(account: AppSettings) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val container = context.container
    val environments = container.environments
    var expanded by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(environments.switchAllowed) }
    var health by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(account.token, account.needsLogin) {
        if (environments.current == AppEnvironment.PROD && !account.needsLogin) {
            container.backend()?.me()?.valueOrNull()?.let {
                environments.switchAllowed = it.environmentSwitch
                allowed = environments.switchAllowed
            }
        }
    }
    Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.settings_backend), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f))
        Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = null)
    }
    if (!expanded) return
    // fixed per release (user, 2026-11-25); its address is not shown (user, 2026-11-26)
    OutlinedButton(
        onClick = {
            health = resources.getString(R.string.health_testing)
            scope.launch {
                health = when (val h = HttpCaptureSender(container.settings.current.baseUrl, container.settings.current.token).health()) {
                    HttpCaptureSender.Health.Ok -> resources.getString(R.string.health_ok)
                    HttpCaptureSender.Health.Unauthorized -> resources.getString(R.string.health_unauthorized)
                    is HttpCaptureSender.Health.Failed -> resources.getString(R.string.health_failed, h.reason)
                }
            }
        },
    ) { Text(stringResource(R.string.settings_test)) }
    health?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    if (!allowed) return
    EnvironmentSwitch()
    if (environments.productionAllowed) CrashTests()
}

/** Every kind of crash the reports know, for testing them in any build (debug builds report only on stage). */
@Composable
private fun CrashTests() {
    Text(stringResource(R.string.crash_tests), style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.crash_tests_desc), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    val tests = listOf(
        R.string.crash_test_main to CrashReporter.Debug::crash,
        R.string.crash_test_background to CrashReporter.Debug::crashInBackground,
        R.string.crash_test_anr to CrashReporter.Debug::hang,
        R.string.crash_test_native to CrashReporter.Debug::nativeCrash,
        R.string.crash_test_oom to CrashReporter.Debug::outOfMemory,
    )
    tests.forEach { (label, action) ->
        OutlinedButton(onClick = { action() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(label)) }
    }
}

/** Production / stage; part of "Serwer", no heading of its own. */
@Composable
private fun EnvironmentSwitch() {
    val environments = LocalContext.current.container.environments
    var confirm by remember { mutableStateOf<AppEnvironment?>(null) }
    confirm?.let { target ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            text = { Text(stringResource(if (target == AppEnvironment.STAGE) R.string.env_confirm_stage else R.string.env_confirm_prod)) },
            confirmButton = {
                TextButton(onClick = { environments.switchTo(target) }) { Text(stringResource(R.string.env_switch)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    Text(stringResource(R.string.env_desc), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        AppEnvironment.entries.forEachIndexed { i, env ->
            SegmentedButton(
                selected = environments.current == env,
                onClick = { if (env != environments.current) confirm = env },
                shape = SegmentedButtonDefaults.itemShape(i, AppEnvironment.entries.size),
            ) { Text(stringResource(env.label)) }
        }
    }
}

val AppEnvironment.label get() = when (this) {
    AppEnvironment.PROD -> R.string.env_prod
    AppEnvironment.STAGE -> R.string.env_stage
}

@Composable
fun LabeledValue(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.ifBlank { "–" }, style = MaterialTheme.typography.bodyLarge)
    }
}

private val ColorTheme.label get() = when (this) {
    // Android 11 has no wallpaper colors (Theme.kt)
    ColorTheme.SYSTEM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) R.string.theme_system else R.string.theme_system_plain
    ColorTheme.LIGHT -> R.string.theme_light
    ColorTheme.DARK -> R.string.theme_dark
    ColorTheme.KITCHEN -> R.string.theme_kitchen
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorThemeSelect(current: ColorTheme, onSelect: (ColorTheme) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = stringResource(current.label),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.settings_theme)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ColorTheme.entries.forEach { theme ->
                DropdownMenuItem(
                    text = { Text(stringResource(theme.label)) },
                    onClick = { expanded = false; onSelect(theme) },
                )
            }
        }
    }
}

/** The app's language: the device's, or one of [AppLanguage.TAGS] in its own name (for users and for tests). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguageSelect() {
    val context = LocalContext.current
    val activity = context.findActivity()
    val selected = remember { AppLanguage.selected(context) }
    val names = remember { AppLanguage.TAGS.associateWith(AppLanguage::displayName) }
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.let { names[it] ?: AppLanguage.displayName(it) } ?: stringResource(R.string.language_system),
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.settings_language)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            (listOf<String?>(null) + names.entries.sortedBy { it.value.lowercase() }.map { it.key }).forEach { tag ->
                DropdownMenuItem(
                    text = { Text(tag?.let { names.getValue(it) } ?: stringResource(R.string.language_system)) },
                    onClick = {
                        expanded = false
                        if (tag != selected && activity != null) AppLanguage.select(activity, tag)
                    },
                )
            }
        }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // the whole row is the switch: TalkBack reads the title with it (D2-7), and a tap on the text toggles too
    Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Index of "Mój dom" among the Settings tabs. */
private const val HOUSEHOLD_TAB = 2
