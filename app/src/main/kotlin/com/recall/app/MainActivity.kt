package com.recall.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.media.ImportedSource
import com.recall.app.core.media.MediaIngestionCoordinator
import com.recall.app.core.model.MediaAutoSyncManager
import com.recall.app.core.model.ScreenshotSourceType
import com.recall.app.core.model.SmartCategory
import com.recall.app.core.security.AppLockManager
import com.recall.app.core.security.BiometricAuthHelper
import com.recall.app.core.ui.navigation.RecallBottomBar
import com.recall.app.core.ui.navigation.RecallNavigationRail
import com.recall.app.core.ui.navigation.RecallRoute
import com.recall.app.core.ui.navigation.TopLevelDestination
import com.recall.app.core.ui.theme.RecallTheme
import com.recall.app.core.ui.theme.RecallThemeTokens
import com.recall.app.feature.ask.AskRecallScreen
import com.recall.app.feature.clean.RecallCleanScreen
import com.recall.app.feature.collections.CollectionDetailScreen
import com.recall.app.feature.collections.CollectionsScreen
import com.recall.app.feature.home.HomeScreen
import com.recall.app.feature.ingestion.IndexingScreen
import com.recall.app.feature.lens.ScreenshotDetailLensScreen
import com.recall.app.feature.memories.ConnectedMemoriesScreen
import com.recall.app.feature.onboarding.OnboardingScreen
import com.recall.app.feature.onboarding.PermissionPrivacyScreen
import com.recall.app.feature.reminders.RemindersScreen
import com.recall.app.feature.search.SearchResultsScreen
import com.recall.app.feature.search.SearchScreen
import com.recall.app.feature.settings.HelpAboutLicensesScreen
import com.recall.app.feature.settings.PrivacySecurityScreen
import com.recall.app.feature.settings.SettingsScreen
import com.recall.app.widget.RecallSearchWidgetProvider
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class MainUiState(
    val isLoading: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val biometricLockEnabled: Boolean = false,
    val lockTimeoutSeconds: Int = 0,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    preferencesRepository: UserPreferencesRepository,
    private val ingestionCoordinator: MediaIngestionCoordinator,
    private val mediaAutoSyncManager: MediaAutoSyncManager,
    val appLockManager: AppLockManager,
) : ViewModel() {
    val uiState: StateFlow<MainUiState> = preferencesRepository.preferences
        .map { prefs ->
            appLockManager.syncColdStartLock(prefs.biometricLockEnabled)
            MainUiState(
                isLoading = false,
                onboardingCompleted = prefs.onboardingCompleted,
                themeMode = prefs.themeMode,
                biometricLockEnabled = prefs.biometricLockEnabled,
                lockTimeoutSeconds = prefs.lockTimeoutSeconds,
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MainUiState(),
        )

    private val _openIndexingTrigger = MutableStateFlow(0)
    val openIndexingTrigger: StateFlow<Int> = _openIndexingTrigger.asStateFlow()

    private val _widgetDestinationTrigger = MutableStateFlow<String?>(null)
    val widgetDestinationTrigger: StateFlow<String?> = _widgetDestinationTrigger.asStateFlow()

    fun onWidgetDestinationRequested(destination: String?) {
        if (!destination.isNullOrBlank()) {
            _widgetDestinationTrigger.value = destination
        }
    }

    fun consumeWidgetDestination() {
        _widgetDestinationTrigger.value = null
    }

    fun ingestSharedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val sources = uris.map { uri ->
                ImportedSource(uri.toString(), ScreenshotSourceType.SHARE_INTENT)
            }
            ingestionCoordinator.enqueueImport(sources)
            _openIndexingTrigger.value += 1
        }
    }

    fun syncNewMediaOnForeground() {
        viewModelScope.launch {
            mediaAutoSyncManager.ensureAutoSyncScheduled()
            mediaAutoSyncManager.syncNow()
        }
    }
}

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val mainViewModel: MainViewModel by viewModels()

    private val processLockObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            val state = mainViewModel.uiState.value
            mainViewModel.appLockManager.onAppForegrounded(
                biometricEnabled = state.biometricLockEnabled,
                timeoutSeconds = state.lockTimeoutSeconds,
            )
            mainViewModel.syncNewMediaOnForeground()
        }

        override fun onStop(owner: LifecycleOwner) {
            val state = mainViewModel.uiState.value
            mainViewModel.appLockManager.onAppBackgrounded(
                biometricEnabled = state.biometricLockEnabled,
                timeoutSeconds = state.lockTimeoutSeconds,
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { mainViewModel.uiState.value.isLoading }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ProcessLifecycleOwner.get().lifecycle.addObserver(processLockObserver)

        handleShareIntent(intent)
        handleWidgetIntent(intent)

        setContent {
            val state by mainViewModel.uiState.collectAsStateWithLifecycle()
            val isLocked by mainViewModel.appLockManager.isLocked.collectAsStateWithLifecycle()
            val openIndexingTrigger by mainViewModel.openIndexingTrigger.collectAsStateWithLifecycle()
            val widgetDestTrigger by mainViewModel.widgetDestinationTrigger.collectAsStateWithLifecycle()
            var authError by remember { mutableStateOf<String?>(null) }
            var sensitiveScreenVisible by remember { mutableStateOf(false) }

            LaunchedEffect(isLocked, state.biometricLockEnabled, sensitiveScreenVisible) {
                val shouldSecureWindow = isLocked || state.biometricLockEnabled || sensitiveScreenVisible
                if (shouldSecureWindow) {
                    window.setFlags(
                        WindowManager.LayoutParams.FLAG_SECURE,
                        WindowManager.LayoutParams.FLAG_SECURE,
                    )
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            if (!state.isLoading) {
                val useDarkTheme = when (state.themeMode) {
                    ThemeMode.DARK -> true
                    ThemeMode.LIGHT -> false
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                }
                RecallTheme(darkTheme = useDarkTheme) {
                    if (isLocked) {
                        LaunchedEffect(isLocked) {
                            launchBiometricUnlock { err -> authError = err }
                        }
                        BiometricLockOverlay(
                            errorMessage = authError,
                            onRequestUnlock = {
                                authError = null
                                launchBiometricUnlock { err -> authError = err }
                            },
                        )
                    } else {
                        RecallNavShell(
                            onboardingCompleted = state.onboardingCompleted,
                            openIndexingTrigger = openIndexingTrigger,
                            widgetDestTrigger = widgetDestTrigger,
                            onWidgetDestinationConsumed = mainViewModel::consumeWidgetDestination,
                            onSensitiveVisibilityChange = { sensitive -> sensitiveScreenVisible = sensitive },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processLockObserver)
        super.onDestroy()
    }

    private fun launchBiometricUnlock(onError: (String) -> Unit) {
        BiometricAuthHelper.authenticate(
            activity = this,
            title = "Unlock Recall",
            subtitle = "Verify your identity to access your private visual memory",
            onSuccess = { mainViewModel.appLockManager.unlockSucceeded() },
            onError = onError,
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
        handleWidgetIntent(intent)
    }

    private fun handleWidgetIntent(intent: Intent?) {
        val dest = intent?.getStringExtra(RecallSearchWidgetProvider.EXTRA_WIDGET_DESTINATION)
        if (!dest.isNullOrBlank()) {
            mainViewModel.onWidgetDestinationRequested(dest)
            intent.removeExtra(RecallSearchWidgetProvider.EXTRA_WIDGET_DESTINATION)
        }
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let { listOf(it) }
                    ?: emptyList()
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: emptyList()
            }
            else -> emptyList()
        }
        if (uris.isNotEmpty()) {
            mainViewModel.ingestSharedUris(uris)
        }
    }
}

@Composable
private fun RecallNavShell(
    onboardingCompleted: Boolean,
    openIndexingTrigger: Int,
    widgetDestTrigger: String?,
    onWidgetDestinationConsumed: () -> Unit,
    onSensitiveVisibilityChange: (Boolean) -> Unit,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    LaunchedEffect(backStackEntry) {
        val sensitiveCollectionOpen = currentDest?.hasRoute<RecallRoute.CollectionDetail>() == true &&
            backStackEntry?.toRoute<RecallRoute.CollectionDetail>()?.collectionId ==
            SmartCategory.SENSITIVE_INFO.collectionId
        val privacyOpen = currentDest?.hasRoute<RecallRoute.PrivacySecurity>() == true
        onSensitiveVisibilityChange(sensitiveCollectionOpen || privacyOpen)
    }

    LaunchedEffect(openIndexingTrigger) {
        if (openIndexingTrigger > 0) {
            navController.navigate(RecallRoute.Indexing) { launchSingleTop = true }
        }
    }

    LaunchedEffect(widgetDestTrigger, onboardingCompleted) {
        handleWidgetNavigation(
            onboardingCompleted = onboardingCompleted,
            widgetDestTrigger = widgetDestTrigger,
            navController = navController,
            onConsumed = onWidgetDestinationConsumed,
        )
    }

    val topLevelDest = when {
        currentDest?.hasRoute<RecallRoute.Home>() == true -> TopLevelDestination.HOME
        currentDest?.hasRoute<RecallRoute.Search>() == true -> TopLevelDestination.SEARCH
        currentDest?.hasRoute<RecallRoute.Collections>() == true -> TopLevelDestination.COLLECTIONS
        currentDest?.hasRoute<RecallRoute.AskRecall>() == true -> TopLevelDestination.ASK
        else -> null
    }

    val onSelectTab: (TopLevelDestination) -> Unit = { dest ->
        navigateTopLevelTab(navController, dest)
    }

    val startDestination: RecallRoute = if (onboardingCompleted) {
        RecallRoute.Home
    } else {
        RecallRoute.Onboarding
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            bottomBar = {
                if (!useRail && topLevelDest != null) {
                    RecallBottomBar(
                        currentDestination = topLevelDest,
                        onSelect = onSelectTab,
                    )
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail && topLevelDest != null) {
                    RecallNavigationRail(
                        currentDestination = topLevelDest,
                        onSelect = onSelectTab,
                    )
                }
                Box(modifier = Modifier.weight(1f)) {
                    RecallNavHost(
                        navController = navController,
                        startDestination = startDestination,
                    )
                }
            }
        }
    }
}

private fun navigateTopLevelTab(navController: androidx.navigation.NavHostController, dest: TopLevelDestination) {
    if (dest == TopLevelDestination.HOME) {
        val popped = navController.popBackStack<RecallRoute.Home>(inclusive = false)
        if (!popped) {
            navController.navigate(RecallRoute.Home) {
                popUpTo(0) { inclusive = true }
                launchSingleTop = true
            }
        }
    } else {
        navController.navigate(dest.route) {
            popUpTo<RecallRoute.Home> { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
}

@Composable
private fun RecallNavHost(navController: androidx.navigation.NavHostController, startDestination: RecallRoute) {
    val reducedMotion = RecallThemeTokens.isReducedMotion
    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = {
            if (reducedMotion) {
                EnterTransition.None
            } else {
                fadeIn(tween(220)) + scaleIn(initialScale = 0.97f, animationSpec = tween(220))
            }
        },
        exitTransition = {
            if (reducedMotion) ExitTransition.None else fadeOut(tween(160))
        },
        popEnterTransition = {
            if (reducedMotion) EnterTransition.None else fadeIn(tween(200))
        },
        popExitTransition = {
            if (reducedMotion) ExitTransition.None else fadeOut(tween(150))
        },
    ) {
        composable<RecallRoute.Onboarding> {
            OnboardingScreen(
                onContinueToPermissions = { navController.navigate(RecallRoute.PermissionPrivacy) },
                onSkip = { navController.navigate(RecallRoute.PermissionPrivacy) },
            )
        }
        composable<RecallRoute.PermissionPrivacy> {
            PermissionPrivacyScreen(
                onBack = { navController.popBackStack() },
                onCompleted = {
                    navController.navigate(RecallRoute.Home) {
                        popUpTo(RecallRoute.Onboarding) { inclusive = true }
                    }
                },
            )
        }
        composable<RecallRoute.Home> {
            HomeScreen(
                onOpenSearch = { navController.navigate(RecallRoute.Search) },
                onOpenIndexing = { navController.navigate(RecallRoute.Indexing) },
                onOpenReminders = { navController.navigate(RecallRoute.Reminders) },
                onOpenMemories = { navController.navigate(RecallRoute.ConnectedMemories) },
                onOpenClean = { navController.navigate(RecallRoute.RecallClean) },
                onOpenSettings = { navController.navigate(RecallRoute.Settings) },
                onOpenScreenshot = { id -> navController.navigate(RecallRoute.LensDetail(id)) },
                onOpenAsk = { navigateTopLevelTab(navController, TopLevelDestination.ASK) },
                onOpenCollection = { id -> navController.navigate(RecallRoute.CollectionDetail(id)) },
            )
        }
        composable<RecallRoute.Indexing> {
            IndexingScreen(onBack = { navController.popBackStack() })
        }
        composable<RecallRoute.Search> {
            SearchScreen(
                onSubmitQuery = { query, preferContentDate ->
                    navController.navigate(RecallRoute.SearchResults(query, preferContentDate))
                },
            )
        }
        composable<RecallRoute.SearchResults> { entry ->
            val route: RecallRoute.SearchResults = entry.toRoute()
            SearchResultsScreen(
                initialQuery = route.query,
                initialPreferContentDate = route.preferContentDate,
                onBack = { navController.popBackStack() },
                onOpenScreenshot = { id -> navController.navigate(RecallRoute.LensDetail(id)) },
                onOpenIndexing = { navController.navigate(RecallRoute.Indexing) },
            )
        }
        composable<RecallRoute.LensDetail> { entry ->
            val route: RecallRoute.LensDetail = entry.toRoute()
            ScreenshotDetailLensScreen(
                screenshotId = route.screenshotId,
                focusBlockId = route.focusBlockId,
                onBack = { navController.popBackStack() },
                onOpenScreenshot = { id -> navController.navigate(RecallRoute.LensDetail(id)) },
            )
        }
        composable<RecallRoute.Collections> {
            CollectionsScreen(
                onOpenCollection = { id -> navController.navigate(RecallRoute.CollectionDetail(id)) },
            )
        }
        composable<RecallRoute.CollectionDetail> { entry ->
            val route: RecallRoute.CollectionDetail = entry.toRoute()
            CollectionDetailScreen(
                collectionId = route.collectionId,
                onBack = { navController.popBackStack() },
                onOpenScreenshot = { id -> navController.navigate(RecallRoute.LensDetail(id)) },
            )
        }
        composable<RecallRoute.Reminders> {
            RemindersScreen(
                onBack = { navController.popBackStack() },
                onOpenScreenshot = { id -> navController.navigate(RecallRoute.LensDetail(id)) },
            )
        }
        composable<RecallRoute.AskRecall> {
            AskRecallScreen(
                onOpenScreenshot = { id, blockId ->
                    navController.navigate(RecallRoute.LensDetail(screenshotId = id, focusBlockId = blockId))
                },
            )
        }
        composable<RecallRoute.ConnectedMemories> {
            ConnectedMemoriesScreen(
                onBack = { navController.popBackStack() },
                onOpenScreenshot = { id -> navController.navigate(RecallRoute.LensDetail(id)) },
            )
        }
        composable<RecallRoute.RecallClean> {
            RecallCleanScreen(
                onBack = { navController.popBackStack() },
                onOpenScreenshot = { id -> navController.navigate(RecallRoute.LensDetail(id)) },
            )
        }
        composable<RecallRoute.Settings> {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenPrivacySecurity = { navController.navigate(RecallRoute.PrivacySecurity) },
                onOpenHelpAbout = { navController.navigate(RecallRoute.HelpAboutLicenses) },
            )
        }
        composable<RecallRoute.PrivacySecurity> {
            PrivacySecurityScreen(onBack = { navController.popBackStack() })
        }
        composable<RecallRoute.HelpAboutLicenses> {
            HelpAboutLicensesScreen(onBack = { navController.popBackStack() })
        }
    }
}

private fun handleWidgetNavigation(
    onboardingCompleted: Boolean,
    widgetDestTrigger: String?,
    navController: androidx.navigation.NavHostController,
    onConsumed: () -> Unit,
) {
    if (!onboardingCompleted || widgetDestTrigger.isNullOrBlank()) return
    when (widgetDestTrigger) {
        RecallSearchWidgetProvider.DEST_SEARCH -> navigateTopLevelTab(navController, TopLevelDestination.SEARCH)
        RecallSearchWidgetProvider.DEST_ASK -> navigateTopLevelTab(navController, TopLevelDestination.ASK)
    }
    onConsumed()
}
