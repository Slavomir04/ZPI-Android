package com.example.zpi_android.data.exercise

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseHistoryCounts
import com.example.zpi_android.domain.exercise.ExerciseHistoryItem
import com.example.zpi_android.domain.exercise.ExerciseHistoryPage
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.IExerciseRepository
import javax.inject.Inject
import javax.inject.Singleton
import java.text.Normalizer
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Jeden wykonany trening tak, jak widzą go Historia, Statystyki, Start i podsumowanie.
 *
 * Nie zastępuje [Exercise] – to jego lekki widok z już dołączonym wynikiem, niezależny od tego,
 * skąd wynik pochodzi (baza, pamięć bieżącego uruchomienia albo generator danych testowych).
 */
data class HistoryEntry(
    /** Identyfikator ćwiczenia (EXERCISE.id albo identyfikator z generatora danych testowych). */
    val exerciseId: String,
    /** Nazwa treningu wyświetlana na listach. */
    val name: String,
    /** Identyfikator szablonu, na którym wykonano trening. */
    val templateId: String,
    /** Początek treningu (ms od epoki Unix). */
    val startedAtEpochMs: Long,
    /** `null` = trening bez wiersza w bazie (generator danych testowych albo wynik, którego baza jeszcze nie zwróciła). */
    val status: Exercise.Status?,
    /** Szablon został (miękko) usunięty – trening zostaje w historii, ale nie da się go powtórzyć. */
    val templateDeleted: Boolean = false,
    /** `null` = trening zapisany bez wyników. */
    val result: ExerciseResult?,
    /** Trening z generatora danych testowych – istnieje tylko w pamięci, nigdy w bazie. */
    val isGenerated: Boolean = false,
) {
    /** Dane testowe: generator albo trening na symulowanych modułach. UI zawsze oznacza je „SYMULACJA”. */
    val isSimulated: Boolean get() = isGenerated || result?.simulated == true
}

/** Fragment historii przygotowany dla paginowanego ekranu. */
data class HistoryEntriesPage(
    val entries: List<HistoryEntry>,
    val hasMore: Boolean,
)

/** Czy trening ma sens na listach Historii, Startu i Statystyk. */
fun HistoryEntry.isVisibleInHistory(): Boolean {
    val result = result ?: return status == Exercise.Status.FINISHED
    return result.sets.isNotEmpty()
}

/**
 * Źródło historii treningów dla całego UI – łączy trzy miejsca, w których mogą leżeć wyniki:
 *
 * 1. [IExerciseRepository] – lekkie wiersze EXERCISE (bez DATA, sekwencji szablonu i urządzeń),
 * 2. [RecentExerciseResults] – wyniki z bieżącego uruchomienia
 *    (wynik z pamięci ma pierwszeństwo – jest najświeższy, np. korekta, której zapis jeszcze trwa),
 * 3. [SimulatedHistoryStore] – treningi z generatora danych testowych (tylko build deweloperski, tylko w pamięci).
 */
@OptIn(ExperimentalTime::class)
@Singleton
class ExerciseHistory @Inject constructor(
    private val exercises: IExerciseRepository,
    private val recentResults: RecentExerciseResults,
    private val generated: SimulatedHistoryStore,
) {

    /** Wszystkie treningi, od najnowszego. Błąd odczytu bazy przechodzi dalej – obsługuje go ViewModel. */
    fun observeAll(): Flow<List<HistoryEntry>> =
        combine(exercises.observeHistoryItems(), recentResults.observeAll(), generated.observeAll()) { stored, recent, generatedEntries ->
            // Lista bierze tylko treningi, które są w bazie (trening zapisuje wiersz EXERCISE od pierwszej serii).
            // Wynik bez wiersza – np. ćwiczenie usunięte razem z szablonem – nie wraca jako „duch” z pamięci.
            val fromDatabase = stored.map { exercise -> exercise.toEntry(recent[exercise.id]) }
            (fromDatabase + generatedEntries).sortedByDescending { it.startedAtEpochMs }
        }

    /**
     * Jedna strona lekkiej historii. Produkcyjna ścieżka czyta z bazy dokładnie [limit] rekordów
     * od [offset], plus jeden do wyznaczenia [HistoryEntriesPage.hasMore], bez odczytu DATA.imu_samples.
     * Dane generatora istnieją wyłącznie w debug w pamięci; dla nich zachowujemy poprawną globalną kolejność.
     */
    fun observePage(limit: Int, offset: Int = 0, nameQuery: String): Flow<HistoryEntriesPage> {
        require(limit > 0) { "History page limit must be positive" }
        require(offset >= 0) { "History page offset must not be negative" }
        return generated.observeAll().flatMapLatest { generatedEntries ->
            if (generatedEntries.isEmpty()) {
                combine(exercises.observeHistoryPage(limit, offset, nameQuery), recentResults.observeAll()) { storedPage, recent ->
                    HistoryEntriesPage(
                        entries = storedPage.items
                            .map { exercise -> exercise.toEntry(recent[exercise.id]) }
                            .filter { it.isVisibleInHistory() },
                        hasMore = storedPage.hasMore,
                    )
                }
            } else {
                combine(exercises.observeHistoryItems(), recentResults.observeAll()) { stored, recent ->
                    (stored.map { exercise -> exercise.toEntry(recent[exercise.id]) } + generatedEntries)
                        .filter { it.isVisibleInHistory() && it.name.matchesHistoryQuery(nameQuery) }
                        .distinctBy { it.exerciseId }
                        .sortedWith(compareByDescending<HistoryEntry> { it.startedAtEpochMs }.thenBy { it.exerciseId })
                }.map { entries ->
                    val page = entries.drop(offset)
                    HistoryEntriesPage(page.take(limit), hasMore = page.size > limit)
                }
            }
        }
    }

    /** Liczniki całej historii, niezależne od liczby stron załadowanych przez UI. */
    fun observeCounts(weekStartedAtEpochMs: Long): Flow<ExerciseHistoryCounts> =
        combine(exercises.observeHistoryCounts(weekStartedAtEpochMs), generated.observeAll()) { stored, generatedEntries ->
            val visibleGenerated = generatedEntries.filter { it.isVisibleInHistory() }
            ExerciseHistoryCounts(
                total = stored.total + visibleGenerated.size,
                thisWeek = stored.thisWeek + visibleGenerated.count { it.startedAtEpochMs >= weekStartedAtEpochMs },
            )
        }

    /** Jeden trening (podsumowanie). `null` = nie istnieje albo jest niedostępny. */
    fun observe(exerciseId: String): Flow<HistoryEntry?> =
        if (SimulatedHistoryStore.isGeneratedId(exerciseId)) {
            generated.observe(exerciseId)
        } else {
            combine(exercises.observeHistoryItemById(exerciseId), recentResults.observe(exerciseId)) { exercise, recent ->
                exercise?.toEntry(recent) ?: recent?.toEntry(exerciseId)
            }
        }

    /**
     * Wykresy jednego treningu (DATA). Treningi z generatora danych testowych ich nie mają –
     * podsumowanie rysuje wtedy przebiegi zapisane w wyniku.
     */
    fun observeCharts(exerciseId: String): Flow<ExerciseCharts?> =
        if (SimulatedHistoryStore.isGeneratedId(exerciseId)) flowOf(null) else exercises.observeCharts(exerciseId)

    /**
     * Zapisuje korektę wyniku. Ekran odświeża się od razu (pamięć), a zapis do bazy trwa w tle –
     * jego błąd wyrzucamy dalej, żeby ViewModel mógł pokazać komunikat.
     */
    suspend fun updateResult(exerciseId: String, result: ExerciseResult) {
        if (SimulatedHistoryStore.isGeneratedId(exerciseId)) {
            generated.updateResult(exerciseId, result)
            return
        }
        recentResults.put(exerciseId, result)
        exercises.updateResult(exerciseId, result)
    }

    private fun ExerciseHistoryItem.toEntry(recent: ExerciseResult?): HistoryEntry {
        val result = recent ?: result
        return HistoryEntry(
            exerciseId = id,
            name = name,
            templateId = templateId,
            startedAtEpochMs = result?.startedAtEpochMs ?: startedAt.toEpochMilliseconds(),
            status = status,
            templateDeleted = templateDeleted,
            result = result,
        )
    }

    private fun ExerciseResult.toEntry(id: String) = HistoryEntry(
        exerciseId = id,
        name = template.name,
        templateId = template.templateId,
        startedAtEpochMs = startedAtEpochMs,
        status = null,
        result = this,
    )
}

private fun String.matchesHistoryQuery(query: String): Boolean {
    val needle = query.normalizedHistoryText()
    return needle.isEmpty() || normalizedHistoryText().contains(needle)
}

private fun String.normalizedHistoryText(): String =
    Normalizer.normalize(trim().lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace('ł', 'l')
        .replace(Regex("\\s+"), " ")
