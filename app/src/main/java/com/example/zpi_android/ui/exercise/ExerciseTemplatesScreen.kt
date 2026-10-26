package com.example.zpi_android.ui.exercise

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.SetStep
import com.example.zpi_android.domain.exercise.TrackingSettingsStep
import com.example.zpi_android.domain.exercise.TrainingPlan
import com.example.zpi_android.domain.exercise.trainingPlan
import com.example.zpi_android.ui.common.components.AppConfirmDialog
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.InfoChip
import com.example.zpi_android.ui.common.components.MenuTopBar
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.theme.*
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@Composable
fun ExerciseTemplatesRoute(
    onOpenMenu: () -> Unit,
    onAddTemplate: () -> Unit,
    onEditTemplate: (String) -> Unit,
    onCopyTemplate: (String) -> Unit,
    onStartExercise: (String) -> Unit,
    viewModel: ExerciseTemplatesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ExerciseTemplatesScreen(
        state = state,
        onOpenMenu = onOpenMenu,
        onAddTemplate = onAddTemplate,
        onSelect = viewModel::selectTemplate,
        onEdit = onEditTemplate,
        onCopy = onCopyTemplate,
        onDelete = viewModel::deleteTemplate,
        onStart = onStartExercise,
        onDismissError = viewModel::dismissError,
    )
}

@Composable
fun ExerciseTemplatesScreen(
    state: ExerciseTemplatesUiState,
    onOpenMenu: () -> Unit,
    onAddTemplate: () -> Unit,
    onSelect: (String) -> Unit,
    onEdit: (String) -> Unit,
    onCopy: (String) -> Unit,
    onDelete: (String) -> Unit,
    onStart: (String) -> Unit,
    onDismissError: () -> Unit,
) {
    // Stan czysto wizualny (który dialog jest otwarty) – zostaje w UI, nie w ViewModelu.
    var templateToDelete by remember { mutableStateOf<ExerciseTemplate?>(null) }

    Scaffold(containerColor = Slate950, topBar = { MenuTopBar(onOpenMenu) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader("Szablony ćwiczeń", "Wybierz zapisany protokół pomiaru lub zarządzaj szablonami.")

            state.errorMessage?.let { message -> ErrorBanner(message, onDismissError) }
            if (!state.isSignedIn) {
                AppPanel(borderColor = Slate800, contentSpacing = 4.dp) {
                    Text("Nie jesteś zalogowany", color = Slate200, fontWeight = FontWeight.Bold)
                    Text("Zaloguj się, aby tworzyć własne szablony i zapisywać treningi.", color = Slate400, fontSize = 12.sp)
                }
            }

            Button(onClick = onAddTemplate, enabled = state.isSignedIn, modifier = Modifier.fillMaxWidth()) {
                Text("+ Dodaj szablon", fontWeight = FontWeight.Bold)
            }

            AppPanel(contentSpacing = 10.dp) {
                PanelTitle("Twoje szablony", "Własne oraz udostępnione konfiguracje ćwiczeń")
                HorizontalDivider(color = Slate800, modifier = Modifier.padding(vertical = 4.dp))
                when {
                    state.isLoading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Cyan400)
                    }
                    state.items.isEmpty() -> EmptyState("Brak szablonów ćwiczeń", "Dodaj pierwszy szablon, aby rozpocząć trening.")
                    else -> state.items.forEach { item ->
                        // key() pozwala Compose rozpoznać kartę po id, a nie po pozycji na liście.
                        key(item.template.id) {
                            TemplateCard(
                                item = item,
                                selected = item.template.id == state.selectedTemplateId,
                                onSelect = { onSelect(item.template.id) },
                                onEdit = { onEdit(item.template.id) },
                                onCopy = { onCopy(item.template.id) },
                                onDelete = { templateToDelete = item.template },
                            )
                        }
                    }
                }
            }

            val selected = state.selectedItem
            Button(
                onClick = { if (selected != null) onStart(selected.template.id) },
                enabled = selected?.isOwned == true,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    when {
                        selected == null -> "Zaznacz szablon, aby rozpocząć"
                        !selected.isOwned -> "Utwórz kopię, aby rozpocząć"
                        else -> "Rozpocznij ćwiczenie"
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }

    templateToDelete?.let { template ->
        AppConfirmDialog(
            title = "Usunąć szablon?",
            // Repozytorium usuwa razem z szablonem wszystkie wykonane na nim treningi (deleteWithChildren).
            text = "Szablon „${template.name}” zostanie usunięty razem z historią treningów wykonanych na jego podstawie.",
            confirmLabel = "Usuń",
            destructive = true,
            onConfirm = {
                onDelete(template.id)
                templateToDelete = null
            },
            onDismiss = { templateToDelete = null },
        )
    }
}

@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
        Text(message, color = Red400, fontSize = 13.sp)
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("OK", color = Slate300) }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun TemplateCard(
    item: TemplateListItem,
    selected: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val template = item.template
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
        colors = CardDefaults.cardColors(containerColor = Slate950),
        border = BorderStroke(1.dp, if (selected) Cyan400 else Slate800),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = selected,
                    onClick = onSelect,
                    colors = RadioButtonDefaults.colors(selectedColor = Cyan400, unselectedColor = Slate500),
                )
                Column(Modifier.weight(1f)) {
                    Text(template.name, color = Slate200, fontWeight = FontWeight.Bold)
                    template.description?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = Slate400, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!item.isOwned) InfoChip("Udostępniony")
                InfoChip(setsCountLabel(item.plan.sets.size))
                item.plan.settings.labels().forEach { InfoChip(it, accent = true) }
                template.requiredDevices.forEach { InfoChip(it.name) }
            }
            Text(
                item.plan.sets.joinToString("  ·  ") { it.describe() },
                color = Slate500,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.isOwned) {
                    OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("Edytuj") }
                    OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) { Text("Usuń", color = Red400) }
                } else {
                    OutlinedButton(onClick = onCopy, modifier = Modifier.fillMaxWidth()) { Text("Utwórz własną kopię") }
                }
            }
        }
    }
}

@OptIn(ExperimentalTime::class)
@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 900)
@Composable
private fun ExerciseTemplatesScreenPreview() {
    val now = Instant.fromEpochMilliseconds(0)
    val squat = ExerciseTemplate(
        id = "1",
        userId = "me",
        name = "Przysiad ze sztangą",
        description = "Tempo 3-1-1, pełny zakres",
        sequenceJson = TrainingPlan(
            sets = listOf(SetStep(8, 60.0), SetStep(8, 60.0), SetStep(6, 70.0)),
            settings = TrackingSettingsStep(pauseTracking = true, pauseThresholdMillis = 4_000),
        ).toSequence(),
        createdAt = now,
    )
    val shared = ExerciseTemplate(
        id = "2",
        name = "Wyskoki z przysiadu",
        sequenceJson = TrainingPlan(sets = listOf(SetStep(reps = 10), SetStep(reps = 10))).toSequence(),
        createdAt = now,
    )
    val items = listOf(
        TemplateListItem(squat, squat.trainingPlan(), isOwned = true),
        TemplateListItem(shared, shared.trainingPlan(), isOwned = false),
    )
    ZpiandroidTheme {
        ExerciseTemplatesScreen(
            state = ExerciseTemplatesUiState(isLoading = false, items = items, selectedTemplateId = "1", isSignedIn = true),
            onOpenMenu = {}, onAddTemplate = {}, onSelect = {}, onEdit = {}, onCopy = {}, onDelete = {}, onStart = {}, onDismissError = {},
        )
    }
}
