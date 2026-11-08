package com.example.zpi_android.data.recording

import android.content.Context
import com.example.zpi_android.data.ble.IBleSensorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.BufferedWriter
import java.io.File
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Stan nagrywania surowych próbek. */
data class RawRecordingState(
    /** Czy nagrywanie trwa. */
    val isRecording: Boolean = false,
    /** Etykieta bieżącego (albo ostatniego) nagrania – trafia do nazwy pliku. */
    val label: String = "",
    /** Czas nagrywania w ms. */
    val elapsedMs: Long = 0,
    /** Liczba zapisanych próbek na moduł. */
    val samplesPerDevice: Map<String, Int> = emptyMap(),
    /** Bieżący numer odcinka (kolumna `marker`). */
    val marker: Int = 0,
    /** Ostatnio zapisany plik; `null`, gdy jeszcze nic nie nagrano. */
    val lastFile: File? = null,
)

/**
 * Narzędzie deweloperskie: zapisuje wszystkie próbki z [IBleSensorManager.imuDataFlow] do pliku CSV ([RawSamplesCsv]).
 *
 * Singleton w zasięgu aplikacji, więc nagrywanie trwa także po wyjściu z ekranu urządzeń – można zacząć
 * nagranie, przejść do treningu, zrobić serię i wrócić, żeby je zatrzymać. Próbki idą prosto do pliku
 * (w pamięci nic się nie zbiera), więc długie nagrania nie obciążają pamięci.
 *
 * Pliki trafiają do `cache/recordings/` – stamtąd ekran udostępnia je przez FileProvider (mail, Dysk, komunikator).
 */
@Singleton
class RawSampleRecorder @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val sensors: IBleSensorManager,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(RawRecordingState())
    /** Stan nagrywania – aktualizowany kilka razy na sekundę. */
    val state: StateFlow<RawRecordingState> = _state.asStateFlow()

    private val mutex = Mutex()
    private var collectJob: Job? = null
    private var tickerJob: Job? = null
    private var writer: BufferedWriter? = null
    private var file: File? = null
    private var startedAtMs = 0L
    private val counts = ConcurrentHashMap<String, Int>()

    @Volatile
    private var marker = 0

    /** Zaczyna nowe nagranie z etykietą [label]. Nic nie robi, gdy nagrywanie już trwa. */
    suspend fun start(label: String) {
        mutex.withLock { startLocked(label) }
    }

    private suspend fun startLocked(label: String) {
        if (collectJob != null) return
        val cleanLabel = label.trim().ifEmpty { DEFAULT_LABEL }
        val now = OffsetDateTime.now()
        val target = withContext(Dispatchers.IO) {
            val directory = File(context.cacheDir, RECORDINGS_DIRECTORY).apply { mkdirs() }
            File(directory, "gimu_${cleanLabel.toFileNamePart()}_${now.format(FILE_TIME)}.csv")
        }
        val output = withContext(Dispatchers.IO) {
            target.bufferedWriter().also { out ->
                RawSamplesCsv.writeHeader(
                    out,
                    linkedMapOf(
                        "label" to cleanLabel,
                        "recorded_at" to now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                    ),
                )
            }
        }
        file = target
        writer = output
        marker = 0
        counts.clear()
        startedAtMs = System.currentTimeMillis()
        _state.value = RawRecordingState(isRecording = true, label = cleanLabel, lastFile = _state.value.lastFile)

        collectJob = scope.launch(Dispatchers.IO) {
            sensors.imuDataFlow.collect { sample ->
                output.write(RawSamplesCsv.line(sample, marker))
                output.write("\n")
                counts.merge(sample.deviceId, 1) { previous, added -> previous + added }
            }
        }
        tickerJob = scope.launch {
            while (isActive) {
                publishProgress()
                delay(TICK_MS)
            }
        }
    }

    /** Rozpoczyna kolejny odcinek nagrania (kolumna `marker` + 1). */
    fun nextMarker() {
        if (collectJob == null) return
        marker++
        publishProgress()
    }

    /** Kończy nagranie i zwraca zapisany plik; `null`, gdy nic nie nagrywano. */
    suspend fun stop(): File? = mutex.withLock {
        val job = collectJob ?: return@withLock null
        // Najpierw zatrzymujemy zbieranie, dopiero potem zamykamy plik – żadna próbka nie trafi do zamkniętego strumienia.
        job.cancelAndJoin()
        tickerJob?.cancelAndJoin()
        collectJob = null
        tickerJob = null
        withContext(Dispatchers.IO) { writer?.close() }
        writer = null
        val saved = file
        file = null
        _state.value = currentProgress().copy(isRecording = false, lastFile = saved)
        saved
    }

    private fun publishProgress() {
        if (collectJob == null) return
        _state.value = currentProgress()
    }

    private fun currentProgress(): RawRecordingState = _state.value.copy(
        elapsedMs = System.currentTimeMillis() - startedAtMs,
        samplesPerDevice = HashMap(counts),
        marker = marker,
    )

    private fun String.toFileNamePart(): String =
        lowercase().replace(Regex("[^a-z0-9ąćęłńóśźż_-]+"), "-").trim('-').ifEmpty { DEFAULT_LABEL }

    /** Stałe nagrywania. */
    companion object {
        /** Podkatalog `cacheDir` z nagraniami – musi zgadzać się z `res/xml/file_paths.xml`. */
        const val RECORDINGS_DIRECTORY = "recordings"
        private const val DEFAULT_LABEL = "nagranie"
        private const val TICK_MS = 250L
        private val FILE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
    }
}
