package com.example.zpi_android.ui.deviceconnection

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.zpi_android.ui.common.components.AppPanel
import com.example.zpi_android.ui.common.components.InfoChip
import com.example.zpi_android.ui.common.components.PanelTitle
import com.example.zpi_android.ui.theme.Cyan400
import com.example.zpi_android.ui.theme.Red400
import com.example.zpi_android.ui.theme.Slate200
import com.example.zpi_android.ui.theme.Slate400
import com.example.zpi_android.ui.theme.Slate900
import com.example.zpi_android.ui.theme.Slate950
import java.io.File

private val RecordingAccent = Color(0xFFFBBF24)

/** Panel nagrywania surowych próbek – z własnym ViewModelem, żeby ekran urządzeń nie musiał o nim wiedzieć. */
@Composable
fun RawRecordingRoute(viewModel: RawRecordingViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(state.fileToShare) {
        state.fileToShare?.let { file ->
            context.shareRecording(file)
            viewModel.onShareHandled()
        }
    }
    RawRecordingPanel(
        state = state,
        onSelectLabel = viewModel::onSelectLabel,
        onStart = viewModel::onStart,
        onMarker = viewModel::onMarker,
        onStopAndShare = viewModel::onStopAndShare,
        onShareLast = viewModel::onShareLast,
    )
}

/** Widok panelu nagrywania dla gotowego [RawRecordingUiState]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RawRecordingPanel(
    state: RawRecordingUiState,
    onSelectLabel: (String) -> Unit,
    onStart: () -> Unit,
    onMarker: () -> Unit,
    onStopAndShare: () -> Unit,
    onShareLast: () -> Unit,
) {
    val recorder = state.recorder
    AppPanel(borderColor = RecordingAccent.copy(alpha = 0.6f), contentSpacing = 10.dp) {
        PanelTitle(
            "Nagrywanie surowych próbek",
            "Narzędzie deweloperskie: zapisuje do CSV wszystko, co przysyłają połączone moduły. " +
                "Nagrywanie trwa też po przejściu do treningu.",
        )

        if (!recorder.isRecording) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RAW_RECORDING_LABELS.forEach { label ->
                    FilterChip(
                        selected = label == state.selectedLabel,
                        onClick = { onSelectLabel(label) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Slate900,
                            labelColor = Slate400,
                            selectedContainerColor = RecordingAccent.copy(alpha = 0.15f),
                            selectedLabelColor = RecordingAccent,
                        ),
                    )
                }
            }
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = RecordingAccent, contentColor = Slate950),
            ) {
                Text("● Nagrywaj „${state.selectedLabel}”", fontWeight = FontWeight.Bold)
            }
            recorder.lastFile?.let { file ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ostatnie: ${file.name}", color = Slate400, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = onShareLast) { Text("Udostępnij", color = Cyan400, fontSize = 13.sp) }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InfoChip("● ${formatElapsed(recorder.elapsedMs)}", accent = true)
                InfoChip("odcinek ${recorder.marker}")
                InfoChip(recorder.label)
            }
            if (recorder.samplesPerDevice.isEmpty()) {
                Text("Brak próbek – połącz moduł (prawdziwy albo symulowany).", color = Red400, fontSize = 13.sp)
            } else {
                recorder.samplesPerDevice.toSortedMap().forEach { (deviceId, count) ->
                    Text("$deviceId: $count próbek", color = Slate200, fontSize = 13.sp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onMarker, modifier = Modifier.weight(1f)) {
                    Text("Następny odcinek", color = RecordingAccent)
                }
                Button(
                    onClick = onStopAndShare,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = RecordingAccent, contentColor = Slate950),
                ) {
                    Text("Zatrzymaj i udostępnij", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun formatElapsed(ms: Long): String {
    val seconds = ms / 1_000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** Otwiera systemowy arkusz udostępniania z plikiem CSV (FileProvider – `res/xml/file_paths.xml`). */
private fun Context.shareRecording(file: File) {
    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, file.name)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        startActivity(Intent.createChooser(send, "Udostępnij nagranie").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (error: ActivityNotFoundException) {
        Toast.makeText(this, "Brak aplikacji do udostępnienia pliku", Toast.LENGTH_SHORT).show()
    }
}
