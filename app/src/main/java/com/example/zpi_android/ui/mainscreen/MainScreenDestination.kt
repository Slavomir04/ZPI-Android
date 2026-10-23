package com.example.zpi_android.ui.mainscreen

import androidx.annotation.StringRes
import com.example.zpi_android.R
import com.example.zpi_android.ui.common.AppDestination

enum class MainScreenDestination(
    val route: String,
    @param:StringRes val labelRes: Int,
) {
    DASHBOARD(
        "${AppDestination.MAINSCREEN.route}/dashboard",
        R.string.nav_dashboard,
    ),
    SENSORS(
        "${AppDestination.MAINSCREEN.route}/sensors",
        R.string.nav_sensors,
    ),
    HISTORY(
        "${AppDestination.MAINSCREEN.route}/history",
        R.string.nav_history,
    ),
    ANALYSIS(
        "${AppDestination.MAINSCREEN.route}/analysis",
        R.string.nav_analysis,
    ),
}
