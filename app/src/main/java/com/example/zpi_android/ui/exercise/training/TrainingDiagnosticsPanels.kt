package com.example.zpi_android.ui.exercise.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.zpi_android.data.diagnostics.SetRecording
import com.example.zpi_android.ui.common.charts.ChartColors
import com.example.zpi_android.ui.common.components.AppConfirmDialog
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.common.components.SwitchRow
import com.example.zpi_android.ui.exercise.formatPause
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate500

/** Recording of sets for diagnostics: the switch and the recordings kept on the phone. */
@Composable
internal fun DiagnosticsPanel(diagnostics: TrainingDiagnostics, actions: TrainingActions) {
    var confirmDelete by remember { mutableStateOf(false) }
    AppPanel(contentSpacing = 8.dp) {
        SwitchRow(
            title = "Nagrywaj serie do diagnostyki",
            subtitle = "Surowe dane modułów, fazy z detektora i zdarzenia serii trafiają do pliku na telefonie, który możesz udostępnić.",
            checked = diagnostics.recordSets,
            onCheckedChange = actions.onRecordSetsChange,
        )
        if (diagnostics.files.isNotEmpty()) {
            Text(
                "Nagrania na telefonie: ${diagnostics.files.size} · ${formatFileSize(diagnostics.filesSizeBytes)}",
                color = Slate400,
                fontSize = 12.sp,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { actions.onShareRecordings(diagnostics.files) }, modifier = Modifier.weight(1f)) {
                    Text("Udostępnij")
                }
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.weight(1f)) { Text("Usuń", color = Slate400) }
            }
        }
    }
    if (confirmDelete) {
        AppConfirmDialog(
            title = "Usunąć nagrania?",
            text = "Pliki nagrań znikną z telefonu. Zapisane serie i ich wyniki zostają.",
            confirmLabel = "Usuń nagrania",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                actions.onDeleteRecordings()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Recording of the last set with the phases its repetitions followed; very short movements are marked. */
@Composable
internal fun SetRecordingPanel(recording: SetRecording, actions: TrainingActions) {
    val spans = remember(recording) {
        val startMs = recording.setStartedAtMs
        val endMs = recording.setEndMs
        if (startMs == null || endMs == null) emptyList() else phaseSpans(recording.phases, startMs, endMs)
    }
    AppPanel(contentSpacing = 8.dp) {
        PanelTitle("Nagranie serii", "${recording.file.name} · ${formatFileSize(recording.sizeBytes)}")
        OutlinedButton(onClick = { actions.onShareRecordings(listOf(recording.file)) }, modifier = Modifier.fillMaxWidth()) {
            Text("Udostępnij nagranie")
        }
        if (spans.isNotEmpty()) {
            Text("Fazy z detektora: początek od startu serii · czas trwania", color = Slate500, fontSize = 12.sp)
            for (span in spans) {
                Text(
                    "${formatPause(span.startOffsetMs)}  ${phaseLabel(span.phase)} · ${formatPause(span.durationMs)}" +
                        (if (span.isSuspicious) " · podejrzanie krótko" else ""),
                    color = if (span.isSuspicious) ChartColors.Caution else Slate400,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String =
    if (bytes < 1_000_000) "%.0f kB".format(bytes / 1_000.0) else "%.1f MB".format(bytes / 1_000_000.0)
