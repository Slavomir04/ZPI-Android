package com.example.zpi_android.ui.common

import androidx.compose.ui.graphics.vector.ImageVector
import com.example.zpi_android.ui.common.components.AppIcons
import com.example.zpi_android.ui.mainscreen.MainScreenDestination

enum class AppMenuItem(
    val label: String,
    val icon: ImageVector,
    val route: String,
) {
    START("Start", AppIcons.Home, MainScreenDestination.DASHBOARD.route),
    TEMPLATES("Szablony", AppIcons.FitnessCenter, AppDestination.EXERCISE_TEMPLATES.route),
    HISTORY("Historia", AppIcons.History, AppDestination.HISTORY.route),
    STATISTICS("Statystyki", AppIcons.BarChart, AppDestination.STATISTICS.route),
    DEVICES("Urządzenia", AppIcons.Bluetooth, AppDestination.DEVICE_CONNECTION.route),
    ;

    fun isSelected(currentRoute: String?): Boolean = currentRoute == route

    companion object {
        fun isTabRoute(route: String?): Boolean = entries.any { it.isSelected(route) }
    }
}
