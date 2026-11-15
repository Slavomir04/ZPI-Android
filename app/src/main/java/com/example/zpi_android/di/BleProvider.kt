package com.example.zpi_android.di

import android.content.Context
import com.example.zpi_android.data.ble.BleSensorManager
import com.example.zpi_android.data.ble.CompositeSensorManager
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.ble.IBluetoothStateMonitor
import com.example.zpi_android.data.ble.IDeviceButtonEvents
import com.example.zpi_android.data.simulation.ISimulatedUser
import com.example.zpi_android.data.simulation.SimulatedGimuHub
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
class BleProvider {

    /**
     * Prawdziwe BLE (BleSensorManager) opakowane w CompositeSensorManager, który dokłada symulowane moduły
     * (tylko gdy BuildConfig.ENABLE_SIMULATED_GIMU) i tworzy BleSensorManager dopiero przy włączonym Bluetooth.
     */
    @Provides
    @Singleton
    fun provideCompositeSensorManager(
        @ApplicationContext context: Context,
        bluetooth: IBluetoothStateMonitor,
        simulator: SimulatedGimuHub,
        scope: CoroutineScope,
    ): CompositeSensorManager = CompositeSensorManager(
        createRealManager = { BleSensorManager(context) },
        bluetooth = bluetooth,
        simulator = simulator,
        scope = scope,
    )

    /** Reszta aplikacji dostaje IBleSensorManager – ten sam obiekt co wyżej. */
    @Provides
    fun bindBleProvider(sensors: CompositeSensorManager): IBleSensorManager = sensors

    /** Zdarzenia przycisku funkcyjnego modułów (wskazanie prawego modułu przed pomiarem symetrii). */
    @Provides
    fun provideDeviceButtonEvents(sensors: CompositeSensorManager): IDeviceButtonEvents = sensors

    /** Symulowany ćwiczący (polecenie „stój nieruchomo” przed serią); w release symulator nie ma modułów, więc nic nie robi. */
    @Provides
    fun provideSimulatedUser(simulator: SimulatedGimuHub): ISimulatedUser = simulator
}
