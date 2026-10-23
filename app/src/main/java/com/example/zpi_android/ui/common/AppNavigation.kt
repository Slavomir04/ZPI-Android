package com.example.zpi_android.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.zpi_android.ui.auth.LoginScreenRoute
import com.example.zpi_android.ui.auth.RegisterScreenRoute
import com.example.zpi_android.ui.deviceconnection.DeviceConnectionRoute
import com.example.zpi_android.ui.exercise.ExerciseTemplatesRoute
import com.example.zpi_android.ui.mainscreen.MainScreenDestination
import com.example.zpi_android.ui.mainscreen.mainScreenNavigation
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate800
import com.example.zpi_android.ui.theme.Slate900
import kotlinx.coroutines.launch

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun AppNavigation(navController: NavHostController = rememberNavController()) {
    var userName by rememberSaveable { mutableStateOf("") }
    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val isAuthenticated = route != null && route != AppDestination.LOGIN.route && route != AppDestination.REGISTER.route
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val displayName = userName.ifBlank { "Użytkownik" }
    val initials = displayName.split(' ', '_').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }

    LaunchedEffect(Unit) {
        drawerState.snapTo(DrawerValue.Closed)
    }

    fun openHome(name: String) {
        userName = name.trim()
        scope.launch { drawerState.close() }
        navController.navigate(MainScreenDestination.DASHBOARD.route) {
            popUpTo(AppDestination.LOGIN.route) { inclusive = true }
            launchSingleTop = true
        }
    }
    fun navigateTo(destination: MainScreenDestination) {
        navController.navigate(destination.route) {
            popUpTo(AppDestination.MAINSCREEN.route) { inclusive = false }
            launchSingleTop = true
        }
    }
    fun logout() {
        userName = ""
        scope.launch {
            drawerState.close()
            navController.navigate(AppDestination.LOGIN.route) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = isAuthenticated,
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
                        MainScreenDestination.entries.forEach { item ->
                            val selected = route == item.route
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
                                    Text(stringResource(item.labelRes), color = if (selected) Cyan400 else Slate400, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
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
                                Text("Konto użytkownika", color = Slate400, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        TextButton(
                            onClick = ::logout,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text("Wyloguj się", modifier = Modifier.fillMaxWidth(), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        },
    ) {
        NavHost(navController, AppDestination.LOGIN.route) {
            composable(AppDestination.LOGIN.route) {
                LoginScreenRoute(
                    onLoginSuccess = ::openHome,
                    onNavigateToRegister = { navController.navigate(AppDestination.REGISTER.route) },
                )
            }
            composable(AppDestination.REGISTER.route) {
                RegisterScreenRoute(
                    onRegisterSuccess = ::openHome,
                    onNavigateToLogin = { navController.popBackStack() },
                )
            }
            mainScreenNavigation(navController, userName, onOpenMenu = { scope.launch { drawerState.open() } }, onOpenTemplates = { navController.navigate(AppDestination.EXERCISE_TEMPLATES.route) }, onOpenDevices = { navController.navigate(AppDestination.DEVICE_CONNECTION.route) })
            composable(AppDestination.EXERCISE_TEMPLATES.route) { ExerciseTemplatesRoute(onOpenMenu = { scope.launch { drawerState.open() } }) }
            composable(AppDestination.DEVICE_CONNECTION.route) { DeviceConnectionRoute(onOpenMenu = { scope.launch { drawerState.open() } }) }
        }
    }
}
