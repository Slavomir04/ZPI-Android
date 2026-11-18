package com.example.zpi_android.ui.common

enum class AppDestination(val route: String) {
    LOGIN("login"),
    REGISTER("register"),
    MAINSCREEN("mainscreen"),
    EXERCISE_TEMPLATES("exercise_templates"),
    TEMPLATE_EDITOR("template_editor"),
    DEVICE_CONNECTION("device_connection"),
    MOUNTING_GUIDE("mounting_guide"),
}

object NavArgs {
    const val TEMPLATE_ID = "templateId"
    const val COPY = "copy"
}

object AppRoutes {
    val templateEditorPattern =
        "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}={${NavArgs.TEMPLATE_ID}}&${NavArgs.COPY}={${NavArgs.COPY}}"

    fun templateEditor(templateId: String? = null, copy: Boolean = false): String = when {
        templateId == null -> AppDestination.TEMPLATE_EDITOR.route
        copy -> "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}=$templateId&${NavArgs.COPY}=true"
        else -> "${AppDestination.TEMPLATE_EDITOR.route}?${NavArgs.TEMPLATE_ID}=$templateId"
    }
}
