package com.example.zpi_android.di

import com.example.zpi_android.data.notification.SoundPoolNotifier
import com.example.zpi_android.domain.notification.ISoundNotifier
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * Powiadomienia dźwiękowe w trakcie treningu.
 * (BLE jest w BleProvider, ModuleService w ModulesProvider, repozytoria w RepositoryProvider.)
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class NotificationModule {

    @Binds
    abstract fun bindSoundNotifier(impl: SoundPoolNotifier): ISoundNotifier
}
