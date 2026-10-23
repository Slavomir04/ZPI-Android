package com.example.zpi_android.ui.mainscreen

import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import com.example.zpi_android.ui.common.AppDestination

fun NavGraphBuilder.mainScreenNavigation(
    navController: NavHostController,
    userName: String,
    onOpenMenu: () -> Unit,
    onOpenTemplates: () -> Unit,
    onOpenDevices: () -> Unit,
) {
    navigation(
        route = AppDestination.MAINSCREEN.route,
        startDestination = MainScreenDestination.DASHBOARD.route,
    ) {
        MainScreenDestination.entries.forEach { destination -> composable(destination.route) { entry ->
            val parent = remember(entry) { navController.getBackStackEntry(AppDestination.MAINSCREEN.route) }
            MainScreenRoute(
                currentDestination = destination,
                userName = userName,
                onOpenMenu = onOpenMenu,
                onOpenTemplates = onOpenTemplates,
                onOpenDevices = onOpenDevices,
                viewModel = hiltViewModel(parent),
            )
        } }
    }
}
