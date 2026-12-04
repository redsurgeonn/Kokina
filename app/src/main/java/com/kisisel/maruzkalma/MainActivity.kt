package com.kisisel.maruzkalma

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kisisel.maruzkalma.data.preferences.UserPreferences
import com.kisisel.maruzkalma.domain.model.ThemeMode
import com.kisisel.maruzkalma.ui.home.HomeViewModel
import com.kisisel.maruzkalma.ui.navigation.AppNavGraph
import com.kisisel.maruzkalma.ui.navigation.HomeViewModelFactory
import com.kisisel.maruzkalma.ui.theme.MaruzKalmaTheme

class MainActivity : ComponentActivity() {

    private lateinit var homeViewModel: HomeViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        val container = (application as MaruzKalmaApp).container
        homeViewModel = ViewModelProvider(
            this,
            HomeViewModelFactory(container)
        )[HomeViewModel::class.java]

        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    homeViewModel.onForegroundResumed()
                }
            }
        )

        setContent {
            val prefs by container.preferencesRepository.preferencesFlow
                .collectAsStateWithLifecycle(initialValue = UserPreferences())
            val systemDark = isSystemInDarkTheme()
            val isDark = when (prefs.themeMode) {
                ThemeMode.AMOLED, ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            MaruzKalmaTheme(
                themeMode = prefs.themeMode,
                accentPalette = prefs.accentPalette
            ) {
                val bgColor = MaterialTheme.colorScheme.background.toArgb()
                SideEffect {
                    window.decorView.setBackgroundColor(bgColor)
                    val barStyle = if (isDark) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                    enableEdgeToEdge(
                        statusBarStyle = barStyle,
                        navigationBarStyle = barStyle
                    )
                }

                AppNavGraph(
                    container = container,
                    homeViewModel = homeViewModel
                )
            }
        }
    }
}
