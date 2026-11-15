package com.example.zpi_android.ui.exercise

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.zpi_android.ui.common.components.AppIcons
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.EmptyState
import com.example.zpi_android.ui.common.components.InfoChip
import com.example.zpi_android.ui.common.components.ScreenHeader
import com.example.zpi_android.ui.theme.*
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@Composable
fun ExerciseTemplatesRoute(
    onAddTemplate: () -> Unit,
    onEditTemplate: (String) -> Unit,
    onCopyTemplate: (String) -> Unit,
    /** Drugi argument: czy szablon wymaga przygotowania (symetria → dwa moduły, montaż, strony). */
    onStartExercise: (templateId: String, requiresSetup: Boolean) -> Unit,
    viewModel: ExerciseTemplatesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ExerciseTemplatesScreen(
        state = state,
        onAddTemplate = onAddTemplate,
        onQueryChange = viewModel::onQueryChange,
        onEdit = onEditTemplate,
        onCopy = onCopyTemplate,
        onDelete = viewModel::deleteTemplate,
        onStart = { item -> onStartExercise(item.template.id, item.requiresSetup) },
        onDismissError = viewModel::dismissError,
    )
}

@OptIn(ExperimentalTime::class)
@Composable
fun ExerciseTemplatesScreen(
    state: ExerciseTemplatesUiState,
    onAddTemplate: () -> Unit,
    onQueryChange: (String) -> Unit,
    onEdit: (String) -> Unit,
    onCopy: (String) -> Unit,
    onDelete: (String) -> Unit,
    onStart: (TemplateListItem) -> Unit,
    onDismissError: () -> Unit,
    now: Instant = Clock.System.now(),
) {
    // Stan czysto wizualny (który dialog jest otwarty) – zostaje w UI, nie w ViewModelu.
    var templateToDelete by remember { mutableStateOf<ExerciseTemplate?>(null) }

    Scaffold(containerColor = Slate950) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "search") { SearchField(state.query, onQueryChange) }

            item(key = "header") {
                ScreenHeader("Szablony ćwiczeń", "Ostatnio używane są na górze. Naciśnij ▶, aby rozpocząć ćwiczenie.")
            }

            state.errorMessage?.let { message ->
                item(key = "error") { ErrorBanner(message, onDismissError) }
            }
            if (!state.isSignedIn) {
                item(key = "sign-in") {
                    AppPanel(borderColor = Slate800, contentSpacing = 4.dp) {
                        Text("Nie jesteś zalogowany", color = Slate200, fontWeight = FontWeight.Bold)
                        Text("Zaloguj się, aby tworzyć własne szablony i zapisywać treningi.", color = Slate400, fontSize = 12.sp)
                    }
                }
            }

            item(key = "add-template") {
                Button(onClick = onAddTemplate, enabled = state.isSignedIn, modifier = Modifier.fillMaxWidth()) {
                    Text("+ Dodaj szablon", fontWeight = FontWeight.Bold)
                }
            }

            when {
                state.isLoading -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Cyan400)
                    }
                }
                state.totalCount == 0 -> item(key = "empty") {
                    AppPanel { EmptyState("Brak szablonów ćwiczeń", "Dodaj pierwszy szablon, aby rozpocząć trening.") }
                }
                state.items.isEmpty() -> item(key = "no-results") {
                    AppPanel { EmptyState("Brak wyników", "Żaden szablon nie pasuje do „${state.query.trim()}”.") }
                }
                else -> items(state.items, key = { it.template.id }) { item ->
                    TemplateCard(
                        item = item,
                        now = now,
                        onEdit = { onEdit(item.template.id) },
                        onCopy = { onCopy(item.template.id) },
                        onDelete = { templateToDelete = item.template },
                        onStart = { onStart(item) },
                    )
                }
            }
        }
    }

    templateToDelete?.let { template ->
        AppConfirmDialog(
            title = "Usunąć szablon?",
            // Repozytorium usuwa szablon razem z wykonanymi ćwiczeniami (deleteWithChildren), stąd ostrzeżenie o historii.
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

/** Pasek wyszukiwania – filtruje na bieżąco, bez przycisku „Szukaj”. */
@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Szukaj szablonu...", color = Slate500) },
        leadingIcon = { Icon(AppIcons.Search, contentDescription = null, tint = Slate400) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(AppIcons.Close, contentDescription = "Wyczyść wyszukiwanie", tint = Slate400)
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Cyan400,
            unfocusedBorderColor = Slate800,
            focusedTextColor = Slate200,
            unfocusedTextColor = Slate200,
            cursorColor = Cyan400,
            focusedContainerColor = Slate900,
            unfocusedContainerColor = Slate900,
        ),
    )
}

@Composable
private fun ErrorBanner(message: String, onDismiss: () -> Unit) {
    AppPanel(borderColor = Red400, contentSpacing = 4.dp) {
        Text(message, color = Red400, fontSize = 13.sp)
        TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("OK", color = Slate300) }
    }
}

/**
 * Karta szablonu: z lewej informacje, z prawej małe ikony (ołówek, kosz) i duży przycisk Play.
 * Szablon udostępniony trzeba najpierw skopiować – zamiast ołówka i kosza jest ikona kopii, a Play jest wyłączony.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalTime::class)
@Composable
private fun TemplateCard(
    item: TemplateListItem,
    now: Instant,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onStart: () -> Unit,
) {
    val template = item.template
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, Slate800),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 14.dp)) {
            Column(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(template.name, color = Slate200, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                template.description?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Slate400, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!item.isOwned) InfoChip("Udostępniony")
                    InfoChip(setsCountLabel(item.plan.sets.size))
                    item.plan.settings.labels().forEach { InfoChip(it, accent = true) }
                }
                Text(item.plan.sets.joinToString("  ·  ") { it.describe() }, color = Slate500, fontSize = 12.sp, lineHeight = 16.sp)
                Text(
                    item.usage?.let { "Ostatnio: ${formatLastRun(it.lastRunAt, now)} · wykonano ${timesLabel(it.runCount)}" }
                        ?: "Jeszcze nie wykonywano",
                    color = if (item.usage != null) Slate400 else Slate500,
                    fontSize = 12.sp,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Row {
                    if (item.isOwned) {
                        SmallIconAction(AppIcons.Edit, "Edytuj szablon", Slate400, onEdit)
                        SmallIconAction(AppIcons.Delete, "Usuń szablon", Red400.copy(alpha = 0.85f), onDelete)
                    } else {
                        SmallIconAction(AppIcons.ContentCopy, "Utwórz własną kopię", Slate400, onCopy)
                    }
                }
                Spacer(Modifier.height(12.dp))
                FilledIconButton(
                    onClick = onStart,
                    enabled = item.isOwned,
                    modifier = Modifier.padding(end = 6.dp).size(60.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Cyan400,
                        contentColor = Slate950,
                        disabledContainerColor = Slate800,
                        disabledContentColor = Slate500,
                    ),
                ) {
                    Icon(AppIcons.PlayArrow, contentDescription = "Rozpocznij ćwiczenie", modifier = Modifier.size(34.dp))
                }
            }
        }
    }
}

@Composable
private fun SmallIconAction(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tint: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalTime::class)
@Preview(showBackground = true, backgroundColor = 0xFF020617, heightDp = 900)
@Composable
private fun ExerciseTemplatesScreenPreview() {
    val now = Instant.fromEpochMilliseconds(1_790_000_000_000)
    val squat = ExerciseTemplate(
        id = "1",
        userId = "me",
        name = "Przysiad ze sztangą",
        description = "Tempo 3-1-1, pełny zakres",
        sequenceJson = TrainingPlan(
            sets = listOf(SetStep(8, 60.0), SetStep(8, 60.0), SetStep(6, 70.0)),
            settings = TrackingSettingsStep(pauseTracking = true, pauseThresholdMillis = 4_000, symmetryTracking = true),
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
        TemplateListItem(squat, squat.trainingPlan(), isOwned = true, usage = TemplateUsage(now, 4)),
        TemplateListItem(shared, shared.trainingPlan(), isOwned = false),
    )
    ZpiandroidTheme {
        ExerciseTemplatesScreen(
            state = ExerciseTemplatesUiState(isLoading = false, items = items, totalCount = 2, isSignedIn = true),
            onAddTemplate = {}, onQueryChange = {}, onEdit = {}, onCopy = {}, onDelete = {}, onStart = {}, onDismissError = {},
            now = now,
        )
    }
}
