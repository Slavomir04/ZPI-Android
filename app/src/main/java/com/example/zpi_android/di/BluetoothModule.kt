package com.example.zpi_android.di

import com.example.zpi_android.BuildConfig
import com.example.zpi_android.data.ble.AndroidBluetoothStateMonitor
import com.example.zpi_android.data.ble.IBluetoothStateMonitor
import com.example.zpi_android.data.simulation.SimulatedGimuHub
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope

/**
 * Stan Bluetooth i symulator modułów GIMU.
 * Sam IBleSensorManager (BLE + symulator razem) jest w BleProvider.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class BluetoothModule {

    /** Wiąże [IBluetoothStateMonitor] z implementacją na Androidzie. */
    @Binds
    abstract fun bindBluetoothStateMonitor(impl: AndroidBluetoothStateMonitor): IBluetoothStateMonitor

    /** Dostawcy zależności tworzonych przez fabrykę, a nie przez `@Binds`. */
    companion object {
        /**
         * Symulator istnieje zawsze (żeby wstrzykiwanie było proste), ale działa tylko gdy
         * `BuildConfig.ENABLE_SIMULATED_GIMU` = true – domyślnie w buildzie debug, nigdy w release.
         */
        @Provides
        @Singleton
        fun provideSimulatedGimuHub(scope: CoroutineScope): SimulatedGimuHub =
            SimulatedGimuHub(scope = scope, isEnabled = BuildConfig.ENABLE_SIMULATED_GIMU)
    }
}
