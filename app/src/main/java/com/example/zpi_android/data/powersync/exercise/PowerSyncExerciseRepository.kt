package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseDataQueries
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseQueries
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseTemplateQueries
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.common.Page
import com.powersync.PowerSyncDatabase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlin.time.Clock

@OptIn(ExperimentalCoroutinesApi::class)
class PowerSyncExerciseRepository(
    private val database: PowerSyncDatabase,
    private val auth: IAuthRepository,
) : IExerciseRepository {
    private val codec = PowerSyncDataCodec()

    override suspend fun upsert(exercise: Exercise): String {
        require(exercise.createdAt <= exercise.updatedAt) {
            "Exercise updatedAt must not precede createdAt"
        }
        require(exercise.endedAt == null || exercise.endedAt >= exercise.startedAt) {
            "Exercise endedAt must not precede startedAt"
        }
        require(exercise.countedSets >= 0) { "Exercise countedSets must not be negative" }
        val userId = requireNotNull(auth.user.value?.id) { "Sign in before saving an exercise" }
        val templateId = exercise.templateId
        val id = exercise.id ?: UUID.randomUUID().toString()
        val result = codec.exerciseResultToJson(exercise.result)

        withDomainErrors {
            database.writeTransaction { transaction ->
                val template = requireNotNull(ExerciseTemplateQueries.findEntityById(transaction, templateId)) {
                    "Exercise template does not exist"
                }.toDomain()
                requireOwner(template, userId)
                require(template.sequenceJson.isNotEmpty()) { "Exercise template must have at least one step" }

                val existing = ExerciseQueries.findEntityById(transaction, id)
                if (existing != null) {
                    require(existing.userId == userId) { "Only the owner can change an exercise" }
                    val previousTemplate = requireNotNull(
                        ExerciseTemplateQueries.findEntityById(transaction, existing.templateId),
                    ) { "Exercise template does not exist" }.toDomain()
                    requireOwner(previousTemplate, userId)
                    require(existing.deletedAt == null) { "Exercise has been deleted" }
                }

                val entity = ExerciseEntity(
                    id = id,
                    userId = userId,
                    templateId = templateId,
                    nameSnapshot = exercise.name,
                    description = exercise.description,
                    result = result,
                    countedSets = exercise.result?.sets?.size ?: 0,
                    startedAt = exercise.startedAt.toEpochMilliseconds(),
                    endedAt = exercise.endedAt?.toEpochMilliseconds(),
                    status = exercise.status.name,
                    createdAt = exercise.createdAt.toEpochMilliseconds(),
                    updatedAt = exercise.updatedAt.toEpochMilliseconds(),
                    deletedAt = existing?.deletedAt,
                )
                if (existing == null) {
                    ExerciseQueries.insert(transaction, entity)
                } else {
                    ExerciseQueries.update(transaction, entity)
                }

            }
        }
        return id
    }

    override suspend fun updateResult(exerciseId: String, result: ExerciseResult?) {
        val userId = auth.user.value?.id
        val json = codec.exerciseResultToJson(result)
        withDomainErrors {
            database.writeTransaction { transaction ->
                val existing = requireNotNull(ExerciseQueries.findEntityById(transaction, exerciseId)) {
                    "Exercise does not exist"
                }
                require(existing.userId == userId) { "Only the owner can change an exercise" }
                require(existing.deletedAt == null) { "Exercise has been deleted" }
                val template = requireNotNull(ExerciseTemplateQueries.findEntityForExercise(transaction, exerciseId)) {
                    "Exercise template does not exist"
                }.toDomain()
                requireOwner(template, userId)
                val updatedAt = maxOf(Clock.System.now().toEpochMilliseconds(), existing.updatedAt)
                ExerciseQueries.updateResult(transaction, exerciseId, json, result?.sets?.size ?: 0, updatedAt)
            }
        }
    }

    override suspend fun getById(id: String): Exercise? {
        val userId = auth.user.value?.id ?: return null
        return withDomainErrors { ExerciseQueries.findById(database, id, userId) }
    }

    override suspend fun get(ids: List<String>): List<Exercise> {
        val userId = auth.user.value?.id ?: return emptyList()
        return withDomainErrors {
            val exercises = ExerciseQueries.findByIds(database, ids, userId)
            require(auth.user.value?.id == userId) { "The signed-in user changed while loading exercises" }
            exercises
        }
    }

    override suspend fun getAll(): List<Exercise> {
        val userId = auth.user.value?.id ?: return emptyList()
        return withDomainErrors { ExerciseQueries.findAll(database, userId) }
    }

    override suspend fun search(filter: ExerciseFilter, limit: Int, offset: Int): Page<Exercise> {
        validateSearch(filter, limit, offset)
        val userId = auth.user.value?.id ?: return Page(emptyList(), limit, offset, totalItems = 0)
        return withDomainErrors { ExerciseQueries.search(database, userId, filter, limit, offset) }
    }

    override fun observeById(id: String): Flow<Exercise?> = auth.user
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { userId ->
            if (userId == null) flowOf(null) else ExerciseQueries.observeById(database, id, userId)
        }
        .distinctUntilChanged()
        .withDomainErrors()

    override fun observeAll(): Flow<List<Exercise>> = auth.user
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { userId ->
            if (userId == null) flowOf(emptyList()) else ExerciseQueries.observeAll(database, userId)
        }
        .distinctUntilChanged()
        .withDomainErrors()

    override fun observeSearch(filter: ExerciseFilter, limit: Int, offset: Int): Flow<Page<Exercise>> {
        validateSearch(filter, limit, offset)
        return auth.user
            .map { it?.id }
            .distinctUntilChanged()
            .flatMapLatest { userId ->
                if (userId == null) {
                    flowOf(Page(emptyList(), limit, offset, totalItems = 0))
                } else {
                    ExerciseQueries.observeSearch(database, userId, filter, limit, offset)
                }
            }
            .distinctUntilChanged()
            .withDomainErrors()
    }

    override suspend fun deleteById(id: String) {
        val userId = auth.user.value?.id
        withDomainErrors {
            database.writeTransaction { transaction ->
                val existing = requireNotNull(ExerciseQueries.findEntityById(transaction, id)) {
                    "Exercise does not exist"
                }
                require(existing.userId == userId) { "Only the owner can delete an exercise" }
                val template = requireNotNull(ExerciseTemplateQueries.findEntityForExercise(transaction, id)) {
                    "Exercise template does not exist"
                }.toDomain()
                requireOwner(template, userId)
                ExerciseDataQueries.deleteByExerciseId(transaction, id)
                ExerciseQueries.deleteById(transaction, id)
            }
        }
    }

    fun requireOwner(template: ExerciseTemplate, userId: String?) {
        require(userId != null && template.userId == userId && template.deletedAt == null) {
            "Only the owner can change an active exercise template"
        }
    }

    private fun validateSearch(filter: ExerciseFilter, limit: Int, offset: Int) {
        require(limit > 0) { "Exercise search limit must be positive" }
        require(offset >= 0) { "Exercise search offset must not be negative" }
        require(filter.minCountedSets == null || filter.minCountedSets >= 0) {
            "Exercise search minCountedSets must not be negative"
        }
        require(filter.maxCountedSets == null || filter.maxCountedSets >= 0) {
            "Exercise search maxCountedSets must not be negative"
        }
        require(filter.minCountedSets == null || filter.maxCountedSets == null || filter.minCountedSets <= filter.maxCountedSets) {
            "Exercise search minCountedSets must not be greater than maxCountedSets"
        }
        require(filter.createdFrom == null || filter.createdBefore == null || filter.createdFrom <= filter.createdBefore) {
            "Exercise search createdFrom must not be later than createdBefore"
        }
        require(filter.startedFrom == null || filter.startedBefore == null || filter.startedFrom <= filter.startedBefore) {
            "Exercise search startedFrom must not be later than startedBefore"
        }
        require(filter.endedFrom == null || filter.endedBefore == null || filter.endedFrom <= filter.endedBefore) {
            "Exercise search endedFrom must not be later than endedBefore"
        }
    }
}
