package com.example.zpi_android.ui.exercise

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.R
import com.example.zpi_android.ui.theme.ZpiandroidTheme

@Composable
fun SquatExerciseRoute(
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SquatViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    SquatExercise(
        uiState = uiState,
        onNext = viewModel::nextState,
        onExit = onExit,
        modifier = modifier,
    )
}

@Composable
fun SquatExercise(
    uiState: SquatUiState,
    onNext: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.squat_title),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(text = stringResource(R.string.squat_state, uiState.status.name))
            if (uiState.status != SquatUiStatus.DONE) {
                Button(onClick = onNext) {
                    Text(text = stringResource(R.string.exercise_next))
                }
            }
            Button(onClick = onExit) {
                Text(text = stringResource(R.string.exercise_back))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SquatExercisePreview() {
    ZpiandroidTheme {
        SquatExercise(
            uiState = SquatUiState(),
            onNext = {},
            onExit = {},
        )
    }
}
