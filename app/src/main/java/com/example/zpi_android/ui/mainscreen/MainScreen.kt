package com.example.zpi_android.ui.mainscreen

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.R
import com.example.zpi_android.ui.exercise.Exercies
import com.example.zpi_android.ui.theme.ZpiandroidTheme

@Composable
fun MainScreenRoute(
    currentDestination: MainScreenDestination,
    onNavigate: (MainScreenDestination) -> Unit,
    onOpenExercise: (Exercies) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainScreenViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    MainScreen(
        uiState = uiState,
        currentDestination = currentDestination,
        onNavigate = onNavigate,
        onOpenExercise = onOpenExercise,
        modifier = modifier,
    )
}

@Composable
fun MainScreen(
    uiState: MainScreenUiState,
    currentDestination: MainScreenDestination,
    onNavigate: (MainScreenDestination) -> Unit,
    onOpenExercise: (Exercies) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationSuiteScaffold(
        modifier = modifier.fillMaxSize(),
        navigationSuiteItems = {
            MainScreenDestination.entries.forEach { destination ->
                item(
                    icon = {
                        Icon(
                            painter = painterResource(destination.iconRes),
                            contentDescription = stringResource(destination.labelRes),
                        )
                    },
                    label = { Text(stringResource(destination.labelRes)) },
                    selected = destination == currentDestination,
                    onClick = { onNavigate(destination) },
                )
            }
        },
    ) {
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
            val contentModifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)

            when (currentDestination) {
                MainScreenDestination.HOME -> HomeContent(uiState, contentModifier)
                MainScreenDestination.FAVORITES -> FavoritesContent(
                    onOpenExercise = onOpenExercise,
                    modifier = contentModifier,
                )
                MainScreenDestination.PROFILE -> PlaceholderScreen(
                    textRes = R.string.profile_placeholder,
                    modifier = contentModifier,
                )
            }
        }
    }
}

@Composable
private fun HomeContent(
    uiState: MainScreenUiState,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.main_screen_title),
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = stringResource(R.string.main_screen_greeting, uiState.name),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun FavoritesContent(
    onOpenExercise: (Exercies) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = stringResource(R.string.favorites_placeholder))
        Exercies.entries.forEach { exercise ->
            Button(onClick = { onOpenExercise(exercise) }) {
                Text(
                    text = stringResource(
                        R.string.favorites_open_exercise,
                        stringResource(exercise.labelRes),
                    ),
                )
            }
        }
    }
}

@Composable
private fun PlaceholderScreen(
    @StringRes textRes: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Text(text = stringResource(textRes))
    }
}

@Preview(showBackground = true)
@Composable
private fun MainScreenPreview() {
    ZpiandroidTheme {
        MainScreen(
            uiState = MainScreenUiState(),
            currentDestination = MainScreenDestination.HOME,
            onNavigate = {},
            onOpenExercise = {},
        )
    }
}
