package com.example.zpi_android.ui.common

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import com.example.zpi_android.ui.exercise.exerciseNavigation
import com.example.zpi_android.ui.mainscreen.mainScreenNavigation

@Composable
fun AppNavigation(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(
        navController = navController,
        startDestination = AppDestination.MAINSCREEN.route,
        modifier = modifier.fillMaxSize(),
    ) {
        mainScreenNavigation(navController)
        exerciseNavigation(navController)
    }
}
