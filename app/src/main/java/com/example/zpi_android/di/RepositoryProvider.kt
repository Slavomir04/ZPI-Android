package com.example.zpi_android.di

import com.example.zpi_android.data.powersync.device.PowerSyncDeviceRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseRepository
import com.example.zpi_android.data.powersync.exercise_data.PowerSyncExerciseDataRepository
import com.example.zpi_android.data.powersync.template.PowerSyncExerciseTemplateRepository
import com.example.zpi_android.domain.auth.IAuthRepository
import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.domain.exercise.IExerciseDataRepository
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.powersync.PowerSyncDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
class RepositoryProvider {

    @Provides
    fun bindDeviceRepository(database: PowerSyncDatabase): IDeviceRepository {
        return PowerSyncDeviceRepository(database)
    }

    @Provides
    fun bindExerciseRepository(
        database: PowerSyncDatabase,
        auth: IAuthRepository,
    ): IExerciseRepository {
        return PowerSyncExerciseRepository(database, auth)
    }

    @Provides
    fun bindExerciseDataRepository(
        database: PowerSyncDatabase,
        auth: IAuthRepository,
    ): IExerciseDataRepository {
        return PowerSyncExerciseDataRepository(database, auth)
    }

    @Provides
    fun bindExerciseTemplateRepository(
        database: PowerSyncDatabase,
        auth: IAuthRepository,
    ): IExerciseTemplateRepository {
        return PowerSyncExerciseTemplateRepository(database, auth)
    }
}
