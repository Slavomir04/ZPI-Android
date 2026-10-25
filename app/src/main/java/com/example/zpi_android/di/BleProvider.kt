package com.example.zpi_android.di

import android.content.Context
import com.example.zpi_android.data.ble.BleSensorManager
import com.example.zpi_android.data.ble.IBleSensorManager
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
        return BleSensorManager(context)
    }
}
