package dev.smartdialer.feature.settings.setup

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.feature.settings.MainDispatcherRule
import dev.smartdialer.feature.settings.watch
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.speech.InMemoryModelStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Instant

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SetupViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val notDefault = CapabilityState.Paused(PauseReason.NotDefaultDialer, Fix.BecomeDefaultDialer)
    private val features = FakeFeatureRegistry(
        mapOf(FeatureId.Calls to notDefault, FeatureId.Recents to CapabilityState.Available),
    )
    private var notifications = false
    private val models = InMemoryModelStore({ Instant.EPOCH })

    private fun TestScope.model(store: InMemoryModelStore? = models) =
        SetupViewModel(features, { notifications }, "notify", store).also { watch(it.state) }

    @Test
    fun theListShowsTheRealStateOfEachThing() = runTest {
        val state = model().state.value

        val phoneApp = SetupStatus.Needed(PauseReason.NotDefaultDialer, Fix.BecomeDefaultDialer)
        assertEquals(phoneApp, state.phoneApp)
        assertEquals(SetupStatus.Ready, state.contacts)
        assertEquals(
            SetupStatus.Needed(PauseReason.PermissionMissing, Fix.GrantPermissions(setOf("notify"))),
            state.notifications,
        )
        assertEquals(SetupStatus.NotEnabled, state.shizuku)
        assertEquals(SetupStatus.NotEnabled, state.audioTest)
        assertEquals(ModelCount(0), state.models)
    }

    @Test
    fun itFollowsTheFeaturesAndTheModels() = runTest {
        val model = model()

        features.set(FeatureId.Calls, CapabilityState.Available)
        models.import(listOf(FileRef("x")), ModelKind.Voice)
        advanceUntilIdle()

        assertEquals(SetupStatus.Ready, model.state.value.phoneApp)
        assertEquals(ModelCount(1), model.state.value.models)
    }

    @Test
    fun notificationsAreAskedAgainOnRefresh() = runTest {
        val model = model()
        notifications = true

        model.refresh()

        assertEquals(SetupStatus.Ready, model.state.value.notifications)
    }

    @Test
    fun withoutAModelStoreThereIsNoCount() = runTest {
        assertNull(model(store = null).state.value.models)
    }

    @Test
    fun aFailedAudioTestStillMeansShizukuRuns() {
        val noAudio = CapabilityState.Paused(PauseReason.NoCallAudio, Fix.RunAudioTest)
        assertEquals(SetupStatus.Ready, shizukuStatus(noAudio))
        val stopped = CapabilityState.Paused(PauseReason.ShizukuNotRunning, Fix.StartShizuku)
        assertEquals(SetupStatus.Needed(PauseReason.ShizukuNotRunning, Fix.StartShizuku), shizukuStatus(stopped))
        val waiting = CapabilityState.Paused(PauseReason.DependencyPaused(FeatureId.Calls))
        assertEquals(SetupStatus.Checking, shizukuStatus(waiting))
        assertEquals(SetupStatus.Checking, setupStatus(CapabilityState.Paused(PauseReason.Unknown)))
    }
}
