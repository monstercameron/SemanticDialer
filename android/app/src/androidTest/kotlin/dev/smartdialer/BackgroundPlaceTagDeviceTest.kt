package dev.smartdialer

import android.Manifest
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.UiDevice
import dev.smartdialer.PhoneDevice.callOf
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.send
import dev.smartdialer.PhoneDevice.waitForState
import dev.smartdialer.PhoneDevice.waitUntil
import dev.smartdialer.androiddata.calllog.callIdOf
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.feature.everyday.EverydayPage
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallState
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.nav.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/**
 * C-006. Run with `-e backgroundPlaceTags true` on a dedicated, unlocked test install. Run once
 * with foreground-only location access and once with background access. Changing the permission
 * requires a new instrumentation run. Both cases use the same saved place and mock fix.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundPlaceTagDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = PhoneDevice.context
    private val graph = PhoneDevice.graph
    private val location = checkNotNull(context.getSystemService(LocationManager::class.java))
    private val device = UiDevice.getInstance(PhoneDevice.instrumentation)
    private val place = Place(PlaceId("installed-place-${UUID.randomUUID()}"), "Installed test place", center = CENTER)
    private var network: TestNetwork? = null
    private var provider: String? = null
    private var oldMockMode: String? = null

    @Before
    fun prepare() {
        assumeTrue(PhoneDevice.asked("backgroundPlaceTags"))
        PhoneDevice.requireTestCalls(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE,
        )
        assumeTrue("Location must be on.", location.isLocationEnabled)
        val keyguard = checkNotNull(context.getSystemService(KeyguardManager::class.java))
        assumeTrue("Use an unlocked phone.", !keyguard.isKeyguardLocked)
        val notifications = checkNotNull(context.getSystemService(NotificationManager::class.java))
        assumeTrue("Allow incoming call notifications.", notifications.areNotificationsEnabled())
        assumeTrue(
            "Turn off Do Not Disturb.",
            notifications.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL,
        )
        network = TestNetwork(isolated = true)
    }

    @After
    fun putBack() {
        try {
            network?.close()
        } finally {
            try {
                provider?.let(location::removeTestProvider)
            } finally {
                oldMockMode?.let { mockMode(it) }
            }
        }
    }

    @Test
    fun aBackgroundFixTagsTheMatchingHistoryRow() {
        assumeTrue("Grant background location for this case.", backgroundGranted())
        setUpMockProvider()
        exercise(PlaceTag(place.id, place.name))
    }

    @Test
    fun foregroundOnlyPermissionLeavesTheBackgroundCallUntagged() {
        assumeTrue("Use foreground-only location for this case.", !backgroundGranted())
        setUpMockProvider()
        exercise(expected = null)
    }

    private fun backgroundGranted(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun exercise(expected: PlaceTag?) = runBlocking {
        val bundle = graph.realData.await()
        val recording = (bundle.consent.recordingSettings().first() as? Reading.Value)?.value
        assumeTrue(
            "Use the default disabled auto-recording settings.",
            recording != null && !recording.unknownNumbers &&
                !recording.allContacts && recording.selectedPeople.isEmpty(),
        )
        val data = graph.realData.repositories
        val tags = checkNotNull(bundle.callPlaces)
        val settings = data.settings.places
        val original = settings.value.value
        val provider = checkNotNull(provider)
        val feed = launch(Dispatchers.IO) {
            while (true) {
                pushLocation(provider)
                delay(250)
            }
        }
        try {
            data.places.save(place)
            settings.update { it.copy(tagging = true, chosenPlace = null) }
            device.pressHome()
            waitUntil("the dialer's activities to be in the background", check = ::inBackground)
            val background = launch(Dispatchers.Default) {
                while (true) {
                    assertTrue("A dialer activity came to the foreground during the fix.", inBackground())
                    delay(250)
                }
            }

            // Telecom starts the production RecordingHub. A test tagger would conceal a startup regression.
            checkNotNull(network).ring(NUMBER)
            waitForState(NUMBER, CallState.Ringing)
            val id = callOf(NUMBER).id
            val stamp = checkNotNull(onMain { graph.stamp(id) })
            assertTrue(stamp.createdAt > 0)
            val created = callIdOf(stamp.createdAt, stamp.number)
            if (expected != null) {
                withTimeout(15_000) { tags.tags().first { it[created] == expected } }
            } else {
                // Keep the call and the mock fix up past the production location timeout.
                delay(13_000)
            }
            assertTrue("A dialer activity came to the foreground during the fix.", inBackground())
            background.cancelAndJoin()

            send(id, CallAction.Answer)
            waitForState(NUMBER, CallState.Active)
            val connected = checkNotNull(onMain { graph.stamp(id) }).connectedAt
            val historyIds = if (connected > 0) listOf(created, callIdOf(connected, stamp.number)) else listOf(created)
            send(id, CallAction.End)
            val rowId = waitForHistory(data, historyIds)
            val row = withTimeout(15_000) { data.callLog.call(rowId).first { it != null && it.place == expected } }
            checkNotNull(row)
            assertEquals(CallKind.Incoming, row.kind)
            assertEquals(expected, row.place)
            assertEquals(expected, tags.tags().first()[rowId])
            val party = row.party as Party.Known
            val person = party.person ?: PersonId.ofNumber(party.number)
            assertRenderedHistory(data, person, expected)
        } finally {
            withContext(NonCancellable) {
                feed.cancelAndJoin()
                try {
                    settings.update { original }
                } finally {
                    data.places.delete(place.id)
                }
            }
        }
    }

    private fun assertRenderedHistory(data: Repositories, person: PersonId, expected: PlaceTag?) {
        val origin = DataOrigin.Real
        val destination = Destination.History(person)
        ActivityScenario.launch(ComponentActivity::class.java).use { screen ->
            repeat(2) { opening ->
                if (opening != 0) screen.recreate()
                screen.onActivity { activity ->
                    val navigator = Navigator(homeOrigin = origin).apply { open(destination) }
                    activity.setContent {
                        CompositionLocalProvider(
                            LocalRoute provides Route(destination, origin),
                            LocalRepositories provides data,
                            LocalTelecom provides graph.telecom(origin),
                            LocalFeatures provides graph.features,
                            LocalTimeSource provides graph.time,
                            LocalFix provides {},
                        ) {
                            SmartDialerTheme { EverydayPage(Page.History, navigator) }
                        }
                    }
                }
                val call = PhoneDevice.string("everyday_history_no_recording")
                compose.waitUntil(timeoutMillis = 15_000) {
                    compose.onAllNodes(hasText(call)).fetchSemanticsNodes().isNotEmpty()
                }
                if (expected == null) {
                    compose.onNodeWithText(place.name).assertDoesNotExist()
                } else {
                    compose.onNode(hasScrollAction()).performScrollToNode(hasText(expected.name))
                    compose.onNodeWithText(expected.name).assertIsDisplayed()
                }
            }
        }
    }

    private suspend fun waitForHistory(data: Repositories, ids: List<CallId>): CallId = withTimeout(15_000) {
        data.callLog.calls(limit = 20).first { calls -> calls.any { it.id in ids } }
            .first { it.id in ids }.id
    }

    private fun inBackground(): Boolean = onMain {
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).isEmpty()
    }

    @Suppress("DEPRECATION")
    private fun setUpMockProvider() {
        val output = PhoneDevice.shell("cmd appops get --user current ${context.packageName} MOCK_LOCATION")
        val mode = Regex("(?i)MOCK_LOCATION:\\s*(\\w+)").find(output)?.groupValues?.get(1)
            ?: "default".takeIf { "No operations" in output }
        assumeTrue("Unable to read the current mock-location app-op: $output", mode != null)
        oldMockMode = mode
        mockMode("allow")
        val enabled = location.getProviders(true)
        val name = listOf(
            LocationManager.FUSED_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
        ).firstOrNull { it in enabled }
        assumeTrue("No enabled provider is available to mock.", name != null)
        val selected = checkNotNull(name)
        try {
            location.addTestProvider(
                selected,
                false,
                false,
                false,
                false,
                true,
                true,
                true,
                Criteria.POWER_LOW,
                Criteria.ACCURACY_FINE,
            )
            provider = selected
            location.setTestProviderEnabled(selected, true)
        } catch (denied: SecurityException) {
            assumeNoException("The test cannot install a mock location provider.", denied)
        }
    }

    private fun pushLocation(provider: String) {
        location.setTestProviderLocation(
            provider,
            Location(provider).apply {
                latitude = CENTER.latitude
                longitude = CENTER.longitude
                accuracy = 3f
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            },
        )
    }

    private fun mockMode(mode: String) {
        PhoneDevice.shell("cmd appops set --user current ${context.packageName} MOCK_LOCATION $mode")
    }

    private companion object {
        const val NUMBER = "+12025550164"
        val CENTER = GeoPoint(27.0, -40.0)
    }
}
