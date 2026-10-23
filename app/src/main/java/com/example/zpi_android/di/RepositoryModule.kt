package com.example.zpi_android.di

import com.example.zpi_android.domain.device.IDeviceRepository
import com.example.zpi_android.data.powersync.device.PowerSyncDeviceRepository
import com.example.zpi_android.domain.exercise.IExerciseRepository
import com.example.zpi_android.domain.exercise.IExerciseTemplateRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseRepository
import com.example.zpi_android.data.powersync.exercise.PowerSyncExerciseTemplateRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    abstract fun bindDeviceRepository(repository: PowerSyncDeviceRepository): IDeviceRepository

    @Binds
    abstract fun bindExerciseRepository(repository: PowerSyncExerciseRepository): IExerciseRepository

    @Binds
    abstract fun bindExerciseTemplateRepository(repository: PowerSyncExerciseTemplateRepository): IExerciseTemplateRepository

}
