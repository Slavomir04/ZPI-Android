package com.example.zpi_android.data.powersync

import kotlinx.serialization.json.Json

internal val powerSyncJson = Json {
    ignoreUnknownKeys = true
    isLenient = false
    coerceInputValues = false
    allowSpecialFloatingPointValues = false
}
