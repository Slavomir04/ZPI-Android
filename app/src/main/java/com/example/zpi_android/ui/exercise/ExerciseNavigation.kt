package com.example.zpi_android.ui.exercise

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import com.example.zpi_android.ui.common.AppDestination

fun NavGraphBuilder.exerciseNavigation(navController: NavHostController) {
    navigation(
        route = AppDestination.EXERCISE.route,
        startDestination = Exercies.SQUAT.route,
    ) {
        Exercies.entries.forEach { exercise ->
            composable(exercise.route) {
                when (exercise) {
                    Exercies.SQUAT -> SquatExerciseRoute(
                        onExit = { navController.popBackStack() },
                    )
                }
            }
        }
    }
}
