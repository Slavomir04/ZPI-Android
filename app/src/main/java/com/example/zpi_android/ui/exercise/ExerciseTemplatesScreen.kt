package com.example.zpi_android.ui.exercise

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.theme.*

@Composable
fun ExerciseTemplatesRoute(
    onOpenMenu: () -> Unit,
    viewModel: ExerciseTemplatesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ExerciseTemplatesScreen(
        state = state,
        onOpenMenu = onOpenMenu,
        onSelect = viewModel::selectTemplate,
        onEdit = viewModel::updateTemplate,
        onDelete = viewModel::deleteTemplate,
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ExerciseTemplatesScreen(
    state: ExerciseTemplatesUiState,
    onOpenMenu: () -> Unit,
    onSelect: (String) -> Unit,
    onEdit: (String, String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var editedTemplate by remember { mutableStateOf<ExerciseTemplateUiModel?>(null) }
    var deletedTemplate by remember { mutableStateOf<ExerciseTemplateUiModel?>(null) }
    var showAddInformation by remember { mutableStateOf(false) }
    var showStartInformation by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Slate950,
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = onOpenMenu) { Text("☰", color = Cyan400, style = MaterialTheme.typography.headlineSmall) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Slate950),
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Szablony ćwiczeń", style = MaterialTheme.typography.headlineMedium, color = Slate200, fontWeight = FontWeight.Black)
                Text("Wybierz zapisany protokół pomiaru lub zarządzaj szablonami.", color = Slate400, fontSize = 14.sp)
            }
            Button(onClick = { showAddInformation = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Dodaj szablon", fontWeight = FontWeight.Bold)
            }
            TemplatePanel {
                Text("Twoje szablony", color = Slate200, fontWeight = FontWeight.Bold)
                Text("Zapisane konfiguracje ćwiczeń", color = Slate500, fontSize = 12.sp)
                HorizontalDivider(color = Slate800, modifier = Modifier.padding(vertical = 8.dp))
                if (state.templates.isEmpty()) {
                    EmptyTemplates()
                } else {
                    state.templates.forEach { template ->
                        TemplateCard(
                            template = template,
                            selected = template.id == state.selectedTemplateId,
                            onSelect = { onSelect(template.id) },
                            onEdit = { editedTemplate = template },
                            onDelete = { deletedTemplate = template },
                        )
                    }
                }
            }
            Button(onClick = { showStartInformation = true }, enabled = state.selectedTemplateId != null, modifier = Modifier.fillMaxWidth()) {
                Text("Rozpocznij ćwiczenie")
            }
        }
    }

    if (showAddInformation) {
        AlertDialog(
            onDismissRequest = { showAddInformation = false },
            title = { Text("Dodawanie szablonu") },
            text = { Text("Formularz tworzenia szablonu zostanie dodany po ustaleniu jego wymaganych parametrów.") },
            confirmButton = { TextButton(onClick = { showAddInformation = false }) { Text("Rozumiem") } },
        )
    }
    if (showStartInformation) {
        AlertDialog(
            onDismissRequest = { showStartInformation = false },
            title = { Text("Szablon wybrany") },
            text = { Text("Ekran wykonywania ćwiczenia zostanie podłączony w kolejnym etapie.") },
            confirmButton = { TextButton(onClick = { showStartInformation = false }) { Text("Rozumiem") } },
        )
    }
    editedTemplate?.let { template ->
        EditTemplateDialog(
            template = template,
            onDismiss = { editedTemplate = null },
            onSave = { name, description ->
                onEdit(template.id, name, description)
                editedTemplate = null
            },
        )
    }
    deletedTemplate?.let { template ->
        AlertDialog(
            onDismissRequest = { deletedTemplate = null },
            title = { Text("Usunąć szablon?") },
            text = { Text("Szablon „${template.name}” zostanie usunięty.") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(template.id)
                    deletedTemplate = null
                }) { Text("Usuń", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deletedTemplate = null }) { Text("Anuluj") } },
        )
    }
}

@Composable
private fun TemplatePanel(content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Slate900),
        border = BorderStroke(1.dp, Slate800),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun EmptyTemplates() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("Brak szablonów ćwiczeń", color = Slate200, fontWeight = FontWeight.Bold)
        Text("Utworzone szablony będą wyświetlane w tym miejscu.", color = Slate400, fontSize = 13.sp)
    }
}

@Composable
private fun TemplateCard(
    template: ExerciseTemplateUiModel,
    selected: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
        colors = CardDefaults.cardColors(containerColor = Slate950),
        border = BorderStroke(1.dp, if (selected) Cyan400 else Slate800),
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected, onClick = onSelect)
                Column(Modifier.weight(1f)) {
                    Text(template.name, color = Slate200, fontWeight = FontWeight.Bold)
                    if (template.description.isNotBlank()) Text(template.description, color = Slate400, fontSize = 12.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onEdit, modifier = Modifier.weight(1f)) { Text("Edytuj") }
                OutlinedButton(onClick = onDelete, modifier = Modifier.weight(1f)) { Text("Usuń") }
            }
        }
    }
}

@Composable
private fun EditTemplateDialog(
    template: ExerciseTemplateUiModel,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var name by remember(template.id) { mutableStateOf(template.name) }
    var description by remember(template.id) { mutableStateOf(template.description) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edytuj szablon") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nazwa") }, singleLine = true)
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Opis") })
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, description) }, enabled = name.isNotBlank()) { Text("Zapisz") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anuluj") } },
    )
}
