package dev.smartdialer.testing.capability

import dev.smartdialer.domain.capability.CapabilityState.Available
import dev.smartdialer.domain.capability.CapabilityState.NotEnabled
import dev.smartdialer.domain.capability.CapabilityState.Paused
import dev.smartdialer.domain.capability.DefaultFeatureRegistry
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureSpec
import dev.smartdialer.domain.capability.PauseReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CapabilityFakesTest {
    private val paused = Paused(PauseReason.NotDefaultDialer)

    @Test
    fun theFakeProbeStartsAvailableAndKeepsTheLatestReport() = runTest {
        val probe = FakeCapabilityProbe()
        assertEquals(Available, probe.state().first())

        probe.report(paused)
        probe.report(NotEnabled)

        assertEquals(NotEnabled, probe.state().first())
    }

    @Test
    fun aSilentFakeProbeDrivesARegistry() = runTest {
        val probe = FakeCapabilityProbe(initial = null)
        val spec = FeatureSpec(FeatureId.Calls, enabled = true, probes = listOf(probe))
        val state = DefaultFeatureRegistry(listOf(spec), backgroundScope).state(FeatureId.Calls)
        runCurrent()
        assertEquals(Paused(PauseReason.Unknown), state.value)
        assertEquals(1, probe.collectorCount)

        probe.report(paused)
        runCurrent()
        assertEquals(paused, state.value)

        probe.report(Available)
        runCurrent()
        assertEquals(Available, state.value)
    }

    @Test
    fun theFakeRegistryIsNotEnabledUnlessToldOtherwise() {
        val registry = FakeFeatureRegistry(mapOf(FeatureId.Calls to Available))

        assertEquals(Available, registry.state(FeatureId.Calls).value)
        assertEquals(NotEnabled, registry.state(FeatureId.Recording).value)
    }

    @Test
    fun theFakeRegistryReportsChanges() = runTest {
        val registry = FakeFeatureRegistry()
        val seen = mutableListOf<Any>()
        backgroundScope.launch { registry.state(FeatureId.Blocking).collect { seen += it } }
        runCurrent()

        registry.set(FeatureId.Blocking, paused)
        runCurrent()

        assertEquals(listOf(NotEnabled, paused), seen)
    }
}
