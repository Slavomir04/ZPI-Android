package com.example.zpi_android.di

import android.content.res.AssetManager
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.ImuLowPassFilter
import com.example.zpi_android.domain.module.ModuleService
import com.example.zpi_android.domain.module.modules.motion.IMotionModule
import com.example.zpi_android.domain.module.modules.motion.impl.Bmi270MotionModule
import com.example.zpi_android.domain.module.modules.phase.IPhaseDetectorModule
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.modules.tilt.IBarbelTiltCenter
import com.example.zpi_android.domain.module.modules.tilt.TiltSensorConfiguration
import com.example.zpi_android.domain.module.modules.tilt.impl.BarbellCenterTiltModule
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Named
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

    @Provides
    @Singleton
    fun provideMotionModuleFactory(): (
        maximumVelocityTolerance: Double,
        calibrationWindowSeconds: Double,
    ) -> IMotionModule = { maximumVelocityTolerance, calibrationWindowSeconds ->
        Bmi270MotionModule(maximumVelocityTolerance, calibrationWindowSeconds)
    }

    @Provides
    @Singleton
    fun provideBarbelCenterFactory(): (
        configuration: TiltSensorConfiguration?,
    ) -> IBarbelTiltCenter = { configuration ->
        BarbellCenterTiltModule(configuration)
    }

    @Provides
    @Singleton
    fun providePhaseDetectorFactory(
        assets: AssetManager,
    ): () -> IPhaseDetectorModule = provideHsmmPipeline44PhaseDetectorFactory(assets)

    @Provides
    @Singleton
    @Named("hsmmPipeline44")
    fun provideHsmmPipeline44PhaseDetectorFactory(assets: AssetManager): () -> IPhaseDetectorModule =
        phaseDetectorFactory(assets, BMI270HmmPhaseDetector.HSMM_PIPELINE_44_ASSET)

    @Provides
    @Singleton
    @Named("hsmmPipeline180")
    fun provideHsmmPipeline180PhaseDetectorFactory(assets: AssetManager): () -> IPhaseDetectorModule =
        phaseDetectorFactory(assets, BMI270HmmPhaseDetector.HSMM_PIPELINE_180_ASSET)

    private fun phaseDetectorFactory(assets: AssetManager, modelAsset: String): () -> IPhaseDetectorModule = {
        BMI270HmmPhaseDetector(assets, calibrationOffsets = DoubleArray(6), modelAsset = modelAsset)
    }

}
