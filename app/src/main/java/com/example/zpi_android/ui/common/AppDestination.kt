package com.example.zpi_android.ui.common

enum class AppDestination(val route: String) {
    LOGIN("login"),
    REGISTER("register"),
    MAINSCREEN("mainscreen"),
    EXERCISE_TEMPLATES("exercise_templates"),
    TEMPLATE_EDITOR("template_editor"),
    DEVICE_CONNECTION("device_connection"),

    /** Devices opened from a training: with a way back to it and without the bottom bar. */
    TRAINING_DEVICES("training_devices"),
    MOUNTING_GUIDE("mounting_guide"),
    HISTORY("history"),
    STATISTICS("statistics"),
    EXERCISE_SUMMARY("exercise_summary"),
    TRAINING("training"),
}

object NavArgs {
    const val TEMPLATE_ID = "templateId"
    const val COPY = "copy"
    const val EXERCISE_ID = "exerciseId"
    const val SET_NUMBER = "setNumber"
}

object AppRoutes {
    val templateEditorPattern =
        "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}={${NavArgs.TEMPLATE_ID}}&${NavArgs.COPY}={${NavArgs.COPY}}"

    fun templateEditor(templateId: String? = null, copy: Boolean = false): String = when {
        templateId == null -> AppDestination.TEMPLATE_EDITOR.route
        copy -> "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}=$templateId&${NavArgs.COPY}=true"
        else -> "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}=$templateId"
    }

    val exerciseSummaryPattern = "${AppDestination.EXERCISE_SUMMARY.route}/{${NavArgs.EXERCISE_ID}}"

    val setSummaryPattern = "${AppDestination.EXERCISE_SUMMARY.route}/{${NavArgs.EXERCISE_ID}}/set/{${NavArgs.SET_NUMBER}}"

    fun exerciseSummary(exerciseId: String): String = "${AppDestination.EXERCISE_SUMMARY.route}/$exerciseId"

    fun setSummary(exerciseId: String, setNumber: Int): String = "${AppDestination.EXERCISE_SUMMARY.route}/$exerciseId/set/$setNumber"

    val trainingPattern = "${AppDestination.TRAINING.route}/{${NavArgs.TEMPLATE_ID}}"

    fun training(templateId: String): String = "${AppDestination.TRAINING.route}/$templateId"
}
