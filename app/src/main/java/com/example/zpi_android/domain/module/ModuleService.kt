package com.example.zpi_android.domain.module

import com.example.zpi_android.data.ImuData
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.HashMap
import java.util.PriorityQueue
import kotlin.collections.iterator
import kotlin.reflect.KClass
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.time.measureTime

class ModuleService (
    source: SharedFlow<ImuData>,
    scope: CoroutineScope,
    private val comparator: Comparator<ImuData>,
    private val bufferCapacity: Int = 64,
    private val updateFrequency: Int = 60,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val aggregatorFunction: (List<ImuData>) -> List<ImuData> = { it },
) : IModuleService {

    init {
        require(bufferCapacity > 0) { "bufferCapacity must be positive" }
        require(updateFrequency in 1..1000) { "updateFrequency must be between 1 and 1000" }
    }

    private val serviceJob = SupervisorJob(scope.coroutineContext[Job])

    private val serviceScope = CoroutineScope(scope.coroutineContext + serviceJob + dispatcher)

    private val moduleHolders : MutableMap<String, ModuleHolder<*>> = HashMap()
    private val mutexModuleHolders = Mutex()

    private var data = HashMap<String, PriorityQueue<ImuData>>()
    private val mutexData = Mutex()

    init {
        serviceScope.launch(start = CoroutineStart.UNDISPATCHED) {
            source.collect { value ->
                onNewData(value)
            }
        }

        serviceScope.launch {
            val period = 1.seconds / updateFrequency

            while (isActive) {
                val duration = timeSource.measureTime {
                    aggregateAndUpdate()
                }

                delay(period - duration)
            }
        }
    }

    private suspend fun onNewData(value: ImuData)
    {
        mutexData.withLock{
            val queue = data.getOrPut(value.deviceId) {
                PriorityQueue(bufferCapacity, comparator)
            }
            if (queue.size < bufferCapacity) {
                queue.add(value)
            } else if (comparator.compare(value, queue.peek()) > 0) {
                queue.poll()
                queue.add(value)
            }
            Unit
        }
    }

    private suspend fun aggregateAndUpdate(){

        val dataSnap = mutexData.withLock {
            data.also { data = HashMap() }
        }

        val convertedDataMap : MutableMap<String, List<ImuData>> = mutableMapOf()
        for ((k,q) in dataSnap) {
            val ordered = q.toList().sortedWith(comparator)
            convertedDataMap[k] = aggregatorFunction(ordered)
        }

        mutexModuleHolders.withLock {
            for (moduleHolder in moduleHolders.values) {
                val data = mutableListOf<ImuData>()

                for (route in moduleHolder.routes)
                {
                    data.addAll(convertedDataMap[route].orEmpty())
                }

                moduleHolder.updateModule(data)
            }
        }
    }

    override suspend fun cancel() {
        serviceJob.cancel()
        serviceJob.join()
    }

    override suspend fun <State : Any> registerModule(
        moduleBuilder: () -> IModule<ImuData, State>,
        routes: Set<String>,
        identifier: String,
        stateType: KClass<State>,
    ): StateFlow<State?> {
        mutexModuleHolders.withLock {
            val existing = moduleHolders[identifier]
            if (existing != null) {
                if (existing.stateType != stateType) {
                    throw IllegalArgumentException("Overwriting module with different state type is prohibited")
                }
                @Suppress("UNCHECKED_CAST")
                val typedHolder = existing as ModuleHolder<State>
                typedHolder.overrideModule(moduleBuilder(), routes)
                return typedHolder.state
            }

            val newModule = moduleBuilder()
            val holder = ModuleHolder(newModule, routes, stateType)
            moduleHolders[identifier] = holder
            return holder.state
        }
    }

    override suspend fun deregisterModule(identifier: String) {
        mutexModuleHolders.withLock {
            val holder = moduleHolders.remove(identifier)
                ?: throw IllegalArgumentException("Module with identifier $identifier does not exist")
            holder.closeModule()
        }
    }

    override suspend fun contains(identifier: String): Boolean {
        mutexModuleHolders.withLock {
            return moduleHolders.contains(identifier)
        }
    }

    override suspend fun <State : Any> getModuleState(
        identifier: String,
        stateType: KClass<State>,
    ): StateFlow<State?> = mutexModuleHolders.withLock {
        getTypedHolder(identifier, stateType).state
    }

    override suspend fun <State : Any> modifyModule(
        identifier: String,
        stateType: KClass<State>,
        modifierModule: (IModule<ImuData, State>) -> Unit
    ) {
        mutexModuleHolders.withLock {
            getTypedHolder(identifier, stateType).modifyModule(modifierModule)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <State : Any> getTypedHolder(
        identifier: String,
        stateType: KClass<State>,
    ): ModuleHolder<State> {
        val holder = moduleHolders[identifier]
            ?: throw IllegalArgumentException("Module with identifier $identifier does not exist")

        if (holder.stateType != stateType) {
            throw ClassCastException(
                "Module with identifier $identifier has state ${holder.stateType}, requested $stateType"
            )
        }

        return holder as ModuleHolder<State>
    }

    override suspend fun resetModule(identifier: String) {
        mutexModuleHolders.withLock {
            with(moduleHolders[identifier]){
                if (this != null) {
                    this.resetModule()
                }else{
                    throw IllegalArgumentException("Module with identifier $identifier does not exist")
                }
            }
        }
    }

    private class ModuleHolder<State : Any>(
        private var module : IModule<ImuData, State>,
        routes: Set<String>,
        val stateType: KClass<State>,
    ){
        var routes: Set<String> = routes.toSet()
            private set

        private var _state : MutableStateFlow<State> = MutableStateFlow(startModule(module))
        val state : StateFlow<State?> = _state

        fun modifyModule(modifierModule: (IModule<ImuData, State>) -> Unit){
            modifierModule(module)
            _state.value = module.getState()
        }

        fun resetModule(){
            _state.value = module.reset()
        }

        fun updateModule(data:List<ImuData>){
            _state.value = module.update(data)
        }

        fun overrideModule(module: IModule<ImuData, State>, routes: Set<String>){
            val newState = if (this.module !== module) {
                val state = startModule(module)
                this.module.onClose()
                this.module = module
                state
            } else module.getState()
            this.routes = routes.toSet()
            _state.value = newState
        }

        fun closeModule() {
            module.onClose()
        }

        private fun startModule(module: IModule<ImuData, State>): State {
            try {
                module.onStart()
                return module.getState()
            } catch (exception: Exception) {
                module.onClose()
                throw exception
            }
        }
    }
}
