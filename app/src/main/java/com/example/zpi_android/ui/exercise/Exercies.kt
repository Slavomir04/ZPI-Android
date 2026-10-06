package com.example.zpi_android.ui.exercise

import androidx.annotation.StringRes
import com.example.zpi_android.R
import com.example.zpi_android.ui.common.AppDestination

enum class Exercies(
    val exerciseName: String,
    @param:StringRes val labelRes: Int,
) {
    SQUAT("squat", R.string.squat_title);

    val route: String
        get() = "${AppDestination.EXERCISE.route}/$exerciseName"
}
