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
    account: AccountInfo,
    actions: MainScreenActions,
) {
    navigation(
        route = AppDestination.MAINSCREEN.route,
        startDestination = MainScreenDestination.DASHBOARD.route,
    ) {
        composable(MainScreenDestination.DASHBOARD.route) { entry ->
            val parent = remember(entry) { navController.getBackStackEntry(AppDestination.MAINSCREEN.route) }
            MainScreenRoute(
                userName = userName,
                account = account,
                actions = actions,
                viewModel = hiltViewModel(parent),
            )
        }
    }
}
