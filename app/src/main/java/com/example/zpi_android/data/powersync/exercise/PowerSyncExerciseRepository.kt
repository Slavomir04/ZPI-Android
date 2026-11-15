package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.entity.DataEntity
import com.example.zpi_android.data.powersync.entity.ExerciseEntity
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseDataQueries
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseQueries
import com.example.zpi_android.data.powersync.exercise.queries.ExerciseTemplateQueries
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.exercise.Exercise
import com.example.zpi_android.domain.exercise.ExerciseCharts
import com.example.zpi_android.domain.exercise.ExerciseFilter
import com.example.zpi_android.domain.exercise.ExerciseHistoryCounts
import com.example.zpi_android.domain.exercise.ExerciseHistoryItem
import com.example.zpi_android.domain.exercise.ExerciseHistoryPage
import com.example.zpi_android.domain.exercise.ExerciseResult
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.pagination.Page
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
        val userId = requireNotNull(auth.user.value?.id) { "Sign in before saving an exercise" }
        val templateId = exercise.exerciseTemplate.id
        val id = exercise.id ?: UUID.randomUUID().toString()
        val data = exercise.data
        require(data == null || data.createdAt <= data.updatedAt) {
            "Exercise data updatedAt must not precede createdAt"
        }
        val settings = codec.chartSettingsToJson(data?.chartSettings)
        val chartData = data?.let { codec.chartsToJson(it.charts) }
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
                    startedAt = existing?.startedAt ?: exercise.createdAt.toEpochMilliseconds(),
                    endedAt = existing?.endedAt ?: if (exercise.status == Exercise.Status.FINISHED) {
                        Clock.System.now().toEpochMilliseconds()
                    } else {
                        null
                    },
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

                if (data == null) {
                    ExerciseDataQueries.deleteByExerciseId(transaction, id)
                } else {
                    val existingData = ExerciseDataQueries.findByExerciseId(transaction, id)
                    val dataEntity = DataEntity(
                        id = existingData?.id ?: UUID.randomUUID().toString(),
                        exerciseId = id,
                        chartData = requireNotNull(chartData),
                        chartSettings = settings,
                        createdAt = data.createdAt.toEpochMilliseconds(),
                        updatedAt = data.updatedAt.toEpochMilliseconds(),
                    )
                    if (existingData == null) {
                        ExerciseDataQueries.insert(transaction, dataEntity)
                    } else {
                        ExerciseDataQueries.update(transaction, dataEntity)
                    }
                }
            }
        }
        return id
    }

    override suspend fun getById(id: String): Exercise? = withDomainErrors {
        ExerciseQueries.findById(database, id, auth.user.value?.id)
    }

    override suspend fun getAll(): List<Exercise> {
        val userId = auth.user.value?.id ?: return emptyList()
        return withDomainErrors { ExerciseQueries.findAll(database, userId) }
    }

    override suspend fun search(filter: ExerciseFilter, limit: Int, offset: Int): Page<List<Exercise>> {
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

    override fun observeHistoryItems(): Flow<List<ExerciseHistoryItem>> = auth.user
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { userId ->
            if (userId == null) flowOf(emptyList()) else ExerciseQueries.observeHistory(database, userId)
        }
        .distinctUntilChanged()
        .withDomainErrors()

    override fun observeCharts(exerciseId: String): Flow<ExerciseCharts?> = auth.user
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { userId ->
            if (userId == null) flowOf(null) else ExerciseDataQueries.observeChartData(database, exerciseId, userId)
        }
        .distinctUntilChanged()
        .map { json -> json?.let(codec::jsonToCharts) }
        .withDomainErrors()

    override fun observeHistoryItemById(id: String): Flow<ExerciseHistoryItem?> = auth.user
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { userId ->
            if (userId == null) flowOf(null) else ExerciseQueries.observeHistoryById(database, id, userId)
        }
        .distinctUntilChanged()
        .withDomainErrors()

    override fun observeHistoryPage(limit: Int, offset: Int, nameQuery: String): Flow<ExerciseHistoryPage> {
        require(limit > 0) { "History page limit must be positive" }
        require(offset >= 0) { "History page offset must not be negative" }
        return auth.user
            .map { it?.id }
            .distinctUntilChanged()
            .flatMapLatest { userId ->
                if (userId == null) {
                    flowOf(ExerciseHistoryPage(emptyList(), hasMore = false))
                } else {
                    ExerciseQueries.observeHistoryPage(database, userId, limit, offset, nameQuery)
                }
            }
            .distinctUntilChanged()
            .withDomainErrors()
    }

    override fun observeHistoryCounts(weekStartedAtEpochMs: Long): Flow<ExerciseHistoryCounts> = auth.user
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { userId ->
            if (userId == null) {
                flowOf(ExerciseHistoryCounts(total = 0, thisWeek = 0))
            } else {
                ExerciseQueries.observeHistoryCounts(database, userId, weekStartedAtEpochMs)
            }
        }
        .distinctUntilChanged()
        .withDomainErrors()

    override fun observeSearch(filter: ExerciseFilter, limit: Int, offset: Int): Flow<Page<List<Exercise>>> {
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

    override suspend fun updateResult(exerciseId: String, result: ExerciseResult) {
        val userId = requireNotNull(auth.user.value?.id) { "Sign in before updating an exercise" }
        val encoded = codec.exerciseResultToJson(result)!!
        withDomainErrors {
            database.writeTransaction { transaction ->
                val existing = requireNotNull(ExerciseQueries.findEntityById(transaction, exerciseId)) {
                    "Exercise does not exist"
                }
                require(existing.userId == userId) { "Only the owner can change an exercise" }
                require(existing.deletedAt == null) { "Exercise has been deleted" }
                require(result.template.templateId == existing.templateId) {
                    "Exercise result belongs to a different template"
                }
                ExerciseQueries.updateResult(
                    transaction,
                    id = exerciseId,
                    result = encoded,
                    updatedAt = Clock.System.now().toEpochMilliseconds(),
                )
            }
        }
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
        require(filter.createdFrom == null || filter.createdBefore == null || filter.createdFrom <= filter.createdBefore) {
            "Exercise search createdFrom must not be later than createdBefore"
        }
    }
}
