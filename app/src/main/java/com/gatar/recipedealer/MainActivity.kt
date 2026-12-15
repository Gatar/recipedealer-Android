package com.gatar.recipedealer

import com.gatar.recipedealer.settings.AppLanguage
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import com.gatar.recipedealer.ui.icons.History
import androidx.compose.material3.IconButton
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.gatar.recipedealer.ui.icons.Restaurant
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import com.gatar.recipedealer.crash.CrashContext
import com.gatar.recipedealer.ui.CrashConsentDialog
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.gatar.recipedealer.ui.CaptureDetailScreen
import com.gatar.recipedealer.ui.SharesScreen
import com.gatar.recipedealer.ui.CompareScreen
import com.gatar.recipedealer.ui.ShareNavigation
import com.gatar.recipedealer.inbox.Inbox
import com.gatar.recipedealer.inbox.Shares
import com.gatar.recipedealer.store.CaptureEntry
import com.gatar.recipedealer.store.CaptureStatus
import com.gatar.recipedealer.ui.DecisionScreen
import com.gatar.recipedealer.ui.ExtractionStatsScreen
import com.gatar.recipedealer.ui.LoginScreen
import com.gatar.recipedealer.ui.ManualEntryScreen
import com.gatar.recipedealer.ui.RecipeDetailScreen
import com.gatar.recipedealer.ui.RecipeEditScreen
import com.gatar.recipedealer.ui.RevisionsScreen
import com.gatar.recipedealer.ui.RecipeListScreen
import com.gatar.recipedealer.ui.SettingsScreen
import com.gatar.recipedealer.ui.TagManagerScreen
import com.gatar.recipedealer.ui.rememberNewRecipePicker
import com.gatar.recipedealer.ui.DictationScreen
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Add
import com.gatar.recipedealer.ui.theme.RecipeDealerTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import com.gatar.recipedealer.settings.AppEnvironment

class MainActivity : ComponentActivity() {
    // Android 11–12: the language chosen in Settings (13+: the system's per-app language)
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLanguage.wrap(newBase))

    /** Route to open (from a notification or a foreground share); consumed by the nav host. */
    private var pendingRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingRoute = target(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            RecipeDealerTheme {
                val nav = rememberNavController()
                LaunchedEffect(pendingRoute) {
                    pendingRoute?.let { route ->
                        nav.navigate(route) { launchSingleTop = true }
                        pendingRoute = null
                    }
                }
                AppNavHost(nav)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        target(intent)?.let { pendingRoute = it }
    }

    private fun target(intent: Intent): String? = when {
        intent.getBooleanExtra(EXTRA_LOGIN, false) -> Routes.login(intent.getStringExtra(EXTRA_GATE))
        intent.getStringExtra(EXTRA_DECISION_ID) != null -> Routes.decision(intent.getStringExtra(EXTRA_DECISION_ID)!!)
        else -> intent.getStringExtra(EXTRA_CAPTURE_ID)?.let { id -> Routes.ofCapture(container.store.get(id), id) }
    }

    companion object {
        private const val EXTRA_CAPTURE_ID = "captureId"
        private const val EXTRA_DECISION_ID = "decisionCaptureId"
        private const val EXTRA_LOGIN = "openLogin"
        private const val EXTRA_GATE = "gate"

        /** Why the account gate opens ([com.gatar.recipedealer.ui.LoginScreen] `gate`, accounts plan §3). */
        const val GATE_CAPTURE = "capture"
        const val GATE_EDIT = "edit"
        const val GATE_DICTATION = "dictation"

        fun openLoginIntent(context: Context, gate: String? = null) = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_LOGIN, true)
            .apply { gate?.let { putExtra(EXTRA_GATE, it) } }
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun openCaptureIntent(context: Context, captureId: String) = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_CAPTURE_ID, captureId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun openDecisionIntent(context: Context, captureId: String) = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_DECISION_ID, captureId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

object Routes {
    const val RECIPES = "recipes"
    const val RECIPE = "recipe/{id}"
    const val EDIT = "recipe/{id}/edit?revision={revision}"
    const val REVISIONS = "recipe/{id}/revisions"
    const val STATS = "recipe/{id}/stats"
    const val LIST = "list"
    const val CAPTURE = "capture/{id}"
    const val DECISION = "decision/{id}"
    const val COMPARE = "compare/{id}/{index}/{recipe}"
    const val SETTINGS = "settings"
    const val MANUAL = "manual"
    const val DICTATE = "dictate"
    const val TAGS = "tags"
    const val LOGIN = "login?gate={gate}"
    /** The welcome screen; [gate]: it opens as the account gate (preview mode), saying why. */
    fun login(gate: String? = null) = "login" + (gate?.let { "?gate=$it" } ?: "")
    fun capture(id: String) = "capture/$id"
    fun decision(id: String) = "decision/$id"
    fun compare(id: String, index: Int, recipeId: String) = "compare/$id/$index/$recipeId"
    fun recipe(id: String) = "recipe/$id"
    fun edit(id: String, revision: String? = null) = "recipe/$id/edit" + (revision?.let { "?revision=$it" } ?: "")
    fun revisions(id: String) = "recipe/$id/revisions"
    fun stats(id: String) = "recipe/$id/stats"

    /** A capture opens what it became: its decision while the server waits, its recipe once applied, else its detail. */
    fun ofCapture(entry: CaptureEntry?, id: String): String {
        val st = entry?.state ?: return capture(id)
        return when {
            st.status == CaptureStatus.SENT && st.backendStatus in Inbox.WAITING -> decision(id)
            st.status == CaptureStatus.SENT && st.backendRecipes.isNotEmpty() -> recipe(st.backendRecipes.first().recipeId)
            else -> capture(id)
        }
    }
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val TABS = listOf(
    Tab(Routes.RECIPES, R.string.list_title, Icons.Default.Restaurant),
    Tab(Routes.LIST, R.string.tab_captures, Icons.Default.Share),
)

@Composable
private fun AppNavHost(nav: NavHostController) {
    val container = LocalContext.current.container
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val inbox by container.inbox.items.collectAsStateWithLifecycle()
    val entries by container.store.entries.collectAsStateWithLifecycle()
    val recipes by container.recipes.recipes.collectAsStateWithLifecycle()
    val waiting = Shares.waiting(inbox, entries, recipes).size
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        container.seedSamples()
        container.inbox.refresh()
        container.recipeSync.sync()
    }
    // this phone's restore key for the signed-in device (a new phone continues without a login, plan §6)
    val activity = LocalContext.current
    LaunchedEffect(settings.signedIn) {
        if (settings.signedIn) container.ensureRestoreKey(activity)
    }
    // a dead token, or no token before "Pomiń": the welcome screen; "Pomiń" / back = preview mode (plan §3)
    LaunchedEffect(settings.showWelcome) {
        if (settings.showWelcome) nav.navigate(Routes.login()) { launchSingleTop = true }
    }
    // preview mode: a capture was delivered and waits for an account
    val gate by container.accountGate.collectAsStateWithLifecycle()
    LaunchedEffect(gate) {
        if (gate) {
            container.accountGate.value = false
            if (!container.settings.current.signedIn) nav.navigate(Routes.login(MainActivity.GATE_CAPTURE)) { launchSingleTop = true }
        }
    }
    // crash reports: the screen for the report's context (route template, no ids) and the consent dialog
    LaunchedEffect(current) {
        CrashContext.screen(route, current?.arguments?.getString("id")?.takeIf { route?.startsWith("recipe/") == true })
    }
    CrashConsentDialog()
    val openNewRecipe = rememberNewRecipePicker(onManual = { nav.navigate(Routes.MANUAL) }, onDictate = { nav.navigate(Routes.DICTATE) })
    Scaffold(
        // stage: a strip on every screen, so nothing real is saved there by mistake (user, 2026-12-01)
        topBar = { if (settings.environment == AppEnvironment.STAGE) StageBanner() },
        bottomBar = {
            if (TABS.any { it.route == route }) {
                NavigationBar {
                    TABS.forEachIndexed { i, tab ->
                        // "Nowy przepis" right after "Przepisy": the middle of two tabs, the same place with three
                        if (i == 1) NewRecipeItem(openNewRecipe)
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = {
                                nav.navigate(tab.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = {
                                // "Czeka na Ciebie" counts on the Udostępnienia tab (it replaced "Do decyzji", user 2026-12-02)
                                if (tab.route == Routes.LIST && waiting > 0) {
                                    BadgedBox(badge = { Badge { Text(waiting.toString()) } }) { Icon(tab.icon, null) }
                                } else Icon(tab.icon, null)
                            },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Routes.RECIPES, modifier = Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable(Routes.RECIPES) {
                RecipeListScreen(
                    onOpen = { nav.navigate(Routes.recipe(it)) },
                    onSettings = { nav.navigate(Routes.SETTINGS) },
                    onNewRecipe = openNewRecipe,
                    onTags = { nav.navigate(Routes.TAGS) },
                    onLogin = { nav.navigate(Routes.login()) },
                )
            }
            composable(Routes.TAGS) { TagManagerScreen(onBack = { nav.popBackStack() }) }
            composable(Routes.RECIPE) { back ->
                val id = back.arguments?.getString("id").orEmpty()
                RecipeDetailScreen(
                    recipeId = id,
                    onBack = { nav.popBackStack() },
                    onOpenRecipe = { nav.navigate(Routes.recipe(it)) { popUpTo(Routes.RECIPE) { inclusive = true } } },
                    onTags = { nav.navigate(Routes.TAGS) },
                    onStats = { nav.navigate(Routes.stats(id)) },
                    actions = { recipe ->
                        if (container.settings.current.hasBackend) {
                            // preview mode: saving needs an account (plan §3), the history lives on the server
                            val signedIn = settings.signedIn && !recipe.bundled
                            if (signedIn) {
                                IconButton(onClick = { nav.navigate(Routes.revisions(id)) }) {
                                    Icon(Icons.Default.History, stringResource(R.string.revisions_title))
                                }
                            }
                            IconButton(onClick = {
                                nav.navigate(if (signedIn) Routes.edit(id) else Routes.login(MainActivity.GATE_EDIT))
                            }) {
                                Icon(Icons.Default.Edit, stringResource(R.string.recipe_edit))
                            }
                        }
                    },
                    onGate = { nav.navigate(Routes.login(MainActivity.GATE_EDIT)) },
                )
            }
            composable(
                Routes.EDIT,
                arguments = listOf(navArgument("revision") { type = NavType.StringType; nullable = true }),
            ) {
                RecipeEditScreen(
                    onClose = { nav.popBackStack() },
                    onDeleted = { nav.popBackStack(Routes.RECIPES, inclusive = false) },
                )
            }
            composable(Routes.STATS) { back ->
                ExtractionStatsScreen(back.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
            }
            composable(Routes.REVISIONS) { back ->
                val id = back.arguments?.getString("id").orEmpty()
                RevisionsScreen(id, onBack = { nav.popBackStack() }, onApply = { rev ->
                    nav.navigate(Routes.edit(id, rev)) { popUpTo(Routes.RECIPE) }
                })
            }
            composable(Routes.LIST) {
                SharesScreen(
                    open = ShareNavigation(
                        share = { nav.navigate(Routes.ofCapture(it, it.id)) },
                        capture = { nav.navigate(Routes.capture(it)) },
                        decision = { nav.navigate(Routes.decision(it)) },
                        recipe = { nav.navigate(Routes.recipe(it)) },
                        editRecipe = { nav.navigate(Routes.edit(it)) },
                        compare = { capture, index, recipe -> nav.navigate(Routes.compare(capture, index, recipe)) },
                        login = { nav.navigate(Routes.login(MainActivity.GATE_CAPTURE)) },
                    ),
                    onSettings = { nav.navigate(Routes.SETTINGS) },
                    onNewRecipe = openNewRecipe,
                )
            }
            composable(Routes.CAPTURE) { back ->
                CaptureDetailScreen(id = back.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() })
            }
            composable(Routes.DECISION) { back ->
                DecisionScreen(
                    captureId = back.arguments?.getString("id").orEmpty(),
                    onBack = { nav.popBackStack() },
                    onOpenRecipe = { nav.navigate(Routes.recipe(it)) },
                    // the capture detail below shows a deleted capture: skip it as well
                    onDiscarded = { if (!nav.popBackStack(Routes.CAPTURE, inclusive = true)) nav.popBackStack() },
                    onCompare = { index, recipe -> nav.navigate(Routes.compare(back.arguments?.getString("id").orEmpty(), index, recipe)) },
                )
            }
            composable(Routes.COMPARE) { back ->
                val args = back.arguments
                CompareScreen(
                    captureId = args?.getString("id").orEmpty(),
                    index = args?.getString("index")?.toIntOrNull() ?: 0,
                    recipeId = args?.getString("recipe").orEmpty(),
                    onBack = { nav.popBackStack() },
                    onReplaced = { id -> nav.navigate(Routes.recipe(id)) { popUpTo(Routes.COMPARE) { inclusive = true } } },
                    onFinished = { nav.popBackStack() },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onTags = { nav.navigate(Routes.TAGS) },
                    onLogin = { nav.navigate(Routes.login()) },
                )
            }
            composable(
                Routes.LOGIN,
                arguments = listOf(navArgument("gate") { type = NavType.StringType; nullable = true }),
            ) { back ->
                LoginScreen(gate = back.arguments?.getString("gate"), onBack = { nav.popBackStack() }, onDone = {
                    if (!nav.popBackStack()) nav.navigate(Routes.RECIPES)
                })
            }
            composable(Routes.DICTATE) {
                DictationScreen(
                    onBack = { nav.popBackStack() },
                    // the editor over the recipe: back from the editor shows the new recipe, then the list
                    onFinished = { id ->
                        nav.navigate(Routes.recipe(id)) { popUpTo(Routes.DICTATE) { inclusive = true } }
                        nav.navigate(Routes.edit(id))
                    },
                    onDecision = { id -> nav.navigate(Routes.decision(id)) { popUpTo(Routes.DICTATE) { inclusive = true } } },
                    onLogin = { nav.navigate(Routes.login(MainActivity.GATE_DICTATION)) },
                )
            }
            composable(Routes.MANUAL) {
                // sent like any capture; the Udostępnienia tab shows where it went
                ManualEntryScreen(onBack = { nav.popBackStack() }, onSaved = { id ->
                    container.send(id)
                    nav.navigate(Routes.LIST) { popUpTo(nav.graph.findStartDestination().id) }
                })
            }
        }
    }
}

/** The bottom bar's "Nowy przepis": opens the source picker, never selected; a filled circle sets it apart from the tabs. */
@Composable
private fun RowScope.NewRecipeItem(onClick: () -> Unit) {
    NavigationBarItem(
        selected = false,
        onClick = onClick,
        icon = {
            Box(
                Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.onPrimary) }
        },
        label = { Text(stringResource(R.string.new_recipe)) },
    )
}

/** Shown on every screen while the app talks to stage; sits under the status bar. */
@Composable
private fun StageBanner() {
    Box(
        Modifier.fillMaxWidth().background(Color(0xFFE65100)).statusBarsPadding().padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(stringResource(R.string.env_banner), color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}
