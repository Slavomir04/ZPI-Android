package com.example.zpi_android.ui.mainscreen

import androidx.annotation.StringRes
import com.example.zpi_android.R
import com.example.zpi_android.ui.common.AppDestination

/**
 * Ekrany w grafie „mainscreen” – tylko Start. Historia, Statystyki, Szablony i Urządzenia to osobne trasy
 * w AppNavigation, a zakładki dolnego paska opisuje [com.example.zpi_android.ui.common.AppMenuItem].
 */
enum class MainScreenDestination(
    val route: String,
    @param:StringRes val labelRes: Int,
) {
    DASHBOARD(
        "${AppDestination.MAINSCREEN.route}/dashboard",
        R.string.nav_dashboard,
    ),
}
