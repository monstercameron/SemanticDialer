package dev.smartdialer.domain.capability

import dev.smartdialer.domain.capability.CapabilityState.Available
import dev.smartdialer.domain.capability.CapabilityState.NotEnabled
import dev.smartdialer.domain.capability.CapabilityState.Paused
import dev.smartdialer.domain.capability.FeatureId.Blocking
import dev.smartdialer.domain.capability.FeatureId.CallAudio
import dev.smartdialer.domain.capability.FeatureId.Calls
import dev.smartdialer.domain.capability.FeatureId.Recording
import dev.smartdialer.domain.capability.FeatureId.Transcripts
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultFeatureRegistryTest {
    private val noDialer = Paused(PauseReason.NotDefaultDialer, Fix.BecomeDefaultDialer)
    private val noShizuku = Paused(PauseReason.ShizukuNotRunning, Fix.StartShizuku)
    private val noModel = Paused(PauseReason.ModelMissing, Fix.ImportModel(ModelKind.Transcription))
    private val unknown = Paused(PauseReason.Unknown)

    /** A probe the test changes, which counts how often it is collected. */
    private class Probe(initial: CapabilityState) : CapabilityProbe {
        val current = MutableStateFlow(initial)
        var collections = 0

        override fun state(): Flow<CapabilityState> = current.onStart { collections++ }
    }

    private fun spec(
        id: FeatureId,
        vararg probes: CapabilityProbe,
        requires: Set<FeatureId> = emptySet(),
        enabled: Boolean = true,
    ) = FeatureSpec(id, enabled, requires, probes.toList())

    private fun TestScope.registry(vararg specs: FeatureSpec) = DefaultFeatureRegistry(specs.toList(), backgroundScope)

    /** Asks for the state, lets the probes answer and returns the result. */
    private fun TestScope.settled(registry: FeatureRegistry, id: FeatureId): CapabilityState {
        val state = registry.state(id)
        runCurrent()
        return state.value
    }

    @Test
    fun aFeatureWithNothingToCheckIsAvailableAtOnce() = runTest {
        val registry = registry(spec(Calls))

        assertEquals(Available, registry.state(Calls).value)
    }

    @Test
    fun aFeatureWithoutASpecIsNotEnabled() = runTest {
        val registry = registry(spec(Calls))

        FeatureId.entries.filter { it != Calls }.forEach {
            assertEquals(it.name, NotEnabled, registry.state(it).value)
        }
    }

    @Test
    fun aDisabledFeatureIsNotEnabledAndItsProbesAreNeverCollected() = runTest {
        val probe = Probe(Available)
        val registry = registry(spec(Calls, probe, enabled = false))

        assertEquals(NotEnabled, settled(registry, Calls))
        assertEquals(0, probe.collections)
    }

    @Test
    fun aDisabledFeatureIsNotEnabledEvenWhenARequirementIsPaused() = runTest {
        val registry = registry(
            spec(Calls, Probe(noDialer)),
            spec(Recording, requires = setOf(Calls), enabled = false),
        )

        assertEquals(NotEnabled, settled(registry, Recording))
    }

    @Test
    fun aDisabledRequirementMakesTheFeatureNotEnabled() = runTest {
        val probe = Probe(noModel)
        val registry = registry(
            spec(Calls, Probe(noDialer)),
            spec(CallAudio, enabled = false),
            spec(Recording, probe, requires = setOf(Calls, CallAudio)),
            spec(Transcripts, requires = setOf(Recording)),
        )

        assertEquals(NotEnabled, settled(registry, Recording))
        assertEquals(NotEnabled, settled(registry, Transcripts))
        assertEquals(0, probe.collections)
    }

    @Test
    fun aRequirementWithoutASpecMakesTheFeatureNotEnabled() = runTest {
        val registry = registry(spec(Recording, requires = setOf(CallAudio)))

        assertEquals(NotEnabled, settled(registry, Recording))
    }

    @Test
    fun allProbesAvailableMakesTheFeatureAvailable() = runTest {
        val registry = registry(spec(Calls, Probe(Available), Probe(Available)))

        assertEquals(Available, settled(registry, Calls))
    }

    @Test
    fun theFirstPausedProbeWins() = runTest {
        val first = Probe(Available)
        val second = Probe(noShizuku)
        val third = Probe(noModel)
        val registry = registry(spec(Recording, first, second, third))

        assertEquals(noShizuku, settled(registry, Recording))

        first.current.value = noDialer
        runCurrent()
        assertEquals(noDialer, registry.state(Recording).value)

        first.current.value = Available
        second.current.value = Available
        runCurrent()
        assertEquals(noModel, registry.state(Recording).value)

        third.current.value = Available
        runCurrent()
        assertEquals(Available, registry.state(Recording).value)
    }

    @Test
    fun aProbeMayReportNotEnabled() = runTest {
        val registry = registry(spec(Calls, Probe(NotEnabled), Probe(noModel)))

        assertEquals(NotEnabled, settled(registry, Calls))
    }

    @Test
    fun aPausedRequirementWinsOverAProbeAndKeepsItsFix() = runTest {
        val registry = registry(
            spec(Calls, Probe(noDialer)),
            spec(Recording, Probe(noModel), requires = setOf(Calls)),
        )

        assertEquals(
            Paused(PauseReason.DependencyPaused(Calls), Fix.BecomeDefaultDialer),
            settled(registry, Recording),
        )
    }

    @Test
    fun requirementsAreCheckedInBuildOrder() = runTest {
        val calls = Probe(noDialer)
        val registry = registry(
            spec(Calls, calls),
            spec(CallAudio, Probe(noShizuku)),
            spec(Recording, requires = linkedSetOf(CallAudio, Calls)),
        )

        assertEquals(
            Paused(PauseReason.DependencyPaused(Calls), Fix.BecomeDefaultDialer),
            settled(registry, Recording),
        )

        calls.current.value = Available
        runCurrent()
        assertEquals(
            Paused(PauseReason.DependencyPaused(CallAudio), Fix.StartShizuku),
            registry.state(Recording).value,
        )
    }

    @Test
    fun aPauseTravelsAlongAChainAndClearsAgain() = runTest {
        val calls = Probe(Available)
        val registry = registry(
            spec(Calls, calls),
            spec(Recording, requires = setOf(Calls)),
            spec(Transcripts, requires = setOf(Recording)),
        )
        assertEquals(Available, settled(registry, Transcripts))

        calls.current.value = noDialer
        runCurrent()
        assertEquals(
            Paused(PauseReason.DependencyPaused(Recording), Fix.BecomeDefaultDialer),
            registry.state(Transcripts).value,
        )

        calls.current.value = Available
        runCurrent()
        assertEquals(Available, registry.state(Transcripts).value)
    }

    @Test
    fun aPauseWithoutAFixStaysWithoutOne() = runTest {
        val registry = registry(
            spec(CallAudio, Probe(Paused(PauseReason.NoCallAudio))),
            spec(Recording, requires = setOf(CallAudio)),
        )

        assertEquals(Paused(PauseReason.DependencyPaused(CallAudio)), settled(registry, Recording))
    }

    @Test
    fun aProbeThatAnswersLateCountsAsUnknownUntilThen() = runTest {
        val slow = CapabilityProbe {
            flow {
                delay(1_000)
                emit(Available)
            }
        }
        val registry = registry(spec(Calls, slow))
        val state = registry.state(Calls)
        assertEquals(unknown, state.value)

        advanceTimeBy(1_000)
        assertEquals(unknown, state.value)

        runCurrent()
        assertEquals(Available, state.value)
    }

    @Test
    fun anUnansweredEarlierProbeHidesALaterPause() = runTest {
        val slow = CapabilityProbe {
            flow {
                delay(1_000)
                emit(Available)
            }
        }
        val registry = registry(spec(Recording, slow, Probe(noModel)))

        assertEquals(unknown, settled(registry, Recording))

        advanceTimeBy(1_001)
        assertEquals(noModel, registry.state(Recording).value)
    }

    @Test
    fun anUnknownRequirementIsNotReportedAsPaused() = runTest {
        val silent = CapabilityProbe { flow { } }
        val registry = registry(
            spec(Calls, silent),
            spec(Recording, requires = setOf(Calls)),
        )

        assertEquals(unknown, settled(registry, Recording))
    }

    @Test
    fun aKnownPauseOfARequirementShowsWithoutWaitingForProbes() = runTest {
        val registry = registry(
            spec(Calls, Probe(noDialer)),
            spec(Recording, Probe(Available), requires = setOf(Calls)),
        )
        settled(registry, Calls)

        assertEquals(
            Paused(PauseReason.DependencyPaused(Calls), Fix.BecomeDefaultDialer),
            registry.state(Recording).value,
        )
    }

    @Test
    fun aProbeThatFailsLaterPausesTheFeature() = runTest {
        val failing = CapabilityProbe {
            flow {
                emit(Available)
                delay(500)
                error("lost")
            }
        }
        val registry = registry(spec(Calls, failing))
        assertEquals(Available, settled(registry, Calls))

        advanceTimeBy(501)
        assertEquals(unknown, registry.state(Calls).value)
    }

    @Test
    fun aProbeThatCannotStartPausesOnlyItsOwnFeature() = runTest {
        val broken = CapabilityProbe { error("broken") }
        val registry = registry(spec(Calls, broken), spec(Blocking, Probe(Available)))

        assertEquals(unknown, settled(registry, Calls))
        assertEquals(Available, settled(registry, Blocking))
    }

    @Test
    fun aTimeoutInsideAProbePausesTheFeature() = runTest {
        val timingOut = CapabilityProbe {
            flow {
                emit(Available)
                withTimeout(100) { delay(200) }
            }
        }
        val registry = registry(spec(Calls, timingOut))
        assertEquals(Available, settled(registry, Calls))

        advanceTimeBy(101)
        assertEquals(unknown, registry.state(Calls).value)
    }

    @Test
    fun collectorsSeeEveryChange() = runTest {
        val probe = Probe(Available)
        val registry = registry(spec(Calls, probe))
        val seen = mutableListOf<CapabilityState>()
        backgroundScope.launch { registry.state(Calls).collect(seen::add) }
        runCurrent()

        probe.current.value = noDialer
        runCurrent()
        probe.current.value = Available
        runCurrent()

        assertEquals(listOf(unknown, Available, noDialer, Available), seen)
    }

    @Test
    fun probesAreCollectedOnlyOnceAFeatureIsAskedFor() = runTest {
        val calls = Probe(Available)
        val blocking = Probe(Available)
        val registry = registry(spec(Calls, calls), spec(Blocking, blocking))
        runCurrent()
        assertEquals(0, calls.collections)

        repeat(3) { settled(registry, Calls) }

        assertEquals(1, calls.collections)
        assertEquals(0, blocking.collections)
        assertSame(registry.state(Calls), registry.state(Calls))
    }

    @Test
    fun askingForAFeatureStartsWhatItRequires() = runTest {
        val calls = Probe(Available)
        val registry = registry(spec(Calls, calls), spec(Recording, requires = setOf(Calls)))

        settled(registry, Recording)
        settled(registry, Calls)

        assertEquals(1, calls.collections)
    }

    @Test
    fun twoSpecsForOneFeatureAreRejected() = runTest {
        assertThrows(IllegalArgumentException::class.java) { registry(spec(Calls), spec(Calls, enabled = false)) }
    }

    @Test
    fun aFeatureMayNotRequireItself() = runTest {
        val error = assertThrows(FeatureCycleException::class.java) {
            registry(spec(Calls, requires = setOf(Calls)))
        }

        assertEquals(listOf(Calls, Calls), error.cycle)
    }

    @Test
    fun aLongCycleIsReportedWithoutTheWayIntoIt() = runTest {
        val error = assertThrows(FeatureCycleException::class.java) {
            registry(
                spec(Calls, requires = setOf(CallAudio)),
                spec(CallAudio, requires = setOf(Recording)),
                spec(Recording, requires = setOf(Transcripts)),
                spec(Transcripts, requires = setOf(CallAudio)),
            )
        }

        assertEquals(listOf(CallAudio, Recording, Transcripts, CallAudio), error.cycle)
        assertEquals("Features require each other: CallAudio -> Recording -> Transcripts -> CallAudio", error.message)
    }

    @Test
    fun aCycleAmongDisabledFeaturesIsStillRejected() = runTest {
        assertThrows(FeatureCycleException::class.java) {
            registry(
                spec(Calls, requires = setOf(CallAudio), enabled = false),
                spec(CallAudio, requires = setOf(Calls), enabled = false),
            )
        }
    }

    @Test
    fun aSharedRequirementIsNotACycle() = runTest {
        val registry = registry(
            spec(Calls),
            spec(CallAudio, requires = setOf(Calls)),
            spec(Recording, requires = setOf(Calls, CallAudio)),
            spec(Transcripts, requires = setOf(Calls, Recording)),
        )

        assertEquals(Available, settled(registry, Transcripts))
    }

    @Test
    fun everyFeatureCanBeAddedWithOnlyASpec() = runTest {
        // One long chain through every feature, each requiring the one before it.
        val first = Probe(Available)
        val specs = FeatureId.entries.map { id ->
            val before = FeatureId.entries.getOrNull(id.ordinal - 1)
            FeatureSpec(
                id = id,
                enabled = true,
                requires = setOfNotNull(before),
                probes = if (before == null) listOf(first) else emptyList(),
            )
        }
        val registry = DefaultFeatureRegistry(specs, backgroundScope)
        val last = FeatureId.entries.last()
        assertEquals(Available, settled(registry, last))

        first.current.value = noDialer
        runCurrent()

        assertEquals(
            Paused(PauseReason.DependencyPaused(FeatureId.entries[last.ordinal - 1]), Fix.BecomeDefaultDialer),
            registry.state(last).value,
        )
    }

    @Test
    fun thereIsOneIdForEachBuildStep() {
        assertEquals(23, FeatureId.entries.size)
    }
}
