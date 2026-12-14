package com.example.zpi_android.domain.module

import com.example.zpi_android.data.ImuData
import kotlinx.coroutines.flow.StateFlow
import kotlin.reflect.KClass

/** Routes raw IMU samples to analysis modules and publishes their latest state. */
interface IModuleService {

    /**
     * Stops the service permanently.
     */
    suspend fun cancel()

    /**
     * Registers or replaces a module and its routes, preserving its StateFlow.
     */
    suspend fun <State : Any> registerModule(
        moduleBuilder: () -> IModule<ImuData, State>,
        routes: Set<String>,
        identifier: String,
        stateType: KClass<State>,
    ): StateFlow<State?>

    /**
     * Deregister module
     */
    suspend fun deregisterModule(identifier: String)

    /**
     * Check if module is registered
     */
    suspend fun contains(identifier: String): Boolean

    /**
     * Apply modifier to module
     */
    suspend fun <State : Any> modifyModule(
        identifier: String,
        stateType: KClass<State>,
        modifierModule: (IModule<ImuData, State>) -> Unit,
    )

    /**
     * Get state of module
     */
    suspend fun <State : Any> getModuleState(
        identifier: String,
        stateType: KClass<State>,
    ): StateFlow<State?>

    /**
     * Invoke reset on module
     */
    suspend fun resetModule(identifier: String)


}
