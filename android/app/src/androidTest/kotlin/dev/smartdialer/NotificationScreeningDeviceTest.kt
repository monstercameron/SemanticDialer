package dev.smartdialer

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.smartdialer.PhoneDevice.callOf
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.waitForState
import dev.smartdialer.PhoneDevice.waitUntil
import dev.smartdialer.assistant.AssistantCoordinator
import dev.smartdialer.assistant.AssistantWorld
import dev.smartdialer.assistant.Judgement
import dev.smartdialer.assistant.NotificationScreening
import dev.smartdialer.domain.assistant.AssistantTask
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.RuleAction
import dev.smartdialer.models.KeepAlive
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.testing.assistant.AssistantRig
import dev.smartdialer.testing.assistant.STRANGER
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The real InCallService posts the notification and its PendingIntent opens the real CallActivity.
 * A fixture assistant makes the consent and capability changes repeatable without Shizuku or speech models.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class NotificationScreeningDeviceTest {
    private val context = PhoneDevice.context
    private val graph = PhoneDevice.graph
    private val device = UiDevice.getInstance(PhoneDevice.instrumentation)
    private val notifications = checkNotNull(context.getSystemService(NotificationManager::class.java))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var network: TestNetwork? = null
    private lateinit var fixture: ScreenFixture

    @Before
    fun prepare() {
        assumeTrue(
            "Use an unlocked test install with -e screenNotification true.",
            PhoneDevice.asked("screenNotification"),
        )
        PhoneDevice.requireTestCalls(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
        val keyguard = checkNotNull(context.getSystemService(KeyguardManager::class.java))
        assumeTrue("Use an unlocked phone.", !keyguard.isKeyguardLocked)
        assumeTrue("Allow call notifications.", notifications.areNotificationsEnabled())
        network = TestNetwork(isolated = true)
        onMain {
            fixture = ScreenFixture(scope)
            graph.notificationScreeningOverride = fixture
        }
    }

    @After
    fun finish() {
        try {
            network?.close()
        } finally {
            onMain {
                graph.notificationScreeningOverride = null
                scope.cancel()
            }
        }
    }

    @Test
    fun thePostedScreenButtonSelectsTheRingingCall() {
        device.pressHome()
        checkNotNull(network).ring(SECOND)
        waitForState(SECOND, CallState.Ringing)
        val selected = callOf(SECOND).id
        awaitScreenAction()

        assertTrue(device.openNotification())
        val label = PhoneDevice.string("notification_screen_call")
        checkNotNull(device.wait(Until.findObject(By.text(label)), 5_000L)).click()

        waitUntil("the selected call to reach the assistant") {
            onMain { CallAction.Answer in fixture.rig.phone.actionsOn(selected) }
        }
        onMain {
            assertEquals(listOf(selected), fixture.requests)
            assertEquals(listOf(selected to CallAction.Answer), fixture.rig.phone.sent)
            assertEquals(selected, fixture.rig.state?.call)
            assertEquals(AssistantTask.Screen(automatic = false), fixture.rig.state?.task)
        }
    }

    @Test
    fun aPostedScreenButtonRechecksConsentAndCapability() {
        checkNotNull(network).ring(FIRST)
        waitForState(FIRST, CallState.Ringing)
        val call = callOf(FIRST).id

        assertRefused(call) { fixture.consent = false }
        onMain {
            fixture.consent = true
            LiveCalls.changed()
        }
        assertRefused(call) { fixture.capable = false }
    }

    @Test
    fun anUnusedScreenActionBecomesStaleAsSoonAsTheCallStopsRinging() {
        val phone = checkNotNull(network)
        phone.ring(FIRST)
        waitForState(FIRST, CallState.Ringing)
        val first = callOf(FIRST).id
        val stale = awaitScreenAction()
        PhoneDevice.send(first, CallAction.Answer)
        waitForState(FIRST, CallState.Active)
        waitUntil("the incoming Screen action to be removed") { screenAction() == null }
        showCallScreen()

        // A wearable or another notification listener can still hold this unused PendingIntent.
        assertTrue(runCatching { stale.send() }.exceptionOrNull() is PendingIntent.CanceledException)
        onMain {
            assertTrue(fixture.requests.isEmpty())
            assertTrue(fixture.rig.phone.sent.isEmpty())
        }
        assertEquals(CallState.Active, PhoneDevice.stateOf(FIRST))

        PhoneDevice.send(first, CallAction.End)
        waitUntil("the old call to be removed") { PhoneDevice.calls().isEmpty() }
        phone.ring(SECOND)
        waitForState(SECOND, CallState.Ringing)
        val selected = callOf(SECOND).id
        showCallScreen()
        val current = awaitScreenAction()
        current.send()
        waitUntil("the current notification to screen its call") {
            onMain { fixture.rig.phone.actionsOn(selected) == listOf(CallAction.Answer) }
        }
        onMain { assertEquals(listOf(selected), fixture.requests) }
    }

    private fun assertRefused(call: CallId, change: () -> Unit) {
        showCallScreen()
        val action = awaitScreenAction()
        val previous = onMain {
            fixture.beforeRequest = change
            fixture.requests.size
        }
        action.send()
        waitUntil("the Screen action to reach the assistant") {
            onMain { fixture.requests.size == previous + 1 }
        }
        waitUntil("the refused Screen action to be removed") { screenAction() == null }
        onMain {
            assertEquals(call, fixture.requests.last())
            assertTrue(fixture.rig.phone.sent.isEmpty())
        }
        assertEquals(CallState.Ringing, PhoneDevice.stateOf(FIRST))
    }

    private fun showCallScreen() {
        onMain { checkNotNull(LiveCalls.service).onBringToForeground(false) }
        waitUntil("the call screen to be visible") { onMain { LiveCalls.callScreenShown } }
    }

    private fun awaitScreenAction(): PendingIntent {
        var found: PendingIntent? = null
        waitUntil("Android to post the Screen action") {
            found = screenAction()
            found != null
        }
        return checkNotNull(found)
    }

    private fun screenAction(): PendingIntent? {
        val label = PhoneDevice.string("notification_screen_call")
        return notifications.activeNotifications.asSequence()
            .filter { it.tag == null && it.notification.category == Notification.CATEGORY_CALL }
            .flatMap { it.notification.actions.orEmpty().asSequence() }
            .firstOrNull { it.title.toString() == label }
            ?.actionIntent
    }

    private class ScreenFixture(scope: CoroutineScope) : NotificationScreening {
        val rig = AssistantRig(TestScope(), scope)
        val requests = mutableListOf<CallId>()
        var consent = true
        var capable = true
        var beforeRequest: () -> Unit = {}

        private val coordinator = AssistantCoordinator(
            rig.assistant,
            rig.typing,
            AssistantWorld(
                calls = LiveCalls.board.calls,
                audio = rig.phone.audio,
                lookup = { Judgement(STRANGER, RuleDecision(RuleAction.Allow, RuleReason.NothingMatched)) },
                emergency = { it.emergencyCallback || it.emergencyUndecided },
                feature = {
                    when {
                        it != FeatureId.ManualScreening -> CapabilityState.NotEnabled
                        capable -> CapabilityState.Available
                        else -> CapabilityState.Paused(PauseReason.NoSpeechIntoCalls)
                    }
                },
                takeMessage = { rig.takeMessage.value.value },
                keepAlive = object : KeepAlive {
                    override fun begin() = Unit

                    override fun end() = Unit
                },
                ringingChanged = { LiveCalls.changed() },
                ownershipChanged = {},
                screeningAllowed = { consent },
            ),
            scope,
        )

        init {
            scope.launch {
                LiveCalls.board.calls.collect { calls ->
                    val ids = calls.mapTo(HashSet()) { it.id }
                    rig.phone.calls.value.filterNot { it.id in ids }.forEach { rig.phone.remove(it.id) }
                    for (call in calls) {
                        if (rig.phone.call(call.id) == null) {
                            rig.phone.add(call)
                        } else if (!rig.assistant.owns(call.id)) {
                            rig.phone.change(call.id) { call }
                        }
                    }
                }
            }
            coordinator.start()
        }

        override fun offersScreening(call: CallId) = coordinator.offersScreening(call)

        override fun screenFromNotification(call: CallId) {
            requests += call
            beforeRequest()
            beforeRequest = {}
            coordinator.screenFromNotification(call)
        }
    }

    private companion object {
        const val FIRST = "+14155550171"
        const val SECOND = "+14155550172"
    }
}
