package com.example.zpi_android.domain.exercise

interface IExerciseDataRepository {

    /**
     * @return Data by id, or null when does not exist
     */
    suspend fun getById(id: String): ExerciseData?
    /**
     * @return Data by exercise id, or null when does not exist
     * */
    suspend fun getByExerciseId(exerciseId: String): ExerciseData?

    /**
     * @return list of Data found by exercise ids, duplicated are omitted and missing are skipped
     * */
    suspend fun get(exerciseIds: List<String>): List<ExerciseData>

    /**
     * Create or replace Data for an owned active exercise.
     * @throws IllegalArgumentException if the exercise does not exist
     * or the id conflicts with another Data record or exercise.
     * */
    suspend fun upsert(data: ExerciseData)

    /**
     * Removes existing Data
     * @throws IllegalArgumentException if the exercise does not exist
     * */
    suspend fun delete(exerciseId: String)
}
