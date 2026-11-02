package com.example.zpi_android.ui.common

import androidx.compose.ui.graphics.vector.ImageVector
import com.example.zpi_android.ui.common.components.AppIcons
import com.example.zpi_android.ui.mainscreen.MainScreenDestination

/**
 * Zakładki dolnego paska nawigacji: Start, Szablony, Historia, Statystyki, Urządzenia.
 *
 * @property label podpis pod ikoną
 * @property icon ikona zakładki
 * @property route trasa otwierana po dotknięciu zakładki
 * @property alsoSelectedFor inne trasy, przy których ta zakładka ma być podświetlona
 */
enum class AppMenuItem(
    val label: String,
    val icon: ImageVector,
    val route: String,
    val alsoSelectedFor: Set<String> = emptySet(),
) {
    START("Start", AppIcons.Home, MainScreenDestination.DASHBOARD.route),
    TEMPLATES("Szablony", AppIcons.FitnessCenter, AppDestination.EXERCISE_TEMPLATES.route),
    HISTORY("Historia", AppIcons.History, AppDestination.HISTORY.route),
    STATISTICS("Statystyki", AppIcons.BarChart, AppDestination.STATISTICS.route),
    DEVICES("Urządzenia", AppIcons.Bluetooth, AppDestination.DEVICE_CONNECTION.route),
    ;

    /** Czy zakładka ma być podświetlona dla trasy [currentRoute]. */
    fun isSelected(currentRoute: String?): Boolean = currentRoute == route || currentRoute in alsoSelectedFor

    companion object {
        /** Czy na ekranie o trasie [route] pokazać dolny pasek – tylko na ekranach zakładek. */
        fun isTabRoute(route: String?): Boolean = entries.any { it.isSelected(route) }
    }
}
