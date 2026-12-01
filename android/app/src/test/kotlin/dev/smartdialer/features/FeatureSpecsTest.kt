package dev.smartdialer.features

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.DefaultFeatureRegistry
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeatureSpecsTest {
    private var dialer = false
    private val granted = mutableSetOf<String>()
    private val changes = DeviceChanges()

    @Test
    fun everyFeatureHasOneSpec() = runTest {
        val specs = featureSpecs(probes(StandardTestDispatcher(testScheduler)))
        assertEquals(FeatureId.entries.toList(), specs.map { it.id }.sortedBy { it.ordinal })
        // Building it also proves that no features require each other.
        DefaultFeatureRegistry(specs, backgroundScope)
    }

    @Test
    fun onlyCallsAndRecentsAreSwitchedOn() = runTest {
        val specs = featureSpecs(probes(StandardTestDispatcher(testScheduler)))
        assertEquals(setOf(FeatureId.Calls, FeatureId.Recents), specs.filter { it.enabled }.map { it.id }.toSet())
    }

    @Test
    fun recentsAsksForReadingAndWritingAndFollowsAChange() = runTest {
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        val recents = registry.state(FeatureId.Recents)
        runCurrent()
        assertEquals(
            CapabilityState.Paused(
                PauseReason.PermissionMissing,
                Fix.GrantPermissions(DATA_READ_PERMISSIONS + DATA_WRITE_PERMISSIONS),
            ),
            recents.value,
        )
        // Writing is not needed for the feature to work.
        granted += DATA_READ_PERMISSIONS
        changes.changed()
        runCurrent()
        assertEquals(CapabilityState.Available, recents.value)
    }

    @Test
    fun callsNeedThePhoneAppRoleAndThenThePermissions() = runTest {
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        val calls = registry.state(FeatureId.Calls)
        runCurrent()
        assertEquals(
            CapabilityState.Paused(PauseReason.NotDefaultDialer, Fix.BecomeDefaultDialer),
            calls.value,
        )
        dialer = true
        changes.changed()
        runCurrent()
        assertEquals(
            CapabilityState.Paused(PauseReason.PermissionMissing, Fix.GrantPermissions(CALL_PERMISSIONS)),
            calls.value,
        )
        granted += CALL_PERMISSIONS
        changes.changed()
        runCurrent()
        assertEquals(CapabilityState.Available, calls.value)
    }

    private fun probes(io: CoroutineDispatcher) = CheckingProbes({ dialer }, { it in granted }, changes.changes, io)
}
