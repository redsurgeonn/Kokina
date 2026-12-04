package com.kisisel.maruzkalma

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import com.kisisel.maruzkalma.ui.home.HomeViewModel
import com.kisisel.maruzkalma.ui.navigation.AppNavGraph
import com.kisisel.maruzkalma.ui.navigation.HomeViewModelFactory
import com.kisisel.maruzkalma.ui.theme.MaruzKalmaTheme

class MainActivity : ComponentActivity() {

    private lateinit var homeViewModel: HomeViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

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
            MaruzKalmaTheme {
                AppNavGraph(
                    container = container,
                    homeViewModel = homeViewModel
                )
            }
        }
    }
}
