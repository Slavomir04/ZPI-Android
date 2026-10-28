package com.example.zpi_android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import com.example.zpi_android.ui.exercise.editor.TemplateEditorRoute
import com.example.zpi_android.ui.exercise.session.ExerciseSessionRoute
import com.example.zpi_android.ui.exercise.setup.ExerciseSetupRoute
import com.example.zpi_android.ui.exercise.summary.ExerciseSummaryRoute
import com.example.zpi_android.ui.exercise.summary.SetSummaryRoute
import com.example.zpi_android.ui.history.HistoryRoute
import com.example.zpi_android.ui.mainscreen.MainScreenActions
import com.example.zpi_android.ui.mainscreen.MainScreenDestination
import com.example.zpi_android.ui.mainscreen.mainScreenNavigation
import com.example.zpi_android.ui.statistics.StatisticsRoute
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950
import kotlinx.coroutines.launch

/** Główny graf nawigacji: ekrany logowania, szuflada menu i przejścia sterowane stanem sesji. */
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
    val initials = displayName.split(' ', '_', '.', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }

    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val isAuthenticated = route != null && route != AppDestination.LOGIN.route && route != AppDestination.REGISTER.route
    // Edytor, przygotowanie, trening i podsumowania to ekrany „w głąb” – mają strzałkę powrotu, a gest szuflady
    // jest w nich wyłączony, żeby przypadkowe przeciągnięcie od krawędzi nie przerwało serii.
    val isFocusedFlow = route == AppRoutes.templateEditorPattern || route == AppRoutes.exerciseSessionPattern ||
        route == AppRoutes.exerciseSetupPattern || route == AppDestination.EXERCISE_DEVICES.route ||
        route == AppRoutes.exerciseSummaryPattern || route == AppRoutes.setSummaryPattern
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        drawerState.snapTo(DrawerValue.Closed)
    }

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
                drawerState.close()
                navController.navigate(AppDestination.LOGIN.route) {
                    popUpTo(navController.graph.id) { inclusive = true }
                    launchSingleTop = true
                }
            }
            AppSession.Loading -> Unit
        }
    }

    /**
     * Pozycja menu: ekran zastępuje poprzedni z menu, a „wstecz” zawsze wraca na Start.
     * Zdejmujemy stos do samego ekranu Start (nie do całego grafu „mainscreen”), żeby Start został pod spodem.
     */
    fun navigateTo(item: AppMenuItem) {
        navController.navigate(item.route) {
            popUpTo(MainScreenDestination.DASHBOARD.route) { inclusive = false }
            launchSingleTop = true
        }
    }

    /** Rozpoczęcie ćwiczenia z listy szablonów albo ze Startu. */
    fun startExercise(templateId: String, requiresSetup: Boolean) {
        // Ćwiczenie z symetrią najpierw przechodzi przez przygotowanie (dwa moduły, montaż, strony).
        navController.navigate(if (requiresSetup) AppRoutes.exerciseSetup(templateId) else AppRoutes.exerciseSession(templateId))
    }
    fun logout() {
        scope.launch { drawerState.close() }
        // Przejście na ekran logowania nastąpi samo, gdy repozytorium potwierdzi wylogowanie.
        sessionViewModel.signOut()
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = isAuthenticated && !isFocusedFlow,
        drawerContent = {
            if (isAuthenticated) {
                ModalDrawerSheet(modifier = Modifier.width(288.dp), drawerContainerColor = Slate900) {
                    Column(Modifier.fillMaxHeight()) {
                        Spacer(Modifier.height(24.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                modifier = Modifier.size(36.dp),
                                shape = RoundedCornerShape(8.dp),
                                color = Cyan400,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("G", color = Color.Black, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                                }
                            }
                            Text("GIMU", Modifier.padding(start = 12.dp), color = Cyan400, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { scope.launch { drawerState.close() } }) {
                                Text("×", color = Slate400, style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        AppMenuItem.entries.forEach { item ->
                            val selected = item.isSelected(route)
                            Surface(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp).clickable {
                                    scope.launch {
                                        drawerState.close()
                                        navigateTo(item)
                                    }
                                },
                                color = if (selected) Cyan400.copy(alpha = 0.10f) else Color.Transparent,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Box(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                                    Text(item.label, color = if (selected) Cyan400 else Slate400, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        HorizontalDivider(color = Slate800)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(modifier = Modifier.size(36.dp), shape = RoundedCornerShape(18.dp), color = Slate800, border = androidx.compose.foundation.BorderStroke(1.dp, Slate400.copy(alpha = .35f))) {
                                Box(contentAlignment = Alignment.Center) { Text(initials, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.labelLarge) }
                            }
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(displayName, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
                                Text(signedIn?.user?.email ?: "Konto użytkownika", color = Slate400, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        TextButton(
                            onClick = ::logout,
                            enabled = !isSigningOut,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text(if (isSigningOut) "Wylogowywanie…" else "Wyloguj się", modifier = Modifier.fillMaxWidth(), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        },
    ) {
        NavHost(navController, startDestination) {
            composable(AppDestination.LOGIN.route) {
                LoginScreenRoute(onNavigateToRegister = { navController.navigate(AppDestination.REGISTER.route) })
            }
            composable(AppDestination.REGISTER.route) {
                RegisterScreenRoute(onNavigateToLogin = { navController.popBackStack() })
            }
            mainScreenNavigation(
                navController = navController,
                userName = displayName,
                actions = MainScreenActions(
                    onOpenMenu = { scope.launch { drawerState.open() } },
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
                    onOpenMenu = { scope.launch { drawerState.open() } },
                    onAddTemplate = { navController.navigate(AppRoutes.templateEditor()) },
                    onEditTemplate = { id -> navController.navigate(AppRoutes.templateEditor(id)) },
                    onCopyTemplate = { id -> navController.navigate(AppRoutes.templateEditor(id, copy = true)) },
                    onStartExercise = ::startExercise,
                )
            }
            composable(AppDestination.HISTORY.route) {
                HistoryRoute(
                    onOpenMenu = { scope.launch { drawerState.open() } },
                    onOpenExercise = { id -> navController.navigate(AppRoutes.exerciseSummary(id)) },
                )
            }
            composable(AppDestination.STATISTICS.route) {
                StatisticsRoute(onOpenMenu = { scope.launch { drawerState.open() } })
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
                route = AppRoutes.exerciseSessionPattern,
                arguments = listOf(
                    navArgument(NavArgs.TEMPLATE_ID) { type = NavType.StringType },
                    navArgument(NavArgs.LEFT_DEVICE) { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument(NavArgs.RIGHT_DEVICE) { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument(NavArgs.SIDE_METHOD) { type = NavType.StringType; nullable = true; defaultValue = null },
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
                        navController.navigate(AppRoutes.exerciseSession(request.templateId, request.assignment)) {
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
                DeviceConnectionRoute(onOpenMenu = {}, onBack = { navController.popBackStack() })
            }
            composable(AppDestination.DEVICE_CONNECTION.route) { DeviceConnectionRoute(onOpenMenu = { scope.launch { drawerState.open() } }) }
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
