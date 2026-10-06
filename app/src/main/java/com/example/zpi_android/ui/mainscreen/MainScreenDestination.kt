package com.example.zpi_android.ui.mainscreen

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.example.zpi_android.R
import com.example.zpi_android.ui.common.AppDestination

enum class MainScreenDestination(
    val route: String,
    @param:StringRes val labelRes: Int,
    @param:DrawableRes val iconRes: Int,
) {
    HOME(
        "${AppDestination.MAINSCREEN.route}/home",
        R.string.navigation_home,
        R.drawable.ic_home,
    ),
    FAVORITES(
        "${AppDestination.MAINSCREEN.route}/favorites",
        R.string.navigation_favorites,
        R.drawable.ic_favorite,
    ),
    PROFILE(
        "${AppDestination.MAINSCREEN.route}/profile",
        R.string.navigation_profile,
        R.drawable.ic_account_box,
    ),
}
