package com.example.zpi_android.di

import android.content.Context
import com.example.zpi_android.BuildConfig
import com.example.zpi_android.ble.BleSensorManager
import com.example.zpi_android.data.ble.IBleSensorManager
import com.example.zpi_android.data.ble.ImuReplaySensorManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
class BleProvider {

    @Provides
    @Singleton
    fun bindBleProvider(@ApplicationContext context: Context) : IBleSensorManager {
        if (BuildConfig.DEBUG && BuildConfig.IMU_REPLAY_E2E) return ImuReplaySensorManager(context)
        return BleSensorManager(context)
    }
}
