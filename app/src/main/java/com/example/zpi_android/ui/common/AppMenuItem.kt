package com.example.zpi_android.ui.common

import com.example.zpi_android.ui.mainscreen.MainScreenDestination

/**
 * Pozycje menu bocznego: Start, Szablony, Historia, Statystyki, Urządzenia.
 *
 * @param route trasa otwierana z menu
 * @param alsoSelectedFor inne trasy, przy których ta pozycja ma być podświetlona
 *
 * @param label tekst pozycji w menu
 */
enum class AppMenuItem(val label: String, val route: String, val alsoSelectedFor: Set<String> = emptySet()) {
    START("Start", MainScreenDestination.DASHBOARD.route),
    TEMPLATES("Szablony", AppDestination.EXERCISE_TEMPLATES.route),
    HISTORY("Historia", AppDestination.HISTORY.route),
    STATISTICS("Statystyki", AppDestination.STATISTICS.route),
    DEVICES("Urządzenia", AppDestination.DEVICE_CONNECTION.route),
    ;

    /** Czy pozycja ma być podświetlona dla trasy [currentRoute]. */
    fun isSelected(currentRoute: String?): Boolean = currentRoute == route || currentRoute in alsoSelectedFor
}
