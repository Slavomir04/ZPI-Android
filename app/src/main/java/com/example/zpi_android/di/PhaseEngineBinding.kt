package com.example.zpi_android.di

import android.content.Context
import com.example.zpi_android.domain.module.modules.phase.impl.hmm.BMI270HmmPhaseDetector
import com.example.zpi_android.domain.module.movement.IPhaseMovementModuleFactory
import com.example.zpi_android.domain.module.movement.PhaseMovementModule
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Silnik faz w treningu: detektor Sławka (`BMI270HmmPhaseDetector`, model `deadlift_histgb_hmm.onnx` z assets),
 * używany przez jego interfejs `IPhaseDetectorModule`. Każda seria tworzy nowy detektor (model wczytuje się w onStart).
 */
@Module
@InstallIn(SingletonComponent::class)
class PhaseEngineBinding {

    @Provides
    @Singleton
    fun providePhaseMovementModuleFactory(@ApplicationContext context: Context): IPhaseMovementModuleFactory {
        val assets = context.applicationContext.assets
        return IPhaseMovementModuleFactory { measuringDeviceId ->
            PhaseMovementModule(
                detectorFactory = { BMI270HmmPhaseDetector.create(assets, DoubleArray(6)) },
                measuringDeviceId = measuringDeviceId,
            )
        }
    }
}
