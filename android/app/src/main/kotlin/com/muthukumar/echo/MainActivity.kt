package com.muthukumar.echo

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.muthukumar.echo.data.settings.ThemeMode
import com.muthukumar.echo.designsystem.EchoTheme
import com.muthukumar.echo.designsystem.Margin
import com.muthukumar.echo.ime.EchoImeService
import com.muthukumar.echo.ui.AppViewModel
import com.muthukumar.echo.ui.CaptureAppsScreen
import com.muthukumar.echo.ui.CaptureViewModel
import com.muthukumar.echo.ui.CapturedScreen
import com.muthukumar.echo.ui.HomeScreen
import com.muthukumar.echo.ui.LearnedWordsScreen
import com.muthukumar.echo.ui.LicensesScreen
import com.muthukumar.echo.ui.SettingsScreen
import com.muthukumar.echo.ui.learn.EntryDetailScreen
import com.muthukumar.echo.ui.learn.HistoryScreen
import com.muthukumar.echo.ui.learn.HomeLearnScreen
import com.muthukumar.echo.ui.learn.InsightsScreen
import com.muthukumar.echo.ui.learn.LearnViewModel
import com.muthukumar.echo.ui.learn.PhrasebookScreen
import com.muthukumar.echo.ui.learn.ReportScreen
import com.muthukumar.echo.ui.learn.ReviewScreen
import com.muthukumar.echo.ui.learn.Tab
import com.muthukumar.echo.ui.learn.TabBar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.navigation.compose.currentBackStackEntryAsState
import dagger.hilt.android.AndroidEntryPoint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.muthukumar.echo.designsystem.Echo
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.navigation.NavBackStackEntry
import com.muthukumar.echo.designsystem.Motion
import com.muthukumar.echo.designsystem.reducedMotion

/** A pushed screen: opaque, and it keeps every touch so the tab bar underneath never gets one. */
@Composable
private fun StackCard(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Echo.colors.bg).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) { content() }
}

/** A tab screen: opaque down to the tab bar, see-through (and touch-through) where the bar sits under it. */
@Composable
private fun TabPage(barHeight: Dp, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().background(Echo.colors.bg)) { content() }
        Spacer(Modifier.height(barHeight))
    }
}

private val TAB_ROUTES = setOf(Tab.HOME.route, Tab.HISTORY.route, Tab.INSIGHTS.route)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val cvm: CaptureViewModel by viewModels()
    private val lvm: LearnViewModel by viewModels()
    private var startScreen: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startScreen = intent?.getStringExtra(EchoImeService.EXTRA_SCREEN)
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val dark = when (settings.theme) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
            val colors = if (settings.materialYou) Margin.dynamic(this, dark) else if (dark) Margin.Dark else Margin.Light
            LaunchedEffect(dark, colors) {
                val bar = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, colors.ink.toArgb())
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            }
            EchoTheme(colors = colors) {
                val nav = rememberNavController()
                LaunchedEffect(Unit) {
                    when (startScreen) {
                        "settings" -> nav.navigate("settings")
                        "review" -> nav.navigate(Tab.REVIEW.route)
                        "report" -> nav.navigate("report")
                    }
                    startScreen = null
                }
                val back by nav.currentBackStackEntryAsState()
                val route = back?.destination?.route
                val tab = Tab.entries.firstOrNull { it.route == route }
                val queue by lvm.queue.collectAsStateWithLifecycle()
                val home by lvm.home.collectAsStateWithLifecycle()
                val user by cvm.user.collectAsStateWithLifecycle()
                val allCards by lvm.cards.collectAsStateWithLifecycle()
                val extras by lvm.extras.collectAsStateWithLifecycle()
                fun go(t: Tab) = nav.navigate(t.route) {
                    popUpTo(Tab.HOME.route) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
                // The tab bar sits underneath the screens and never changes the layout. Tab screens
                // leave a see-through strip over it; every other screen is an opaque card that covers
                // it, so closing one simply reveals the bar instead of growing it back.
                val barHeight = 65.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                Box(Modifier.fillMaxSize().background(colors.bg)) {
                    // Remember the last tab so the bar under a pushed screen still shows where you came from.
                    val lastTab = remember { arrayOf(Tab.HOME) }
                    if (tab != null && tab != Tab.REVIEW) lastTab[0] = tab
                    val barShown = tab != null && tab != Tab.REVIEW
                    Box(Modifier.align(Alignment.BottomCenter).then(if (barShown) Modifier else Modifier.clearAndSetSemantics {})) {
                        TabBar(lastTab[0], queue.size, ::go)
                    }
                    val reduced = reducedMotion()
                    fun tabs(a: NavBackStackEntry, b: NavBackStackEntry) = a.destination.route in TAB_ROUTES && b.destination.route in TAB_ROUTES
                    NavHost(
                        nav, startDestination = Tab.HOME.route, modifier = Modifier.fillMaxSize(),
                        enterTransition = { if (tabs(initialState, targetState)) Motion.tabEnter else Motion.push(reduced) },
                        exitTransition = { if (tabs(initialState, targetState)) Motion.tabExit else Motion.pushExit(reduced) },
                        popEnterTransition = { if (tabs(initialState, targetState)) Motion.tabEnter else Motion.pop(reduced) },
                        popExitTransition = { if (tabs(initialState, targetState)) Motion.tabExit else Motion.popExit(reduced) },
                    ) {
                        composable(Tab.HOME.route) { TabPage(barHeight) {
                            val h = home
                            if (user != null && h != null && (h.corrected > 0 || !allCards.isNullOrEmpty())) {
                                HomeLearnScreen(h, settings.captureActive(System.currentTimeMillis()),
                                    onSettings = { nav.navigate("settings") }, onReview = { go(Tab.REVIEW) }, onHistory = { go(Tab.HISTORY) },
                                    onEntry = { nav.navigate("entry/$it") }, onInsights = { go(Tab.INSIGHTS) },
                                    extras = extras, onPractice = { nav.navigate("practice") }, onReport = { nav.navigate("report") })
                            } else {
                                HomeScreen(vm, cvm, waiting = h?.waiting, onSettings = { nav.navigate("settings") }, onCaptured = { go(Tab.HISTORY) })
                            }
                        } }
                        composable(Tab.REVIEW.route) { StackCard { ReviewScreen(lvm, onClose = { if (!nav.popBackStack()) go(Tab.HOME) }) } }
                        composable(Tab.HISTORY.route) { TabPage(barHeight) { HistoryScreen(lvm, onEntry = { nav.navigate("entry/$it") }, onPhrasebook = { nav.navigate("phrasebook") }) } }
                        composable(Tab.INSIGHTS.route) { TabPage(barHeight) { InsightsScreen(lvm, onReports = { nav.navigate("report") }) } }
                        composable("practice") { StackCard { ReviewScreen(lvm, onClose = { if (!nav.popBackStack()) go(Tab.HOME) }, practice = true) } }
                        composable("report") { StackCard { ReportScreen(lvm, onBack = { nav.popBackStack() }, onPractice = { nav.navigate("practice") }) } }
                        composable("entry/{id}") { b ->
                            StackCard { EntryDetailScreen(lvm, b.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() }, onPhrasebook = { nav.navigate("phrasebook") }) }
                        }
                        composable("phrasebook") { StackCard { PhrasebookScreen(lvm, onBack = { nav.popBackStack() }, onEntry = { nav.navigate("entry/$it") }) } }
                        composable("settings") {
                            StackCard {
                                SettingsScreen(vm, cvm, onBack = { nav.popBackStack() }, onLearnedWords = { nav.navigate("words") }, onLicenses = { nav.navigate("licenses") },
                                    onApps = { nav.navigate("apps") }, onCaptured = { nav.navigate("captured") })
                            }
                        }
                        composable("apps") { StackCard { CaptureAppsScreen(vm, cvm, onBack = { nav.popBackStack() }) } }
                        composable("captured") { StackCard { CapturedScreen(cvm, onBack = { nav.popBackStack() }) } }
                        composable("words") { StackCard { LearnedWordsScreen(vm, onBack = { nav.popBackStack() }) } }
                        composable("licenses") { StackCard { LicensesScreen(onBack = { nav.popBackStack() }) } }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getStringExtra(EchoImeService.EXTRA_SCREEN) in setOf("settings", "review")) recreate()
    }

    override fun onResume() {
        super.onResume()
        vm.refreshKeyboardStatus()
    }
}
