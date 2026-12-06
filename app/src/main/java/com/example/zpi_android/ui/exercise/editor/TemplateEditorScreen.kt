package com.example.zpi_android.ui.exercise.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.ChoiceChips
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.FormTextField
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.common.components.SwitchRow
import com.example.zpi_android.ui.theme.*

@Composable
fun TemplateEditorRoute(
    onClose: () -> Unit,
    viewModel: TemplateEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(state.isSaved) {
        if (state.isSaved) onClose()
    }

    TemplateEditorScreen(
        state = state,
        onAction = viewModel::onAction,
        onBack = onClose,
    )
}

@Composable
fun TemplateEditorScreen(
    state: TemplateEditorUiState,
    onAction: (TemplateEditorAction) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(containerColor = Slate950, topBar = { BackTopBar(onBack) }) { padding ->
        when {
            state.isLoading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Cyan400)
            }

            state.notFound -> Column(
                Modifier.fillMaxSize().padding(padding).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                EmptyState("Nie znaleziono szablonu", "Mógł zostać usunięty. Wróć do listy szablonów.")
                OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Wróć") }
            }

            else -> EditorForm(state, onAction, Modifier.padding(padding))
        }
    }
}

@Composable
private fun EditorForm(
    state: TemplateEditorUiState,
    onAction: (TemplateEditorAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().imePadding().padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ScreenHeader(
            title = when (state.mode) {
                EditorMode.NEW -> "Nowy szablon"
                EditorMode.EDIT -> "Edytuj szablon"
                EditorMode.COPY -> "Kopia szablonu"
            },
            subtitle = if (state.mode == EditorMode.COPY) {
                "Zapiszesz własną kopię – oryginał pozostanie bez zmian."
            } else {
                "Ustal plan serii i parametry ruchu mierzone podczas ćwiczenia."
            },
        )

        if (!state.isSignedIn) {
            AppPanel(contentSpacing = 4.dp) {
                Text("Nie jesteś zalogowany", color = Slate200, fontWeight = FontWeight.Bold)
                Text("Szablon można zapisać tylko po zalogowaniu.", color = Slate400, fontSize = 12.sp)
            }
        }

        AppPanel {
            PanelTitle("Podstawowe informacje", "Nazwa będzie widoczna na liście szablonów")
            FormTextField(
                label = "Nazwa ćwiczenia",
                value = state.name,
                onValueChange = { onAction(TemplateEditorAction.NameChanged(it)) },
                placeholder = "np. Przysiad ze sztangą",
                errorText = state.nameError,
            )
            FormTextField(
                label = "Opis (opcjonalnie)",
                value = state.description,
                onValueChange = { onAction(TemplateEditorAction.DescriptionChanged(it)) },
                placeholder = "np. Tempo 3-1-1, pełny zakres ruchu",
                singleLine = false,
            )
        }

        AppPanel {
            PanelTitle("Serie", "Liczba powtórzeń i ciężar są opcjonalne")
            state.sets.forEachIndexed { index, set ->
                key(set.key) {
                    SetRow(
                        number = index + 1,
                        set = set,
                        canRemove = state.canRemoveSet,
                        onRepsChange = { onAction(TemplateEditorAction.RepsChanged(set.key, it)) },
                        onWeightChange = { onAction(TemplateEditorAction.WeightChanged(set.key, it)) },
                        onRemove = { onAction(TemplateEditorAction.RemoveSet(set.key)) },
                    )
                }
            }
            if (state.hasSetErrors) {
                Text("Popraw zaznaczone pola: powtórzenia 1–999, ciężar 0–999 kg.", color = Red400, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = { onAction(TemplateEditorAction.AddSet) },
                enabled = state.canAddSet,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("+ Dodaj serię")
            }
        }

        AppPanel(contentSpacing = 8.dp) {
            PanelTitle("Mierzone parametry", "Od wyboru zależy wygląd podglądu na żywo w trakcie serii")
            SwitchRow(
                title = "Prędkość i dynamika ruchu",
                subtitle = "Prędkość sztangi na wskaźniku w trakcie serii, prędkość powtórzeń w podsumowaniu",
                checked = state.movementDynamics,
                onCheckedChange = { onAction(TemplateEditorAction.MovementDynamicsToggled(it)) },
            )
            HorizontalDivider(color = Slate800)
            SwitchRow(
                title = "Liczenie powtórzeń",
                subtitle = "Automatyczne wykrywanie kolejnych powtórzeń",
                checked = state.repCounting,
                onCheckedChange = { onAction(TemplateEditorAction.RepCountingToggled(it)) },
            )
            HorizontalDivider(color = Slate800)
            SwitchRow(
                title = "Pomiar czasu pauzy",
                subtitle = "Stoper uruchamiany po wykryciu pauzy w ruchu",
                checked = state.pauseTracking,
                onCheckedChange = { onAction(TemplateEditorAction.PauseTrackingToggled(it)) },
            )
            AnimatedVisibility(visible = state.pauseTracking) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FormTextField(
                        label = "Próg pauzy",
                        value = state.pauseThresholdSeconds,
                        onValueChange = { onAction(TemplateEditorAction.PauseThresholdChanged(it)) },
                        placeholder = "5",
                        errorText = state.pauseThresholdError,
                        helperText = "Po tym czasie stoper pauzy zacznie mrugać na czerwono",
                        keyboardType = KeyboardType.Number,
                        suffix = "s",
                    )
                    SwitchRow(
                        title = "Powiadomienie dźwiękowe",
                        subtitle = "Sygnał po przekroczeniu progu pauzy",
                        checked = state.pauseSoundAlert,
                        onCheckedChange = { onAction(TemplateEditorAction.PauseSoundToggled(it)) },
                    )
                }
            }
            HorizontalDivider(color = Slate800)
            SwitchRow(
                title = "Pomiar symetrii",
                subtitle = "Przechył sztangi w każdym powtórzeniu, z jednego modułu.",
                checked = state.symmetryTracking,
                onCheckedChange = { onAction(TemplateEditorAction.SymmetryTrackingToggled(it)) },
            )
            AnimatedVisibility(visible = state.symmetryTracking) {
                Text(
                    "Wystarczy jeden moduł założony jak w instrukcji montażu. Na podglądzie na żywo pod speedometrem pojawi się " +
                        "poziomica z przechyłem sztangi i wynikiem ostatniego powtórzenia – to wynik testowy.",
                    color = Slate500,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            AnimatedVisibility(visible = state.symmetryTracking && !state.repCounting) {
                Text(
                    "Symetria jest liczona dla każdego powtórzenia, więc powtórzenia będą wykrywane w tle, choć licznik pozostanie ukryty.",
                    color = Slate500,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
            state.measurementError?.let { Text(it, color = Red400, fontSize = 12.sp) }
            HorizontalDivider(color = Slate800)
            Text(
                "Wymagany 1 moduł pomiarowy – drugi połączony moduł będzie zapasowy.",
                color = Slate400,
                fontSize = 12.sp,
            )
        }

        PreparationPanel(state, onAction)

        if (state.preservedStepCount > 0) {
            Text(
                "Szablon zawiera też ${state.preservedStepCount} kroków sekwencji ruchu – zostaną zachowane bez zmian.",
                color = Slate500,
                fontSize = 12.sp,
            )
        }

        state.saveError?.let { message ->
            AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
                Text(message, color = Red400, fontSize = 13.sp)
                TextButton(onClick = { onAction(TemplateEditorAction.DismissSaveError) }, modifier = Modifier.align(Alignment.End)) {
                    Text("OK", color = Slate300)
                }
            }
        }

        Button(
            onClick = { onAction(TemplateEditorAction.Save) },
            enabled = !state.isSaving && state.isSignedIn,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (state.isSaving) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Text(if (state.mode == EditorMode.COPY) "Zapisz kopię" else "Zapisz szablon", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PreparationPanel(state: TemplateEditorUiState, onAction: (TemplateEditorAction) -> Unit) {
    AppPanel(contentSpacing = 8.dp) {
        PanelTitle("Przygotowanie serii", "Czas na podejście do sztangi przed kalibracją i startem serii")
        ChoiceChips(
            options = TemplateEditorUiState.PREP_COUNTDOWN_OPTIONS,
            selected = state.prepCountdownSeconds,
            label = { if (it == 0) "Bez odliczania" else "$it s" },
            onSelect = { onAction(TemplateEditorAction.PrepCountdownChanged(it)) },
        )
        HorizontalDivider(color = Slate800)
        SwitchRow(
            title = "Sygnały dźwiękowe",
            subtitle = "Odliczanie, początek kalibracji i start serii",
            checked = state.preparationSounds,
            onCheckedChange = { onAction(TemplateEditorAction.PreparationSoundsToggled(it)) },
        )
    }
}

@Composable
private fun SetRow(
    number: Int,
    set: SetDraft,
    canRemove: Boolean,
    onRepsChange: (String) -> Unit,
    onWeightChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            modifier = Modifier.size(width = 34.dp, height = 56.dp),
            color = Cyan400.copy(alpha = 0.12f),
            shape = RoundedCornerShape(10.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("$number", color = Cyan400, fontWeight = FontWeight.Black)
            }
        }
        FormTextField(
            label = "Powt.",
            value = set.reps,
            onValueChange = onRepsChange,
            modifier = Modifier.weight(1f),
            placeholder = "—",
            isError = set.repsError,
            keyboardType = KeyboardType.Number,
        )
        FormTextField(
            label = "Ciężar",
            value = set.weight,
            onValueChange = onWeightChange,
            modifier = Modifier.weight(1f),
            placeholder = "—",
            isError = set.weightError,
            keyboardType = KeyboardType.Decimal,
            suffix = "kg",
        )
        IconButton(onClick = onRemove, enabled = canRemove, modifier = Modifier.padding(bottom = 4.dp)) {
            Text("×", color = if (canRemove) Slate400 else Slate800, fontSize = 22.sp)
        }
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 1600)
@Composable
private fun TemplateEditorScreenPreview() {
    ZpiandroidTheme {
        TemplateEditorScreen(
            state = TemplateEditorUiState(
                name = "Przysiad ze sztangą",
                sets = listOf(
                    SetDraft(key = 0, reps = "8", weight = "60"),
                    SetDraft(key = 1, reps = "8", weight = "62,5"),
                    SetDraft(key = 2),
                ),
                pauseTracking = true,
                prepCountdownSeconds = 10,
            ),
            onAction = {},
            onBack = {},
        )
    }
}
