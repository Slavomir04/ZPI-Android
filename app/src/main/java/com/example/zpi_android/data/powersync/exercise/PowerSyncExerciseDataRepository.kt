package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseDataQueries
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseQueries
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseTemplateQueries
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.exercise.ExerciseData
import com.example.zpi_android.domain.exercise.IExerciseDataRepository
import com.powersync.PowerSyncDatabase
import com.powersync.db.internal.ConnectionContext

class PowerSyncExerciseDataRepository(
    private val database: PowerSyncDatabase,
    private val auth: IAuthRepository,
) : IExerciseDataRepository {
    private val codec = PowerSyncDataCodec()

    override suspend fun getById(id: String): ExerciseData? {
        val userId = auth.user.value?.id ?: return null
        return withDomainErrors {
            val data = ExerciseDataQueries.findAccessibleById(database, id, userId)?.toDomain()
            require(auth.user.value?.id == userId) { "The signed-in user changed while loading exercise data" }
            data
        }
    }

    override suspend fun getByExerciseId(exerciseId: String): ExerciseData? = get(listOf(exerciseId)).firstOrNull()

    override suspend fun get(exerciseIds: List<String>): List<ExerciseData> {
        val userId = auth.user.value?.id ?: return emptyList()
        return withDomainErrors {
            val data = ExerciseDataQueries.findAccessibleByExerciseIds(database, exerciseIds, userId)
                .map { it.toDomain() }
            require(auth.user.value?.id == userId) { "The signed-in user changed while loading exercise data" }
            data
        }
    }

    override suspend fun delete(exerciseId: String) = write(exerciseId) { transaction ->
        ExerciseDataQueries.deleteByExerciseId(transaction, exerciseId)
    }

    override suspend fun upsert(data: ExerciseData) {
        require(data.id.isNotBlank()) { "Exercise data ID must not be blank" }
        require(data.exerciseId.isNotBlank()) { "Exercise ID must not be blank" }
        require(data.createdAt <= data.updatedAt) { "Exercise data updatedAt must not precede createdAt" }
        val samples = codec.imuSamplesToJson(data.imuSamples)
        val settings = codec.chartSettingsToJson(data.chartSettings)
        write(data.exerciseId) { transaction ->
            val existing = ExerciseDataQueries.findById(transaction, data.id)
            require(existing == null || existing.exerciseId == data.exerciseId) {
                "Exercise data cannot be moved to another exercise"
            }
            val existingForExercise = ExerciseDataQueries.findByExerciseId(transaction, data.exerciseId)
            require(existingForExercise == null || existingForExercise.id == data.id) {
                "Exercise already has data with a different ID"
            }
            val requestedUpdatedAt = data.updatedAt.toEpochMilliseconds()
            val updatedAt = if (existing != null && (
                existing.imuSamples != samples || existing.chartSettings != settings ||
                    existing.createdAt != data.createdAt.toEpochMilliseconds()
            )) {
                maxOf(requestedUpdatedAt, existing.updatedAt + 1)
            } else {
                maxOf(requestedUpdatedAt, existing?.updatedAt ?: requestedUpdatedAt)
            }
            val entity = DataEntity(
                id = data.id,
                exerciseId = data.exerciseId,
                imuSamples = samples,
                chartSettings = settings,
                createdAt = data.createdAt.toEpochMilliseconds(),
                updatedAt = updatedAt,
            )
            if (existing == null) {
                ExerciseDataQueries.insert(transaction, entity)
            } else {
                ExerciseDataQueries.update(transaction, entity)
            }
        }
    }

    private suspend fun write(exerciseId: String, mutation: (ConnectionContext) -> Unit) {
        val userId = requireNotNull(auth.user.value?.id) { "Sign in before changing exercise data" }
        withDomainErrors {
            database.writeTransaction { transaction ->
                require(auth.user.value?.id == userId) { "The signed-in user changed while saving exercise data" }
                val exercise = requireNotNull(ExerciseQueries.findEntityById(transaction, exerciseId)) {
                    "Exercise does not exist"
                }
                require(exercise.userId == userId && exercise.deletedAt == null) {
                    "Only the owner can change data of an active exercise"
                }
                val template = requireNotNull(ExerciseTemplateQueries.findEntityForExercise(transaction, exerciseId)) {
                    "Exercise template does not exist"
                }
                require(template.userId == userId && template.deletedAt == null) {
                    "Only the owner can change data of an active exercise template"
                }
                mutation(transaction)
                require(auth.user.value?.id == userId) { "The signed-in user changed while saving exercise data" }
            }
        }
    }
}
