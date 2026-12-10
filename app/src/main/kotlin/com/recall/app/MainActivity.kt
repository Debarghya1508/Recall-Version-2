package com.recall.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.recall.app.core.ui.navigation.RecallRoute
import com.recall.app.core.ui.theme.RecallTheme
import com.recall.app.feature.home.HomeScreen
import com.recall.app.feature.onboarding.OnboardingScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            RecallTheme(darkTheme = true) {
                RecallNavShell()
            }
        }
    }
}

@Composable
private fun RecallNavShell() {
    val navController = rememberNavController()
    Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = RecallRoute.Onboarding,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable<RecallRoute.Onboarding> {
                OnboardingScreen(
                    onContinue = {
                        navController.navigate(RecallRoute.Home) {
                            popUpTo(RecallRoute.Onboarding) { inclusive = true }
                        }
                    },
                )
            }
            composable<RecallRoute.Home> {
                HomeScreen()
            }
        }
    }
}
