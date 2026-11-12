package com.example.zpi_android.domain.module.modules.phase

import android.app.Application
import android.content.Context
import androidx.test.runner.AndroidJUnitRunner

class PhaseDetectorTestRunner : AndroidJUnitRunner() {
    override fun newApplication(classLoader: ClassLoader, className: String, context: Context): Application =
        super.newApplication(classLoader, Application::class.java.name, context)
}
