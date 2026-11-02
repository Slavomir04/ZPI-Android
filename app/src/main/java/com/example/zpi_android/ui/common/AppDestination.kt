package com.example.zpi_android.ui.common

import com.example.zpi_android.domain.exercise.SideAssignment

enum class AppDestination(val route: String) {
    LOGIN("login"),
    REGISTER("register"),
    MAINSCREEN("mainscreen"),
    EXERCISE_TEMPLATES("exercise_templates"),
    DEVICE_CONNECTION("device_connection"),
    TEMPLATE_EDITOR("template_editor"),
    EXERCISE_SESSION("exercise_session"),
    /** Przygotowanie ćwiczenia z symetrią: dwa moduły, montaż, wskazanie stron. */
    EXERCISE_SETUP("exercise_setup"),
    /** Ekran urządzeń otwarty z przygotowania ćwiczenia – ze strzałką powrotu, bez dolnego paska. */
    EXERCISE_DEVICES("exercise_devices"),
    /** Podsumowanie wykonanego ćwiczenia – po treningu, z Historii i ze Startu. */
    EXERCISE_SUMMARY("exercise_summary"),
    /** Historia treningów (zakładka dolnego paska). */
    HISTORY("history"),
    /** Statystyki: przegląd tygodni i postęp szablonu (zakładka dolnego paska). */
    STATISTICS("statistics"),
}

/** Nazwy argumentów tras. ViewModele odczytują je z `SavedStateHandle` pod tymi samymi kluczami. */
object NavArgs {
    /** Identyfikator szablonu (EXERCISE_TEMPLATE.id). */
    const val TEMPLATE_ID = "templateId"
    /** `true` = edytor tworzy kopię szablonu zamiast go edytować. */
    const val COPY = "copy"
    /** Przypisanie stron w ćwiczeniu z symetrią (id modułów i sposób wskazania). */
    const val LEFT_DEVICE = "left"
    /** Identyfikator prawego modułu. */
    const val RIGHT_DEVICE = "right"
    /** Sposób wskazania prawego modułu ([SideAssignment.Method]). */
    const val SIDE_METHOD = "sideMethod"
    /** Wykonane ćwiczenie (EXERCISE.id) i numer serii w jego podsumowaniu. */
    const val EXERCISE_ID = "exerciseId"
    /** Numer serii w podsumowaniu ćwiczenia, od 1. */
    const val SET_NUMBER = "setNumber"
}

/**
 * Trasy z argumentami: wzorzec rejestrowany w NavHost + funkcja budująca konkretny adres.
 *
 * - nowy szablon:  `template_editor`
 * - edycja:        `template_editor?templateId=abc`
 * - kopia:         `template_editor?templateId=abc&copy=true` (np. z szablonu udostępnionego)
 * - trening:       `exercise_session/abc` (z symetrią: `exercise_session/abc?left=…&right=…&sideMethod=MANUAL`)
 * - przygotowanie: `exercise_setup/abc`
 */
object AppRoutes {
    /** Wzorzec trasy edytora szablonu. */
    val templateEditorPattern =
        "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}={${NavArgs.TEMPLATE_ID}}&${NavArgs.COPY}={${NavArgs.COPY}}"

    /** Adres edytora: nowy szablon, edycja szablonu [templateId] albo – przy [copy] – jego kopia. */
    fun templateEditor(templateId: String? = null, copy: Boolean = false): String = when {
        templateId == null -> AppDestination.TEMPLATE_EDITOR.route
        copy -> "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}=$templateId&${NavArgs.COPY}=true"
        else -> "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}=$templateId"
    }

    /** Wzorzec trasy treningu (z opcjonalnym przypisaniem stron). */
    val exerciseSessionPattern =
        "${AppDestination.EXERCISE_SESSION.route}/{${NavArgs.TEMPLATE_ID}}" +
            "?${NavArgs.LEFT_DEVICE}={${NavArgs.LEFT_DEVICE}}&${NavArgs.RIGHT_DEVICE}={${NavArgs.RIGHT_DEVICE}}" +
            "&${NavArgs.SIDE_METHOD}={${NavArgs.SIDE_METHOD}}"

    /** Adres treningu z szablonu [templateId]; przy ćwiczeniu z symetrią z przypisaniem stron [assignment]. */
    fun exerciseSession(templateId: String, assignment: SideAssignment? = null): String {
        val base = "${AppDestination.EXERCISE_SESSION.route}/$templateId"
        if (assignment == null) return base
        // Adresy MAC zawierają ':' – w zapytaniu trzeba je zakodować.
        fun encode(value: String) = java.net.URLEncoder.encode(value, "UTF-8")
        return "$base?${NavArgs.LEFT_DEVICE}=${encode(assignment.leftDeviceId)}" +
            "&${NavArgs.RIGHT_DEVICE}=${encode(assignment.rightDeviceId)}&${NavArgs.SIDE_METHOD}=${assignment.method.name}"
    }

    /** Wzorzec trasy przygotowania ćwiczenia z symetrią. */
    val exerciseSetupPattern = "${AppDestination.EXERCISE_SETUP.route}/{${NavArgs.TEMPLATE_ID}}"

    /** Adres przygotowania ćwiczenia z szablonu [templateId]. */
    fun exerciseSetup(templateId: String): String = "${AppDestination.EXERCISE_SETUP.route}/$templateId"

    /** Podsumowanie ćwiczenia: `exercise_summary/{exerciseId}`, seria: `exercise_summary/{exerciseId}/set/{setNumber}`. */
    val exerciseSummaryPattern = "${AppDestination.EXERCISE_SUMMARY.route}/{${NavArgs.EXERCISE_ID}}"
    /** Wzorzec trasy szczegółów serii. */
    val setSummaryPattern = "${AppDestination.EXERCISE_SUMMARY.route}/{${NavArgs.EXERCISE_ID}}/set/{${NavArgs.SET_NUMBER}}"

    /** Adres podsumowania ćwiczenia [exerciseId]. */
    fun exerciseSummary(exerciseId: String): String = "${AppDestination.EXERCISE_SUMMARY.route}/$exerciseId"

    /** Adres szczegółów serii [setNumber] ćwiczenia [exerciseId]. */
    fun setSummary(exerciseId: String, setNumber: Int): String = "${AppDestination.EXERCISE_SUMMARY.route}/$exerciseId/set/$setNumber"
}
