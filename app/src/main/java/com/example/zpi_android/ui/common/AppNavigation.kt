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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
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
import com.example.zpi_android.domain.exercise.AdvancedTrackingSettings
import com.example.zpi_android.ui.exercise.advanced.ADVANCED_RESULT_KEY
import com.example.zpi_android.ui.exercise.advanced.PREVIEW_JSON
import com.example.zpi_android.ui.exercise.advanced.TrackingPreviewRoute
import com.example.zpi_android.ui.exercise.mounting.MountingGuideRoute
import com.example.zpi_android.ui.exercise.editor.TemplateEditorRoute
import com.example.zpi_android.ui.exercise.session.ExerciseSessionRoute
import com.example.zpi_android.ui.exercise.setup.ExerciseSetupRoute
import com.example.zpi_android.ui.exercise.summary.ExerciseSummaryRoute
import com.example.zpi_android.ui.exercise.summary.SetSummaryRoute
import com.example.zpi_android.ui.history.HistoryRoute
import com.example.zpi_android.ui.mainscreen.AccountInfo
import com.example.zpi_android.ui.mainscreen.MainScreenActions
import com.example.zpi_android.ui.mainscreen.MainScreenDestination
import com.example.zpi_android.ui.mainscreen.mainScreenNavigation
import com.example.zpi_android.ui.statistics.StatisticsRoute
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950

/**
 * Główny graf nawigacji: ekrany logowania, dolny pasek z pięcioma zakładkami i przejścia sterowane stanem sesji.
 *
 * Dolny pasek jest widoczny tylko na ekranach zakładek ([AppMenuItem]). Ekrany „w głąb” – edytor, przygotowanie,
 * trening i podsumowania – zajmują cały ekran i mają strzałkę powrotu, żeby przypadkowe dotknięcie zakładki
 * nie przerwało serii.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun AppNavigation(
    navController: NavHostController = rememberNavController(),
    sessionViewModel: AppSessionViewModel = hiltViewModel(),
) {
    val session by sessionViewModel.session.collectAsStateWithLifecycle()
    val sessionMessage by sessionViewModel.message.collectAsStateWithLifecycle()

    // Na starcie repozytorium przywraca zapamiętaną sesję – do tego czasu nie wiemy, od którego ekranu zacząć.
    // (Stan Loading występuje tylko przy uruchomieniu aplikacji.)
    if (session == AppSession.Loading) {
        SplashScreen()
        return
    }

    // Ekran startowy ustalamy raz: zapamiętana sesja → dashboard, brak sesji → logowanie.
    val startDestination = rememberSaveable {
        if (session is AppSession.SignedIn) AppDestination.MAINSCREEN.route else AppDestination.LOGIN.route
    }

    val signedIn = session as? AppSession.SignedIn
    val isSigningOut = signedIn?.isSigningOut == true
    val displayName = signedIn?.user?.email?.substringBefore('@')?.takeIf { it.isNotBlank() } ?: "Użytkownik"

    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showBottomBar = AppMenuItem.isTabRoute(route)

    // Nawigacja sterowana sesją: zalogowanie → dashboard, wylogowanie / wygaśnięcie sesji → logowanie.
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

    /**
     * Przejście do zakładki. Stos jest zdejmowany do ekranu Start, więc „wstecz” z każdej zakładki wraca na Start.
     * `saveState` / `restoreState` zachowują stan zakładki (np. przewinięcie listy Historii) przy przełączaniu.
     */
    fun navigateTo(item: AppMenuItem) {
        navController.navigate(item.route) {
            popUpTo(MainScreenDestination.DASHBOARD.route) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    /** Rozpoczęcie ćwiczenia z listy szablonów albo ze Startu. */
    @Suppress("UNUSED_PARAMETER")
    fun startExercise(templateId: String, requiresSetup: Boolean) {
        // Każde ćwiczenie przechodzi przez przygotowanie: z symetrią – montaż i strony, bez symetrii – wybór
        // modułu pomiarowego, gdy połączonych jest kilka. Przy jednym module przygotowanie od razu przechodzi dalej.
        navController.navigate(AppRoutes.exerciseSetup(templateId))
    }

    // Przejście na ekran logowania nastąpi samo, gdy repozytorium potwierdzi wylogowanie.
    fun logout() = sessionViewModel.signOut()

    Scaffold(
        containerColor = Slate950,
        // Odstępy systemowe (pasek stanu, gesty) obsługują Scaffoldy poszczególnych ekranów i sam NavigationBar.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { if (showBottomBar) AppBottomBar(route, onSelect = ::navigateTo) },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = startDestination,
            // consumeWindowInsets: ekran pod paskiem nie dolicza drugi raz odstępu na pasek gestów systemu.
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
                account = AccountInfo(email = signedIn?.user?.email, isSigningOut = isSigningOut),
                actions = MainScreenActions(
                    onLogout = ::logout,
                    onOpenTemplates = { navigateTo(AppMenuItem.TEMPLATES) },
                    onOpenDevices = { navigateTo(AppMenuItem.DEVICES) },
                    onOpenHistory = { navigateTo(AppMenuItem.HISTORY) },
                    onOpenStatistics = { navigateTo(AppMenuItem.STATISTICS) },
                    onOpenExercise = { id -> navController.navigate(AppRoutes.exerciseSummary(id)) },
                    onStartExercise = ::startExercise,
                ),
            )
            composable(AppDestination.EXERCISE_TEMPLATES.route) {
                ExerciseTemplatesRoute(
                    onAddTemplate = { navController.navigate(AppRoutes.templateEditor()) },
                    onEditTemplate = { id -> navController.navigate(AppRoutes.templateEditor(id)) },
                    onCopyTemplate = { id -> navController.navigate(AppRoutes.templateEditor(id, copy = true)) },
                    onStartExercise = ::startExercise,
                )
            }
            composable(AppDestination.HISTORY.route) {
                HistoryRoute(onOpenExercise = { id -> navController.navigate(AppRoutes.exerciseSummary(id)) })
            }
            composable(AppDestination.STATISTICS.route) {
                StatisticsRoute()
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
            ) { entry ->
                // Wynik z „Testuj ustawienia” trafia do SavedStateHandle wpisu edytora (patrz trasa podglądu niżej).
                val advancedResult by entry.savedStateHandle
                    .getStateFlow<String?>(ADVANCED_RESULT_KEY, null)
                    .collectAsStateWithLifecycle()
                TemplateEditorRoute(
                    onClose = { navController.popBackStack() },
                    onOpenPreview = { json -> navController.navigate(AppRoutes.trackingPreview(json)) },
                    advancedResult = advancedResult,
                    onAdvancedResultConsumed = { entry.savedStateHandle[ADVANCED_RESULT_KEY] = null },
                )
            }
            composable(
                route = AppRoutes.trackingPreviewPattern,
                arguments = listOf(
                    navArgument(NavArgs.ADVANCED_SETTINGS) { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) {
                TrackingPreviewRoute(
                    onClose = { navController.popBackStack() },
                    onSave = { settings: AdvancedTrackingSettings ->
                        navController.previousBackStackEntry?.savedStateHandle?.set(
                            ADVANCED_RESULT_KEY,
                            PREVIEW_JSON.encodeToString(AdvancedTrackingSettings.serializer(), settings),
                        )
                        navController.popBackStack()
                    },
                    onOpenDevices = { navController.navigate(AppDestination.EXERCISE_DEVICES.route) },
                )
            }
            composable(
                route = AppRoutes.exerciseSessionPattern,
                arguments = listOf(
                    navArgument(NavArgs.TEMPLATE_ID) { type = NavType.StringType },
                    navArgument(NavArgs.LEFT_DEVICE) { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument(NavArgs.RIGHT_DEVICE) { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument(NavArgs.SIDE_METHOD) { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument(NavArgs.MEASURING_DEVICE) { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) {
                ExerciseSessionRoute(
                    onClose = { navController.popBackStack() },
                    onFinished = { exerciseId ->
                        // Trening znika ze stosu: „wstecz” z podsumowania wraca tam, skąd trening uruchomiono (szablony / Start).
                        navController.navigate(AppRoutes.exerciseSummary(exerciseId)) {
                            popUpTo(AppRoutes.exerciseSessionPattern) { inclusive = true }
                        }
                    },
                )
            }
            composable(
                route = AppRoutes.exerciseSetupPattern,
                arguments = listOf(navArgument(NavArgs.TEMPLATE_ID) { type = NavType.StringType }),
            ) {
                ExerciseSetupRoute(
                    onBack = { navController.popBackStack() },
                    onOpenDevices = { navController.navigate(AppDestination.EXERCISE_DEVICES.route) },
                    onStartExercise = { request ->
                        // Przygotowanie znika ze stosu: „wstecz” z treningu wraca do listy szablonów.
                        navController.navigate(AppRoutes.exerciseSession(request.templateId, request.assignment, request.measuringDeviceId)) {
                            popUpTo(AppRoutes.exerciseSetupPattern) { inclusive = true }
                        }
                    },
                )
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
            composable(AppDestination.EXERCISE_DEVICES.route) {
                DeviceConnectionRoute(
                    onBack = { navController.popBackStack() },
                    onOpenMountingGuide = { navController.navigate(AppDestination.MOUNTING_GUIDE.route) },
                )
            }
            composable(AppDestination.DEVICE_CONNECTION.route) {
                DeviceConnectionRoute(onOpenMountingGuide = { navController.navigate(AppDestination.MOUNTING_GUIDE.route) })
            }
            composable(AppDestination.MOUNTING_GUIDE.route) {
                MountingGuideRoute(onBack = { navController.popBackStack() })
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

/** Dolny pasek nawigacji z zakładkami [AppMenuItem]; podświetla zakładkę bieżącej trasy [route]. */
@Composable
private fun AppBottomBar(route: String?, onSelect: (AppMenuItem) -> Unit) {
    NavigationBar(containerColor = Slate900, tonalElevation = 0.dp) {
        AppMenuItem.entries.forEach { item ->
            val selected = item.isSelected(route)
            NavigationBarItem(
                selected = selected,
                // Ponowne dotknięcie aktywnej zakładki niczego nie zmienia.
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

/** Ekran startowy na czas przywracania sesji (zwykle ułamek sekundy). */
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
