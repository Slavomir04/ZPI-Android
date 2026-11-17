package com.example.zpi_android.ui.mainscreen

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import com.example.zpi_android.ui.common.AppDestination

fun NavGraphBuilder.mainScreenNavigation(
    userName: String,
    account: AccountInfo,
    actions: MainScreenActions,
) {
    navigation(
        route = AppDestination.MAINSCREEN.route,
        startDestination = MainScreenDestination.DASHBOARD.route,
    ) {
        composable(MainScreenDestination.DASHBOARD.route) {
            MainScreen(userName = userName, account = account, actions = actions)
        }
    }
}
