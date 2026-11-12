package com.example.zpi_android.domain

import com.example.zpi_android.data.ImuData
import com.example.zpi_android.domain.module.IModule
import com.example.zpi_android.domain.module.IModuleService
import com.example.zpi_android.domain.module.ModuleService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

private fun TestScope.createService(
    source: MutableSharedFlow<ImuData>,
    updateFrequency: Int = 10,
    scope: CoroutineScope = backgroundScope,
    bufferCapacity: Int = 64
): IModuleService = ModuleService(
    source = source,
    scope = scope,
    comparator = compareBy { it.controllerTimestampUs },
    updateFrequency = updateFrequency,
    dispatcher = StandardTestDispatcher(testScheduler),
    timeSource = testScheduler.timeSource,
    bufferCapacity = bufferCapacity
)

private fun sample(deviceId: String, controllerTimestampUs: Long = 1): ImuData {
    return ImuData(
        deviceId = deviceId,
        controllerTimestampUs = controllerTimestampUs,
        receptionTimestampUs = controllerTimestampUs,
        refreshHz = 60,
        accelRangeRaw = 0,
        gyroRangeRaw = 0,
        accelX = 0,
        accelY = 0,
        accelZ = 0,
        gyroX = 0,
        gyroY = 0,
        gyroZ = 0,
    )
}

private suspend inline fun <reified Type : Exception> expectException(
    noinline action: suspend () -> Unit
) {
    try {
        action()
    } catch (exception: Exception) {
        if (exception is Type) {
            return
        }
        throw exception
    }

    fail("Expected ${Type::class.simpleName}")
}

private class TestModule : IModule<ImuData, Int> {
    private var state = 0
    val receivedData = mutableListOf<ImuData>()
    var updateCount = 0
        private set

    override fun update(data: List<ImuData>): Int {
        receivedData.addAll(data)
        updateCount++
        state += data.size
        return state
    }

    override fun getState(): Int = state

    override fun reset(): Int {
        state = 0
        return state
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ModuleServiceUnitTest {

    @Test
    fun shouldUpdateModuleWithProperData() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module1 = TestModule()
        val module2 = TestModule()
        val module3 = TestModule()

        service.registerModule({ module1 }, setOf("1", "2"), "module1", Int::class)
        service.registerModule({ module2 }, setOf("2", "3"), "module2", Int::class)
        service.registerModule({ module3 }, setOf("4"), "module3", Int::class)
        runCurrent()

        source.emit(sample("1"))
        source.emit(sample("2"))
        source.emit(sample("3"))
        advanceTimeBy(100.milliseconds)
        runCurrent()

        assertEquals(listOf("1", "2"), module1.receivedData.map { it.deviceId }.sorted())
        assertEquals(listOf("2", "3"), module2.receivedData.map { it.deviceId }.sorted())
        assertTrue(module3.receivedData.isEmpty())
    }

    @Test
    fun shouldUpdatesModuleStateAfterReceivingData() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module = TestModule()
        val state = service.registerModule({ module }, setOf("1"), "module", Int::class)
        runCurrent()
        assertEquals(0, state.value)

        source.emit(sample("1", controllerTimestampUs = 1))
        source.emit(sample("1", controllerTimestampUs = 2))
        advanceTimeBy(100.milliseconds)
        runCurrent()

        assertEquals(2, state.value)
        assertEquals(2, module.getState())
        assertEquals(2, service.getModuleState("module", Int::class).value)
    }

    @Test
    fun shouldResetModule() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module = TestModule()
        val state = service.registerModule({ module }, setOf("1"), "module", Int::class)
        runCurrent()

        source.emit(sample("1"))
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertEquals(1, state.value)

        service.resetModule("module")

        assertEquals(0, state.value)
        assertEquals(0, module.getState())
    }

    @Test
    fun shouldPublishesStateFlowChangesToObserver() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module = TestModule()
        val registeredState = service.registerModule({ module }, setOf("1"), "module", Int::class)
        val state = service.getModuleState("module", Int::class)
        val observedStates = mutableListOf<Int?>()
        assertSame(registeredState, state)

        backgroundScope.launch {
            state.collect { observedStates.add(it) }
        }
        runCurrent()

        assertEquals(listOf(0), observedStates)

        source.emit(sample("1", controllerTimestampUs = 1))
        advanceTimeBy(100.milliseconds)
        runCurrent()

        assertEquals(listOf(0, 1), observedStates)

        source.emit(sample("1", controllerTimestampUs = 2))
        advanceTimeBy(100.milliseconds)
        runCurrent()

        assertEquals(listOf(0, 1, 2), observedStates)

        service.resetModule("module")
        runCurrent()

        assertEquals(listOf(0, 1, 2, 0), observedStates)
    }

    @Test
    fun shouldRegistersResetsModifiesAndDeregistersModulesAtRuntime() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module1 = TestModule()
        val state1 = service.registerModule({ module1 }, setOf("1"), "module1", Int::class)
        runCurrent()

        source.emit(sample("1"))
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertEquals(1, state1.value)

        val module2 = TestModule()
        val state2 = service.registerModule({ module2 }, setOf("1"), "module2", Int::class)

        service.resetModule("module1")
        assertEquals(0, state1.value)

        service.modifyModule("module1", Int::class) {
            assertSame(module1, it)
            it.update(listOf(sample("1"), sample("1", controllerTimestampUs = 2)))
        }
        assertEquals(2, state1.value)
        assertEquals(0, state2.value)

        service.deregisterModule("module1")
        val updatesBeforeDeregister = module1.updateCount

        expectException<IllegalArgumentException>{
            service.getModuleState("module1", Int::class)
        }

        source.emit(sample("1", controllerTimestampUs = 3))
        advanceTimeBy(100.milliseconds)
        runCurrent()

        assertEquals(updatesBeforeDeregister, module1.updateCount)
        assertEquals(2, state1.value)
        assertEquals(1, state2.value)
    }

    @Test
    fun shouldStopsWhenCancelledOrWhenOwnerScopeEnds() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val ownerJob = Job(backgroundScope.coroutineContext[Job])
        val ownerScope = CoroutineScope(backgroundScope.coroutineContext + ownerJob)
        val service = createService(source, scope = ownerScope)
        val module = TestModule()
        val state = service.registerModule({ module }, setOf("1"), "module", Int::class)
        runCurrent()

        source.emit(sample("1"))
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertEquals(1, state.value)
        assertEquals(1, source.subscriptionCount.value)

        service.cancel()
        val updatesBeforeCancel = module.updateCount
        assertTrue(ownerJob.isActive)
        assertEquals(0, source.subscriptionCount.value)

        source.emit(sample("1", controllerTimestampUs = 2))
        advanceTimeBy(500.milliseconds)
        runCurrent()
        assertEquals(updatesBeforeCancel, module.updateCount)
        assertEquals(1, state.value)

        val nextService = createService(source, scope = ownerScope)
        val nextModule = TestModule()
        val nextState = nextService.registerModule({ nextModule }, setOf("1"), "next", Int::class)
        runCurrent()
        assertEquals(1, source.subscriptionCount.value)

        ownerJob.cancelAndJoin()
        val updatesBeforeOwnerEnds = nextModule.updateCount
        assertEquals(0, source.subscriptionCount.value)

        source.emit(sample("1", controllerTimestampUs = 3))
        advanceTimeBy(500.milliseconds)
        runCurrent()
        assertEquals(updatesBeforeOwnerEnds, nextModule.updateCount)
        assertEquals(0, nextState.value)
    }

    @Test
    fun shouldNotUpdateFasterThanConfiguredFrequency() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source, updateFrequency = 2)
        val module = TestModule()
        service.registerModule({ module }, setOf("1"), "module", Int::class)
        runCurrent()
        val initialUpdates = module.updateCount

        repeat(3) { iteration ->
            source.emit(sample("1", controllerTimestampUs = iteration.toLong() + 1))

            advanceTimeBy(499)
            runCurrent()
            assertEquals(initialUpdates + iteration, module.updateCount)

            advanceTimeBy(1)
            runCurrent()
            assertEquals(initialUpdates + iteration + 1, module.updateCount)
            assertEquals(iteration + 1, module.getState())
        }
    }

    @Test
    fun shouldThrowsForWrongStateTypeOrUnknownIdentifier() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module = TestModule()
        service.registerModule({ module }, setOf("1"), "module", Int::class)

        expectException<ClassCastException> {
            service.getModuleState("module", String::class)
        }

        var modifierWasCalled = false
        expectException<ClassCastException> {
            service.modifyModule("module", String::class) { modifierWasCalled = true }
        }
        assertTrue(!modifierWasCalled)

        expectException<IllegalArgumentException> {
            service.getModuleState("missing", Int::class)
        }
        expectException<IllegalArgumentException> {
            service.modifyModule("missing", Int::class) { modifierWasCalled = true }
        }
        assertTrue(!modifierWasCalled)

        expectException<IllegalArgumentException> {
            service.resetModule("missing")
        }
        expectException<IllegalArgumentException> {
            service.deregisterModule("missing")
        }

        assertEquals(0, service.getModuleState("module", Int::class).value)
    }

    @Test
    fun shouldKeepOnlyNewestDataInBuffer() = runTest {
        val bufferCapacity = 3
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source, bufferCapacity = bufferCapacity)
        val module = TestModule()
        val state = service.registerModule({ module }, setOf("1"), "module", Int::class)
        runCurrent()

        for (controllerTimestampUs in 1L..100L) {
            source.emit(sample("1", controllerTimestampUs = controllerTimestampUs))
        }

        source.emit(sample("1", controllerTimestampUs = 1))
        runCurrent()
        assertTrue(module.receivedData.isEmpty())

        advanceTimeBy(100.milliseconds)
        runCurrent()

        val receivedTimestamps = module.receivedData.map { it.controllerTimestampUs }.sorted()
        assertEquals(listOf(98L, 99L, 100L), receivedTimestamps)
        assertEquals(bufferCapacity, state.value)
    }

    @Test
    fun shouldNotifyObserversWhenModuleIsOverwritten() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module1 = TestModule()
        val state1 = service.registerModule({ module1 }, setOf("1"), "module1", Int::class)
        val observedStates = mutableListOf<Int?>()

        backgroundScope.launch {
            state1.collect { observedStates.add(it) }
        }
        runCurrent()
        assertEquals(listOf(0), observedStates)

        source.emit(sample("1", controllerTimestampUs = 1))
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertEquals(listOf(0, 1), observedStates)

        val module2 = TestModule()
        val state2 = service.registerModule({ module2 }, setOf("1"), "module1", Int::class)
        assertSame(state1, state2)
        runCurrent()

        assertEquals(listOf(0, 1, 0), observedStates)

        source.emit(sample("1", controllerTimestampUs = 2))
        advanceTimeBy(100.milliseconds)
        runCurrent()

        assertEquals(listOf(0, 1, 0, 1), observedStates)
    }

    @Test
    fun shouldNotAllowOverwritingModuleWithDifferentStateType() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module1 = TestModule()
        service.registerModule({ module1 }, setOf("1"), "module1", Int::class)

        val module2 = object : IModule<ImuData, String> {
            override fun update(data: List<ImuData>): String = ""
            override fun getState(): String = ""
            override fun reset(): String = ""
        }

        expectException<IllegalArgumentException> {
            service.registerModule({ module2 }, setOf("1"), "module1", String::class)
        }
    }
}
