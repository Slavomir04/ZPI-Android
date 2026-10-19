package com.example.zpi_android.data.powersync

import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(ExperimentalTime::class)
internal class PowerSyncTimestampCodec {
    fun instantToEpochMilliseconds(value: Instant?): Long? = value?.toEpochMilliseconds()

    fun epochMillisecondsToInstant(value: Long?): Instant? = value?.let(Instant::fromEpochMilliseconds)
}
