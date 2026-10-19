package com.example.zpi_android.data.powersync.exercise

import com.powersync.PowerSyncException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.serialization.SerializationException

/** Preserve validation and cancellation exceptions wrapped by PowerSync transactions or mappers. */
internal inline fun <T> withDomainErrors(block: () -> T): T = try {
    block()
} catch (error: PowerSyncException) {
    throw error.domainCause()
}

internal fun <T> Flow<T>.withDomainErrors(): Flow<T> = catch { error ->
    throw if (error is PowerSyncException) error.domainCause() else error
}

@PublishedApi
internal fun PowerSyncException.domainCause(): Throwable = when (val original = cause) {
    is IllegalArgumentException, is SerializationException, is CancellationException -> original
    is PowerSyncException -> original.domainCause()
    else -> this
}
