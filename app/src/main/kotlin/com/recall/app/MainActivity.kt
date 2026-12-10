package com.recall.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.recall.app.core.datastore.ThemeMode
import com.recall.app.core.datastore.UserPreferencesRepository
import com.recall.app.core.ui.navigation.RecallBottomBar
import com.recall.app.core.ui.navigation.RecallNavigationRail
import com.recall.app.core.ui.navigation.RecallRoute
import com.recall.app.core.ui.navigation.TopLevelDestination
import com.recall.app.core.ui.theme.RecallTheme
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
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Immutable
data class MainUiState(
    val isLoading: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
)

@HiltViewModel
class MainViewModel @Inject constructor(preferencesRepository: UserPreferencesRepository) : ViewModel() {
    val uiState: StateFlow<MainUiState> = preferencesRepository.preferences
        .map { prefs ->
            MainUiState(
                isLoading = false,
                onboardingCompleted = prefs.onboardingCompleted,
                themeMode = prefs.themeMode,
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MainUiState(),
        )
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val mainViewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { mainViewModel.uiState.value.isLoading }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val state by mainViewModel.uiState.collectAsStateWithLifecycle()
            if (!state.isLoading) {
                val useDarkTheme = when (state.themeMode) {
                    ThemeMode.DARK -> true
                    ThemeMode.LIGHT -> false
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                }
                RecallTheme(darkTheme = useDarkTheme) {
                    RecallNavShell(onboardingCompleted = state.onboardingCompleted)
                }
            }
        }
    }
}

@Composable
private fun RecallNavShell(onboardingCompleted: Boolean) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination

    val topLevelDest = when {
        currentDest?.hasRoute<RecallRoute.Home>() == true -> TopLevelDestination.HOME
        currentDest?.hasRoute<RecallRoute.Search>() == true -> TopLevelDestination.SEARCH
        currentDest?.hasRoute<RecallRoute.Collections>() == true -> TopLevelDestination.COLLECTIONS
        currentDest?.hasRoute<RecallRoute.AskRecall>() == true -> TopLevelDestination.ASK
        else -> null
    }

    val onSelectTab: (TopLevelDestination) -> Unit = { dest ->
        navController.navigate(dest.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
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

@Composable
private fun RecallNavHost(navController: androidx.navigation.NavHostController, startDestination: RecallRoute) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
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
            )
        }
        composable<RecallRoute.Indexing> {
            IndexingScreen(onBack = { navController.popBackStack() })
        }
        composable<RecallRoute.Search> {
            SearchScreen(
                onSubmitQuery = { query ->
                    navController.navigate(RecallRoute.SearchResults(query))
                },
            )
        }
        composable<RecallRoute.SearchResults> { entry ->
            val route: RecallRoute.SearchResults = entry.toRoute()
            SearchResultsScreen(
                initialQuery = route.query,
                onBack = { navController.popBackStack() },
            )
        }
        composable<RecallRoute.LensDetail> { entry ->
            val route: RecallRoute.LensDetail = entry.toRoute()
            ScreenshotDetailLensScreen(
                screenshotId = route.screenshotId,
                onBack = { navController.popBackStack() },
            )
        }
        composable<RecallRoute.Collections> {
            CollectionsScreen(
                onOpenCollection = { id ->
                    navController.navigate(RecallRoute.CollectionDetail(id))
                },
            )
        }
        composable<RecallRoute.CollectionDetail> { entry ->
            val route: RecallRoute.CollectionDetail = entry.toRoute()
            CollectionDetailScreen(
                collectionId = route.collectionId,
                onBack = { navController.popBackStack() },
            )
        }
        composable<RecallRoute.Reminders> {
            RemindersScreen(onBack = { navController.popBackStack() })
        }
        composable<RecallRoute.AskRecall> {
            AskRecallScreen()
        }
        composable<RecallRoute.ConnectedMemories> {
            ConnectedMemoriesScreen(onBack = { navController.popBackStack() })
        }
        composable<RecallRoute.RecallClean> {
            RecallCleanScreen(onBack = { navController.popBackStack() })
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
