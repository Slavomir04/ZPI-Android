package com.example.zpi_android

import android.app.Application
import com.example.zpi_android.domain.auth.IAuthRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ZpiApplication : Application() {
    // Restore authentication and start the corresponding sync session on application startup.
    @Inject lateinit var authRepository: IAuthRepository
}
