package com.example.zpi_android.data.integration

import android.Manifest
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.example.zpi_android.BuildConfig

/** Backend tests do not open an activity to request local network access. */
internal fun grantLocalNetworkPermission() {
    if (BuildConfig.DEBUG && Build.VERSION.SDK_INT >= 37) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName,
            Manifest.permission.ACCESS_LOCAL_NETWORK,
        )
    }
}
