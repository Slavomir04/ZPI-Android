package com.example.zpi_android.ui.mainscreen

import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import com.example.zpi_android.ui.common.AppDestination

fun NavGraphBuilder.mainScreenNavigation(navController: NavHostController) {
    navigation(
        route = AppDestination.MAINSCREEN.route,
        startDestination = MainScreenDestination.HOME.route,
    ) {
        MainScreenDestination.entries.forEach { destination ->
            composable(destination.route) { backStackEntry ->
                val parentEntry = remember(backStackEntry) {
                    navController.getBackStackEntry(AppDestination.MAINSCREEN.route)
                }
                val viewModel: MainScreenViewModel = hiltViewModel(parentEntry)

                MainScreenRoute(
                    currentDestination = destination,
                    onNavigate = { target ->
                        navController.navigate(target.route) {
                            popUpTo(MainScreenDestination.HOME.route) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onOpenExercise = { exercise ->
                        navController.navigate(exercise.route) {
                            launchSingleTop = true
                        }
                    },
                    viewModel = viewModel,
                )
            }
        }
    }
}
