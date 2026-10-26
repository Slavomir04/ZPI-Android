package com.example.zpi_android.ui.common

enum class AppDestination(val route: String) {
    LOGIN("login"),
    REGISTER("register"),
    MAINSCREEN("mainscreen"),
    EXERCISE_TEMPLATES("exercise_templates"),
    DEVICE_CONNECTION("device_connection"),
    TEMPLATE_EDITOR("template_editor"),
    EXERCISE_SESSION("exercise_session"),
}

/** Nazwy argumentów tras. ViewModele odczytują je z `SavedStateHandle` pod tymi samymi kluczami. */
object NavArgs {
    const val TEMPLATE_ID = "templateId"
    const val COPY = "copy"
}

/**
 * Trasy z argumentami: wzorzec rejestrowany w NavHost + funkcja budująca konkretny adres.
 *
 * - nowy szablon:  `template_editor`
 * - edycja:        `template_editor?templateId=abc`
 * - kopia:         `template_editor?templateId=abc&copy=true` (np. z szablonu udostępnionego)
 * - trening:       `exercise_session/abc`
 */
object AppRoutes {
    val templateEditorPattern =
        "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}={${NavArgs.TEMPLATE_ID}}&${NavArgs.COPY}={${NavArgs.COPY}}"

    fun templateEditor(templateId: String? = null, copy: Boolean = false): String = when {
        templateId == null -> AppDestination.TEMPLATE_EDITOR.route
        copy -> "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}=$templateId&${NavArgs.COPY}=true"
        else -> "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}=$templateId"
    }

    val exerciseSessionPattern =
        "${AppDestination.EXERCISE_SESSION.route}/{${NavArgs.TEMPLATE_ID}}"

    fun exerciseSession(templateId: String): String =
        "${AppDestination.EXERCISE_SESSION.route}/$templateId"
}
