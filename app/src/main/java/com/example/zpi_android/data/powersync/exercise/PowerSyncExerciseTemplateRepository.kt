package com.example.zpi_android.data.powersync.exercise

import com.example.zpi_android.data.powersync.exercise.queries.ExerciseTemplateQueries
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.exercise.ExerciseTemplate
import com.example.zpi_android.domain.exercise.ExerciseTemplateFilter
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.domain.common.Page
import com.powersync.PowerSyncDatabase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.util.UUID
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class, ExperimentalCoroutinesApi::class)
class PowerSyncExerciseTemplateRepository(
    private val database: PowerSyncDatabase,
    private val auth: IAuthRepository,
) : IExerciseTemplateRepository {
    private val codec = PowerSyncDataCodec()

    override suspend fun upsert(entity: ExerciseTemplate) {
        require(entity.createdAt <= entity.updatedAt) {
            "Exercise template updatedAt must not precede createdAt"
        }
        val userId = auth.user.value?.id
        requireOwner(entity, userId)
        val sequence = codec.exerciseStepsToJson(entity.sequenceJson)
        val requiredDeviceIds = entity.requiredDevices.map { it.id }.toSet()
        require(requiredDeviceIds.none { it.isBlank() }) { "Required device ID must not be blank" }
        withDomainErrors {
            database.writeTransaction { transaction ->
                val existing = ExerciseTemplateQueries.findEntityById(transaction, entity.id)?.toDomain()
                existing?.let { requireOwner(it, userId) }
                if (requiredDeviceIds.isNotEmpty()) {
                    val existingDeviceIds = ExerciseTemplateQueries.findExistingDeviceIds(transaction, requiredDeviceIds)
                    require(existingDeviceIds == requiredDeviceIds) { "All required devices must exist" }
                }
                val existingLinks = ExerciseTemplateQueries.findDeviceLinks(transaction, entity.id)
                if (existing == null) {
                    ExerciseTemplateQueries.insert(transaction, entity, sequence)
                } else {
                    ExerciseTemplateQueries.update(transaction, entity, sequence)
                }
                for (link in existingLinks) {
                    if (link.idDevice !in requiredDeviceIds) {
                        ExerciseTemplateQueries.deleteDeviceLink(transaction, link.id)
                    }
                }
                val linkedDeviceIds = existingLinks.map { it.idDevice }.toSet()
                for (deviceId in requiredDeviceIds - linkedDeviceIds) {
                    ExerciseTemplateQueries.insertDeviceLink(transaction, UUID.randomUUID().toString(), entity.id, deviceId)
                }
            }
        }
    }

    override suspend fun getById(id: String): ExerciseTemplate? = withDomainErrors {
        ExerciseTemplateQueries.findById(database, id, auth.user.value?.id)
    }

    override suspend fun get(ids: List<String>): List<ExerciseTemplate> = withDomainErrors {
        val userId = auth.user.value?.id
        val templates = ExerciseTemplateQueries.findByIds(database, ids, userId)
        require(auth.user.value?.id == userId) { "The signed-in user changed while loading templates" }
        templates
    }

    override suspend fun getAvailable(): List<ExerciseTemplate> = withDomainErrors {
        ExerciseTemplateQueries.findAvailable(database, auth.user.value?.id)
    }

    override suspend fun search(filter: ExerciseTemplateFilter, limit: Int, offset: Int): Page<ExerciseTemplate> {
        validateSearch(limit, offset)
        return withDomainErrors {
            ExerciseTemplateQueries.search(database, auth.user.value?.id, filter, limit, offset)
        }
    }

    override fun observeById(id: String): Flow<ExerciseTemplate?> = auth.user
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { userId -> ExerciseTemplateQueries.observeById(database, id, userId) }
        .distinctUntilChanged()
        .withDomainErrors()

    override fun observeAvailable(): Flow<List<ExerciseTemplate>> = auth.user
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { userId -> ExerciseTemplateQueries.observeAvailable(database, userId) }
        .distinctUntilChanged()
        .withDomainErrors()

    override fun observeSearch(
        filter: ExerciseTemplateFilter,
        limit: Int,
        offset: Int,
    ): Flow<Page<ExerciseTemplate>> {
        validateSearch(limit, offset)
        return auth.user
            .map { it?.id }
            .distinctUntilChanged()
            .flatMapLatest { userId -> ExerciseTemplateQueries.observeSearch(database, userId, filter, limit, offset) }
            .distinctUntilChanged()
            .withDomainErrors()
    }

    override suspend fun deleteById(id: String) {
        val userId = auth.user.value?.id
        withDomainErrors {
            database.writeTransaction { transaction ->
                val template = requireNotNull(ExerciseTemplateQueries.findEntityById(transaction, id)?.toDomain()) {
                    "Exercise template does not exist"
                }
                requireOwner(template, userId)
                ExerciseTemplateQueries.deleteWithChildren(transaction, id)
            }
        }
    }

    private fun requireOwner(template: ExerciseTemplate, userId: String?) {
        require(userId != null && template.userId == userId && template.deletedAt == null) {
            "Only the owner can change an active exercise template"
        }
    }

    private fun validateSearch(limit: Int, offset: Int) {
        require(limit > 0) { "Exercise template search limit must be positive" }
        require(offset >= 0) { "Exercise template search offset must not be negative" }
    }
}
