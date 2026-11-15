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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import com.example.zpi_android.domain.device.Device
import com.example.zpi_android.domain.exercise.AdvancedTrackingSettings
import com.example.zpi_android.ui.exercise.advanced.PREVIEW_JSON
import com.example.zpi_android.ui.exercise.session.SetPreparation
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.BackTopBar
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.FormTextField
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.common.components.SwitchRow
import com.example.zpi_android.ui.theme.*

/**
 * Edytor szablonu ćwiczenia: nowy szablon, edycja własnego albo kopia udostępnionego.
 *
 * @param onOpenPreview otwarcie ekranu „Testuj ustawienia” z bieżącymi ustawieniami zaawansowanymi (JSON)
 * @param advancedResult ustawienia (JSON) zwrócone z ekranu „Testuj ustawienia” albo `null`
 * @param onAdvancedResultConsumed wywoływane po przejęciu [advancedResult] – nawigacja czyści wynik
 */
@Composable
fun TemplateEditorRoute(
    onClose: () -> Unit,
    onOpenPreview: (settingsJson: String) -> Unit = {},
    advancedResult: String? = null,
    onAdvancedResultConsumed: () -> Unit = {},
    viewModel: TemplateEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // Wynik z „Testuj ustawienia” przychodzi przez nawigację; przejmujemy go raz i czyścimy.
    LaunchedEffect(advancedResult) {
        val json = advancedResult ?: return@LaunchedEffect
        runCatching { PREVIEW_JSON.decodeFromString(AdvancedTrackingSettings.serializer(), json) }
            .getOrNull()
            ?.let { viewModel.onAction(TemplateEditorAction.AdvancedSettingsChanged(it)) }
        onAdvancedResultConsumed()
    }

    // Zdarzenie jednorazowe „zapisano → wróć”: ViewModel ustawia flagę w stanie, a ekran na nią reaguje.
    // Dzięki temu ViewModel nie musi znać nawigacji, a efekt odpali się dokładnie raz.
    LaunchedEffect(state.isSaved) {
        if (state.isSaved) onClose()
    }

    TemplateEditorScreen(
        state = state,
        onAction = viewModel::onAction,
        onBack = onClose,
        onOpenPreview = { onOpenPreview(PREVIEW_JSON.encodeToString(AdvancedTrackingSettings.serializer(), state.advanced)) },
    )
}

/** Widok edytora dla gotowego [TemplateEditorUiState]. */
@Composable
fun TemplateEditorScreen(
    state: TemplateEditorUiState,
    onAction: (TemplateEditorAction) -> Unit,
    onBack: () -> Unit,
    onOpenPreview: () -> Unit = {},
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

            else -> EditorForm(state, onAction, onOpenPreview, Modifier.padding(padding))
        }
    }
}

@Composable
private fun EditorForm(
    state: TemplateEditorUiState,
    onAction: (TemplateEditorAction) -> Unit,
    onOpenPreview: () -> Unit,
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

        // --- Podstawowe informacje ---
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

        // --- Serie ---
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

        // --- Mierzone parametry ---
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
            // Opcje pauzy pojawiają się (z animacją) tylko wtedy, gdy pomiar pauzy jest włączony.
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
                // Użytkownik od razu wie, czego potrzebuje do takiego ćwiczenia.
                subtitle = "Pomiar symetrii wymaga dwóch aktywnych urządzeń GIMU.",
                checked = state.symmetryTracking,
                onCheckedChange = { onAction(TemplateEditorAction.SymmetryTrackingToggled(it)) },
            )
            AnimatedVisibility(visible = state.symmetryTracking) {
                Text(
                    "Na podglądzie na żywo speedometer zastąpią dwa słupki (Lewe / Prawe) i poziomica symetrii.",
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
        }

        // --- Przygotowanie serii ---
        PreparationPanel(
            countdownSeconds = state.prepCountdownSeconds,
            sounds = state.preparationSounds,
            onCountdownChange = { onAction(TemplateEditorAction.PrepCountdownChanged(it)) },
            onSoundsChange = { onAction(TemplateEditorAction.PreparationSoundsToggled(it)) },
        )

        // --- Ustawienia zaawansowane ---
        AdvancedSettingsPanel(
            settings = state.advanced,
            onOpenPreview = onOpenPreview,
            onReset = { onAction(TemplateEditorAction.ResetAdvancedSettings) },
        )

        // --- Moduły pomiarowe ---
        DevicesPanel(state.availableDevices, state.selectedDeviceIds) { id, selected ->
            onAction(TemplateEditorAction.DeviceToggled(id, selected))
        }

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

/**
 * Odliczanie przed serią (czas na wyjęcie i ustawienie sztangi) i sygnały przygotowania.
 * Kalibracja w bezruchu jest zawsze – tu wybiera się tylko, ile czasu ma ją poprzedzać.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreparationPanel(
    countdownSeconds: Int,
    sounds: Boolean,
    onCountdownChange: (Int) -> Unit,
    onSoundsChange: (Boolean) -> Unit,
) {
    AppPanel(contentSpacing = 8.dp) {
        PanelTitle("Przygotowanie serii", "Przed każdą serią: odliczanie, potem kilka sekund bezruchu na kalibrację")
        Text("Odliczanie przed serią", color = Slate300, fontSize = 13.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SetPreparation.COUNTDOWN_OPTIONS_SECONDS.forEach { option ->
                FilterChip(
                    selected = option == countdownSeconds,
                    onClick = { onCountdownChange(option) },
                    label = { Text(if (option == 0) "Bez odliczania" else "$option s") },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Slate900,
                        labelColor = Slate400,
                        selectedContainerColor = Cyan400.copy(alpha = 0.15f),
                        selectedLabelColor = Cyan400,
                    ),
                )
            }
        }
        Text(
            "Czas na wyjęcie i ustawienie sztangi. Odliczanie można pominąć w trakcie treningu.",
            color = Slate500,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
        HorizontalDivider(color = Slate800)
        SwitchRow(
            title = "Sygnały dźwiękowe",
            subtitle = "Piknięcia odliczania oraz początek i koniec kalibracji",
            checked = sounds,
            onCheckedChange = onSoundsChange,
        )
    }
}

/**
 * Skrót ustawień zaawansowanych: czy są domyślne, przejście do „Testuj ustawienia” i przywrócenie domyślnych.
 * Same suwaki są na osobnym ekranie, bo bez podglądu na żywo trudno ocenić skutek zmiany.
 */
@Composable
private fun AdvancedSettingsPanel(
    settings: AdvancedTrackingSettings,
    onOpenPreview: () -> Unit,
    onReset: () -> Unit,
) {
    AppPanel(contentSpacing = 8.dp) {
        PanelTitle("Ustawienia zaawansowane", "Czułość wykrywania bezruchu, powtórzeń i pomiaru prędkości")
        Text(
            if (settings.isDefault) "Domyślne" else "Zmienione (${settings.changedCount})",
            color = if (settings.isDefault) Slate400 else Cyan400,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onOpenPreview, modifier = Modifier.weight(1f)) {
                Text("Dostosuj i testuj", color = Slate200)
            }
            if (!settings.isDefault) {
                TextButton(onClick = onReset) { Text("Przywróć domyślne", color = Slate300) }
            }
        }
    }
}

/** Przypisanie modułów pomiarowych (z bazy) do szablonu. */
@Composable
private fun DevicesPanel(
    devices: List<Device>,
    selectedIds: Set<String>,
    onToggle: (String, Boolean) -> Unit,
) {
    AppPanel(contentSpacing = 8.dp) {
        PanelTitle("Moduły pomiarowe", "Czujniki wymagane do wykonania ćwiczenia (opcjonalnie)")
        if (devices.isEmpty()) {
            Text("Brak zarejestrowanych modułów w bazie.", color = Slate500, fontSize = 12.sp)
        } else {
            devices.forEachIndexed { index, device ->
                if (index > 0) HorizontalDivider(color = Slate800)
                SwitchRow(
                    title = device.name,
                    subtitle = "Firmware ${device.firmwareVersion}",
                    checked = device.id in selectedIds,
                    onCheckedChange = { onToggle(device.id, it) },
                )
            }
        }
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
                availableDevices = listOf(Device("d1", "Moduł lewy", "1.0.2"), Device("d2", "Moduł prawy", "1.0.2")),
                selectedDeviceIds = setOf("d1"),
            ),
            onAction = {},
            onBack = {},
        )
    }
}
