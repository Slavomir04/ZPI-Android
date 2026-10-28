package com.example.zpi_android.data.exercise

import com.example.zpi_android.data.simulation.SimulatedHistoryGenerator
import com.example.zpi_android.domain.exercise.ExerciseResult
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * Treningi z generatora danych testowych – **tylko w pamięci** i tylko w buildzie deweloperskim.
 *
 * - nic stąd nie trafia do bazy ani do Supabase (repozytorium o nich nie wie),
 * - po restarcie aplikacji znikają,
 * - każdy ma `isGenerated = true` i `result.simulated = true`, więc UI zawsze oznacza je „SYMULACJA”,
 * - szablony są wymyślone (id `sim-template-…`, nazwa „… (dane testowe)”), więc nie mieszają się
 *   z postępem prawdziwych szablonów w Statystykach.
 *
 * Instancję tworzy `HistoryModule` z flagą `BuildConfig.ENABLE_SIMULATED_GIMU` (w release zawsze `false`).
 */
class SimulatedHistoryStore(
    /** Czy generator jest dostępny (build deweloperski); przy `false` [generate] nic nie robi. */
    val isEnabled: Boolean,
    private val nowEpochMs: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val entries = MutableStateFlow<Map<String, HistoryEntry>>(emptyMap())

    /** Wszystkie wygenerowane treningi. */
    fun observeAll(): Flow<List<HistoryEntry>> = entries.map { it.values.toList() }

    /** Jeden wygenerowany trening; `null`, gdy nie istnieje. */
    fun observe(exerciseId: String): Flow<HistoryEntry?> = entries.map { it[exerciseId] }

    /** Czy są wygenerowane treningi (do przełączania przycisków „Wygeneruj” / „Usuń”). */
    fun observeHasData(): Flow<Boolean> = entries.map { it.isNotEmpty() }

    /** Podmienia dane testowe na świeżo wygenerowane (ostatnie ~8 tygodni). W release nic nie robi. */
    fun generate() {
        if (!isEnabled) return
        entries.value = SimulatedHistoryGenerator.generate(nowEpochMs(), zone()).associateBy { it.exerciseId }
    }

    /** Usuwa wszystkie wygenerowane treningi. */
    fun clear() {
        entries.value = emptyMap()
    }

    /** Korekta w podsumowaniu wygenerowanego treningu – zostaje w pamięci jak cała reszta. */
    fun updateResult(exerciseId: String, result: ExerciseResult) {
        entries.update { current -> current[exerciseId]?.let { current + (exerciseId to it.copy(result = result)) } ?: current }
    }

    /** Rozpoznawanie wygenerowanych treningów. */
    companion object {
        /** Prefiks identyfikatorów wygenerowanych treningów. */
        const val ID_PREFIX = "sim-history-"

        /** Po identyfikatorze wiadomo od razu, że trening nie istnieje w bazie. */
        fun isGeneratedId(exerciseId: String): Boolean = exerciseId.startsWith(ID_PREFIX)
    }
}
