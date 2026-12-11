package com.kisisel.maruzkalma.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.kisisel.maruzkalma.AppContainer
import com.kisisel.maruzkalma.ui.home.HomeScreen
import com.kisisel.maruzkalma.ui.home.HomeViewModel
import com.kisisel.maruzkalma.ui.performance.PerformanceScreen
import com.kisisel.maruzkalma.ui.performance.PerformanceViewModel
import com.kisisel.maruzkalma.ui.settings.SettingsScreen
import com.kisisel.maruzkalma.ui.settings.SettingsViewModel
import kotlinx.coroutines.flow.SharedFlow

private object Routes {
    const val HOME = "home"
    const val PERFORMANCE = "performance"
    const val SETTINGS = "settings"
}

@Composable
fun AppNavGraph(
    container: AppContainer,
    homeViewModel: HomeViewModel,
    userLeaveEvents: SharedFlow<Unit>
) {
    val navController = rememberNavController()
    val backgroundColor = MaterialTheme.colorScheme.background

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = backgroundColor
    ) {
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundColor),
            enterTransition = { fadeIn(animationSpec = tween(220)) },
            exitTransition = { fadeOut(animationSpec = tween(180)) },
            popEnterTransition = { fadeIn(animationSpec = tween(220)) },
            popExitTransition = { fadeOut(animationSpec = tween(180)) }
        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    viewModel = homeViewModel,
                    userLeaveEvents = userLeaveEvents,
                    onNavigateToPerformance = {
                        navController.navigate(Routes.PERFORMANCE)
                    },
                    onNavigateToSettings = {
                        navController.navigate(Routes.SETTINGS)
                    }
                )
            }

            composable(Routes.PERFORMANCE) {
                val performanceViewModel: PerformanceViewModel = viewModel(
                    factory = PerformanceViewModelFactory(container)
                )
                PerformanceScreen(
                    viewModel = performanceViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }

            composable(Routes.SETTINGS) {
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = SettingsViewModelFactory(container)
                )
                SettingsScreen(
                    viewModel = settingsViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }
        }
    }
}

class HomeViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return HomeViewModel(
            repository = container.exposureRepository,
            preferencesRepository = container.preferencesRepository,
            syncManager = container.syncManager,
            socialRepository = container.socialRepository,
            updateChecker = container.updateChecker
        ) as T
    }
}

private class PerformanceViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return PerformanceViewModel(
            repository = container.exposureRepository,
            preferencesRepository = container.preferencesRepository
        ) as T
    }
}

private class SettingsViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return SettingsViewModel(
            repository = container.exposureRepository,
            preferencesRepository = container.preferencesRepository,
            backupManager = container.backupManager,
            syncManager = container.syncManager,
            socialRepository = container.socialRepository,
            updateChecker = container.updateChecker
        ) as T
    }
}
