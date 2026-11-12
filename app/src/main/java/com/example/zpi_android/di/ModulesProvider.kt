package com.example.zpi_android.di

import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.ImuLowPassFilter
import com.example.zpi_android.domain.module.ModuleService
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Singleton


@Module
@InstallIn(SingletonComponent::class)
class ModulesProvider {

    @Provides
    @Singleton
    fun bindModuleService(
        bleSensorManager: IBleSensorManager,
        scope: CoroutineScope
    ): IModuleService {
        return ModuleService(
            source = bleSensorManager.imuDataFlow,
            scope = scope,
            comparator = compareBy { it.controllerTimestampUs },
            aggregatorFunction = ImuLowPassFilter()
        )
    }

}
