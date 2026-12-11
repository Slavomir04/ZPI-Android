package com.example.zpi_android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.zpi_android.ui.auth.LoginScreenRoute
import com.example.zpi_android.ui.auth.RegisterScreenRoute
import com.example.zpi_android.ui.deviceconnection.DeviceConnectionRoute
import com.example.zpi_android.ui.exercise.ExerciseTemplatesRoute
import com.example.zpi_android.ui.exercise.editor.TemplateEditorRoute
import com.example.zpi_android.ui.exercise.mounting.MountingGuideRoute
import com.example.zpi_android.ui.exercise.summary.ExerciseSummaryRoute
import com.example.zpi_android.ui.exercise.summary.SetSummaryRoute
import com.example.zpi_android.ui.exercise.training.TrainingRoute
import com.example.zpi_android.ui.history.HistoryRoute
import com.example.zpi_android.ui.statistics.StatisticsRoute
import com.example.zpi_android.ui.mainscreen.AccountInfo
import com.example.zpi_android.ui.mainscreen.MainScreenActions
import com.example.zpi_android.ui.mainscreen.MainScreenDestination
import com.example.zpi_android.ui.mainscreen.mainScreenNavigation
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950

@Composable
fun AppNavigation(
    navController: NavHostController = rememberNavController(),
    sessionViewModel: AppSessionViewModel = hiltViewModel(),
) {
    val session by sessionViewModel.session.collectAsStateWithLifecycle()
    val sessionMessage by sessionViewModel.message.collectAsStateWithLifecycle()

    if (session == AppSession.Loading) {
        SplashScreen()
        return
    }

    val startDestination = rememberSaveable {
        if (session is AppSession.SignedIn) AppDestination.MAINSCREEN.route else AppDestination.LOGIN.route
    }

    val signedIn = session as? AppSession.SignedIn
    val displayName = signedIn?.user?.email?.substringBefore('@')?.takeIf { it.isNotBlank() } ?: "Użytkownik"

    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBottomBar = AppMenuItem.isTabRoute(route)

    LaunchedEffect(session) {
        val current = navController.currentDestination?.route ?: return@LaunchedEffect
        val onAuthScreen = current == AppDestination.LOGIN.route || current == AppDestination.REGISTER.route
        when (val state = session) {
            is AppSession.SignedIn -> if (onAuthScreen && !state.isSigningOut) {
                navController.navigate(MainScreenDestination.DASHBOARD.route) {
                    popUpTo(navController.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
            }
            AppSession.SignedOut -> if (!onAuthScreen) {
                navController.navigate(AppDestination.LOGIN.route) {
                    popUpTo(navController.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
            }
            AppSession.Loading -> Unit
        }
    }

    fun navigateTo(item: AppMenuItem) {
        navController.navigate(item.route) {
            popUpTo(MainScreenDestination.DASHBOARD.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        containerColor = Slate950,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { if (showBottomBar) AppBottomBar(route, onSelect = ::navigateTo) },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(AppDestination.LOGIN.route) {
                LoginScreenRoute(onNavigateToRegister = { navController.navigate(AppDestination.REGISTER.route) })
            }
            composable(AppDestination.REGISTER.route) {
                RegisterScreenRoute(onNavigateToLogin = { navController.popBackStack() })
            }
            mainScreenNavigation(
                navController = navController,
                userName = displayName,
                account = AccountInfo(email = signedIn?.user?.email, isSigningOut = signedIn?.isSigningOut == true),
                actions = MainScreenActions(
                    onLogout = sessionViewModel::signOut,
                    onOpenTemplates = { navigateTo(AppMenuItem.TEMPLATES) },
                    onOpenDevices = { navigateTo(AppMenuItem.DEVICES) },
                    onOpenHistory = { navigateTo(AppMenuItem.HISTORY) },
                    onOpenStatistics = { navigateTo(AppMenuItem.STATISTICS) },
                    onOpenExercise = { id -> navController.navigate(AppRoutes.exerciseSummary(id)) },
                    onStartExercise = { templateId, _ -> navController.navigate(AppRoutes.training(templateId)) },
                ),
            )
            composable(AppDestination.EXERCISE_TEMPLATES.route) {
                ExerciseTemplatesRoute(
                    onAddTemplate = { navController.navigate(AppRoutes.templateEditor()) },
                    onEditTemplate = { id -> navController.navigate(AppRoutes.templateEditor(id)) },
                    onCopyTemplate = { id -> navController.navigate(AppRoutes.templateEditor(id, copy = true)) },
                    onStartExercise = { templateId, _ -> navController.navigate(AppRoutes.training(templateId)) },
                )
            }
            composable(
                route = AppRoutes.templateEditorPattern,
                arguments = listOf(
                    navArgument(NavArgs.TEMPLATE_ID) {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument(NavArgs.COPY) {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) {
                TemplateEditorRoute(onClose = { navController.popBackStack() })
            }
            composable(
                route = AppRoutes.trainingPattern,
                arguments = listOf(navArgument(NavArgs.TEMPLATE_ID) { type = NavType.StringType }),
            ) {
                TrainingRoute(
                    onBack = { navController.popBackStack() },
                    onOpenDevices = { navController.navigate(AppDestination.TRAINING_DEVICES.route) },
                    onOpenMountingGuide = { navController.navigate(AppDestination.MOUNTING_GUIDE.route) },
                    onFinished = { exerciseId ->
                        if (exerciseId == null) {
                            navController.popBackStack()
                        } else {
                            navController.navigate(AppRoutes.exerciseSummary(exerciseId)) {
                                popUpTo(AppRoutes.trainingPattern) { inclusive = true }
                            }
                        }
                    },
                )
            }
            composable(AppDestination.DEVICE_CONNECTION.route) {
                DeviceConnectionRoute(onOpenMountingGuide = { navController.navigate(AppDestination.MOUNTING_GUIDE.route) })
            }
            composable(AppDestination.TRAINING_DEVICES.route) {
                DeviceConnectionRoute(
                    onOpenMountingGuide = { navController.navigate(AppDestination.MOUNTING_GUIDE.route) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(AppDestination.MOUNTING_GUIDE.route) {
                MountingGuideRoute(onBack = { navController.popBackStack() })
            }
            composable(AppDestination.STATISTICS.route) {
                StatisticsRoute()
            }
            composable(AppDestination.HISTORY.route) {
                HistoryRoute(onOpenExercise = { id -> navController.navigate(AppRoutes.exerciseSummary(id)) })
            }
            composable(
                route = AppRoutes.exerciseSummaryPattern,
                arguments = listOf(navArgument(NavArgs.EXERCISE_ID) { type = NavType.StringType }),
            ) {
                ExerciseSummaryRoute(
                    onBack = { navController.popBackStack() },
                    onOpenSet = { exerciseId, setNumber -> navController.navigate(AppRoutes.setSummary(exerciseId, setNumber)) },
                )
            }
            composable(
                route = AppRoutes.setSummaryPattern,
                arguments = listOf(
                    navArgument(NavArgs.EXERCISE_ID) { type = NavType.StringType },
                    navArgument(NavArgs.SET_NUMBER) { type = NavType.IntType },
                ),
            ) {
                SetSummaryRoute(onBack = { navController.popBackStack() })
            }
        }
    }

    sessionMessage?.let { message ->
        AlertDialog(
            onDismissRequest = sessionViewModel::dismissMessage,
            containerColor = Slate900,
            titleContentColor = Slate200,
            textContentColor = Slate400,
            title = { Text("Nie udało się wylogować", fontWeight = FontWeight.Bold) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = sessionViewModel::dismissMessage) { Text("OK", color = Cyan400) } },
        )
    }
}

@Composable
private fun AppBottomBar(route: String?, onSelect: (AppMenuItem) -> Unit) {
    NavigationBar(containerColor = Slate900, tonalElevation = 0.dp) {
        AppMenuItem.entries.forEach { item ->
            val selected = item.isSelected(route)
            NavigationBarItem(
                selected = selected,
                onClick = { if (!selected) onSelect(item) },
                icon = { Icon(item.icon, contentDescription = null) },
                label = { Text(item.label, fontSize = 11.sp, maxLines = 1) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Cyan400,
                    selectedTextColor = Cyan400,
                    indicatorColor = Cyan400.copy(alpha = 0.15f),
                    unselectedIconColor = Slate400,
                    unselectedTextColor = Slate400,
                ),
            )
        }
    }
}

@Composable
private fun SplashScreen() {
    Box(Modifier.fillMaxSize().background(Slate950), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Surface(Modifier.size(52.dp), RoundedCornerShape(14.dp), color = Cyan400) {
                Box(contentAlignment = Alignment.Center) { Text("G", color = Color.Black, fontSize = 28.sp, fontWeight = FontWeight.Black) }
            }
            CircularProgressIndicator(color = Cyan400, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
        }
    }
}
