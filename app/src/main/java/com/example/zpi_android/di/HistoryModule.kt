package com.example.zpi_android.di

import com.example.zpi_android.BuildConfig
import com.example.zpi_android.data.exercise.SimulatedHistoryStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Zależności źródeł historii treningów. */
@Module
@InstallIn(SingletonComponent::class)
object HistoryModule {

    /**
     * Generator danych testowych Historii i Statystyk – działa tylko przy `BuildConfig.ENABLE_SIMULATED_GIMU`
     * (ta sama flaga co symulowane moduły: domyślnie debug, nigdy release).
     */
    @Provides
    @Singleton
    fun provideSimulatedHistoryStore(): SimulatedHistoryStore =
        SimulatedHistoryStore(isEnabled = BuildConfig.ENABLE_SIMULATED_GIMU)
}
