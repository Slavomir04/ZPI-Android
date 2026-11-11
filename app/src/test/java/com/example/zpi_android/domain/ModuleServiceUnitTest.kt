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
    bufferCapacity: Int = 64,
    aggregatorFunction: (List<ImuData>) -> List<ImuData> = { it },
): IModuleService = ModuleService(
    source = source,
    scope = scope,
    comparator = compareBy { it.controllerTimestampUs },
    updateFrequency = updateFrequency,
    dispatcher = StandardTestDispatcher(testScheduler),
    timeSource = testScheduler.timeSource,
    bufferCapacity = bufferCapacity,
    aggregatorFunction = aggregatorFunction,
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

private class TestModule(
    private val startState: Int = 0,
) : IModule<ImuData, Int> {
    private var state = 0
    val receivedData = mutableListOf<ImuData>()
    var updateCount = 0
        private set
    var startCount = 0
        private set
    var closeCount = 0
        private set

    override fun onStart() {
        startCount++
        state = startState
    }

    override fun onClose() {
        closeCount++
    }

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
    fun shouldApplySharedFilteringToEveryModule() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source, aggregatorFunction = { rows ->
            rows.map { it.copy(accelX = 999) }
        })
        val raw = TestModule()
        val filtered = TestModule()
        service.registerModule({ raw }, setOf("1"), "raw", Int::class)
        service.registerModule({ filtered }, setOf("1"), "filtered", Int::class)
        runCurrent()
        val input = sample("1").copy(accelX = 100)
        source.emit(input)
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertEquals(listOf(input.copy(accelX = 999)), raw.receivedData)
        assertEquals(listOf(input.copy(accelX = 999)), filtered.receivedData)
    }

    @Test
    fun shouldStartModuleBeforePublishingItsInitialStateAndCloseOnDeregister() = runTest {
        val service = createService(MutableSharedFlow())
        val module = TestModule(startState = 7)

        val state = service.registerModule({ module }, setOf("1"), "module", Int::class)

        assertEquals(7, state.value)
        assertEquals(1, module.startCount)
        assertEquals(0, module.closeCount)

        service.resetModule("module")
        assertEquals(1, module.startCount)
        assertEquals(0, module.closeCount)

        service.deregisterModule("module")
        assertEquals(1, module.closeCount)
        assertTrue(!service.contains("module"))
        expectException<IllegalArgumentException> { service.deregisterModule("module") }
        assertEquals(1, module.closeCount)
    }

    @Test
    fun shouldUpsertModuleAndRoutesWithoutAdditionalFlag() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module = TestModule(startState = 7)
        val state = service.registerModule({ module }, setOf("1"), "module", Int::class)
        val replacement = TestModule(startState = 3)
        val replacedState = service.registerModule({ replacement }, setOf("2"), "module", Int::class)

        assertSame(state, replacedState)
        assertSame(state, service.getModuleState("module", Int::class))
        assertEquals(3, state.value)
        assertEquals(1, module.startCount)
        assertEquals(1, module.closeCount)
        assertEquals(1, replacement.startCount)
        runCurrent()
        source.emit(sample("1"))
        source.emit(sample("2"))
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertTrue(module.receivedData.isEmpty())
        assertEquals(listOf("2"), replacement.receivedData.map { it.deviceId })
        assertEquals(4, state.value)
    }

    @Test
    fun shouldClosePreviousModuleAndStartItsReplacement() = runTest {
        val service = createService(MutableSharedFlow())
        val previous = TestModule(startState = 1)
        val replacement = TestModule(startState = 2)
        val state = service.registerModule({ previous }, setOf("1"), "module", Int::class)

        val replacedState = service.registerModule({ replacement }, setOf("2"), "module", Int::class)

        assertSame(state, replacedState)
        assertEquals(2, state.value)
        assertEquals(1, previous.startCount)
        assertEquals(1, previous.closeCount)
        assertEquals(1, replacement.startCount)
        assertEquals(0, replacement.closeCount)

        service.deregisterModule("module")
        assertEquals(1, replacement.closeCount)
    }

    @Test
    fun shouldKeepActiveModuleIfReplacementFailsToStart() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val previous = TestModule()
        val state = service.registerModule({ previous }, setOf("1"), "module", Int::class)
        var failedModuleCloseCount = 0
        val replacement = object : IModule<ImuData, Int> {
            override fun onStart() { error("Cannot start module") }
            override fun onClose() { failedModuleCloseCount++ }
            override fun update(data: List<ImuData>) = 0
            override fun getState() = 0
            override fun reset() = 0
        }

        expectException<IllegalStateException> {
            service.registerModule({ replacement }, setOf("2"), "module", Int::class)
        }

        assertEquals(1, failedModuleCloseCount)
        assertEquals(0, previous.closeCount)
        runCurrent()
        source.emit(sample("1"))
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertEquals(1, state.value)
    }

    @Test
    fun shouldNotRestartTheSameInstanceWhenChangingRoutes() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val service = createService(source)
        val module = TestModule()
        val state = service.registerModule({ module }, setOf("1"), "module", Int::class)
        runCurrent()
        source.emit(sample("1"))
        advanceTimeBy(100.milliseconds)
        runCurrent()

        assertSame(state, service.registerModule({ module }, setOf("2"), "module", Int::class))
        assertEquals(1, module.startCount)
        assertEquals(0, module.closeCount)
        assertEquals(1, state.value)
        source.emit(sample("1", 2))
        source.emit(sample("2", 2))
        advanceTimeBy(100.milliseconds)
        runCurrent()
        assertEquals(listOf("1", "2"), module.receivedData.map { it.deviceId })
        service.deregisterModule("module")
        assertEquals(1, module.closeCount)
    }

    @Test
    fun shouldSortSamplesBeforeApplyingAggregation() = runTest {
        val source = MutableSharedFlow<ImuData>()
        val aggregated = mutableListOf<List<Long>>()
        val service = createService(source, aggregatorFunction = { samples ->
            aggregated.add(samples.map { it.controllerTimestampUs })
            samples
        })
        val module = TestModule()
        service.registerModule({ module }, setOf("1"), "module", Int::class)
        runCurrent()

        for (timestamp in listOf(3L, 1L, 4L, 2L)) source.emit(sample("1", timestamp))
        advanceTimeBy(100.milliseconds)
        runCurrent()

        assertEquals(listOf(listOf(1L, 2L, 3L, 4L)), aggregated)
        assertEquals(listOf(1L, 2L, 3L, 4L), module.receivedData.map { it.controllerTimestampUs })
    }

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

        var builderWasCalled = false
        expectException<IllegalArgumentException> {
            service.registerModule(
                { builderWasCalled = true; module2 }, setOf("1"), "module1", String::class,
            )
        }
        assertTrue(!builderWasCalled)
        assertEquals(1, module1.startCount)
        assertEquals(0, module1.closeCount)
    }
}
