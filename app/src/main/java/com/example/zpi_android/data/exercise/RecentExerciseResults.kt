package com.example.zpi_android.data.exercise

import com.example.zpi_android.domain.exercise.ExerciseResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * Wyniki ćwiczeń z bieżącego uruchomienia aplikacji, trzymane w pamięci.
 * Mają pierwszeństwo przed [com.example.zpi_android.domain.exercise.Exercise.result] odczytanym z repozytorium
 * i znikają po restarcie aplikacji.
 */
@Singleton
class RecentExerciseResults @Inject constructor() {
    private val results = MutableStateFlow<Map<String, ExerciseResult>>(emptyMap())

    /** Zapisuje albo nadpisuje wynik ćwiczenia o podanym id. */
    fun put(exerciseId: String, result: ExerciseResult) {
        results.update { it + (exerciseId to result) }
    }

    /** Wynik ćwiczenia [exerciseId] zapisany w tym uruchomieniu albo `null`. */
    fun get(exerciseId: String): ExerciseResult? = results.value[exerciseId]

    /** Strumień wyniku jednego ćwiczenia; `null`, gdy w tym uruchomieniu go nie zapisano. */
    fun observe(exerciseId: String): Flow<ExerciseResult?> = results.map { it[exerciseId] }

    /** Wszystkie wyniki z tego uruchomienia (id ćwiczenia → wynik) – dla Historii i Statystyk. */
    fun observeAll(): Flow<Map<String, ExerciseResult>> = results
}
