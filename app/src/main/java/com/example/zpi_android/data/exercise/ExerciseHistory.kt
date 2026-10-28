package com.example.zpi_android.data.exercise

import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.IExerciseRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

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

/**
 * Źródło historii treningów dla całego UI – łączy trzy miejsca, w których mogą leżeć wyniki:
 *
 * 1. [IExerciseRepository] – wiersze EXERCISE (bez surowych próbek, przez `observeHistory`),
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
        combine(exercises.observeHistory(), recentResults.observeAll(), generated.observeAll()) { stored, recent, generatedEntries ->
            // Lista bierze tylko treningi, które są w bazie (trening zapisuje wiersz EXERCISE od pierwszej serii).
            // Wynik bez wiersza – np. ćwiczenie usunięte razem z szablonem – nie wraca jako „duch” z pamięci.
            val fromDatabase = stored.mapNotNull { exercise -> exercise.id?.let { id -> exercise.toEntry(id, recent[id]) } }
            (fromDatabase + generatedEntries).sortedByDescending { it.startedAtEpochMs }
        }

    /** Jeden trening (podsumowanie). `null` = nie istnieje albo jest niedostępny. */
    fun observe(exerciseId: String): Flow<HistoryEntry?> =
        if (SimulatedHistoryStore.isGeneratedId(exerciseId)) {
            generated.observe(exerciseId)
        } else {
            combine(exercises.observeById(exerciseId), recentResults.observe(exerciseId)) { exercise, recent ->
                exercise?.toEntry(exerciseId, recent) ?: recent?.toEntry(exerciseId)
            }
        }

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

    private fun Exercise.toEntry(id: String, recent: ExerciseResult?): HistoryEntry {
        val result = recent ?: result
        return HistoryEntry(
            exerciseId = id,
            name = name,
            templateId = exerciseTemplate.id,
            startedAtEpochMs = result?.startedAtEpochMs ?: createdAt.toEpochMilliseconds(),
            status = status,
            templateDeleted = exerciseTemplate.deletedAt != null,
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
