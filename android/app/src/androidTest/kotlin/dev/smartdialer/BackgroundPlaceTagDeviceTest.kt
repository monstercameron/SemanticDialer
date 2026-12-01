package dev.smartdialer

import android.Manifest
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
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.androiddata.calllog.CallPlaces
import dev.smartdialer.androiddata.calllog.callIdOf
import dev.smartdialer.androiddata.location.AndroidLocationSource
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.location.CurrentPlace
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
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.places.CallTagger
import dev.smartdialer.places.TagWorld
import dev.smartdialer.recording.findCallTag
import dev.smartdialer.testing.AppInstance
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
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
 * C-010. A background location from LocationManager is resolved during a real Telecom call.
 * The production tagger writes to a disposable encrypted database; the history repository joins
 * its saved tag to Android's actual row and the history page draws it. The test process cannot revoke its own
 * permission and keep running, so the negative case checks a call with no saved place.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundPlaceTagDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = PhoneDevice.context
    private val graph = PhoneDevice.graph
    private val location = checkNotNull(context.getSystemService(LocationManager::class.java))
    private val device = UiDevice.getInstance(PhoneDevice.instrumentation)
    private val place = Place(PlaceId("installed-location-fixture"), "Installed test place", center = CENTER)
    private val job = SupervisorJob()
    private var app: AppInstance? = null
    private var network: TestNetwork? = null
    private var provider: String? = null
    private var oldMockMode: String? = null

    @Before
    fun prepare() {
        PhoneDevice.requireTestCalls(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_PHONE_STATE,
        )
        assumeTrue("Location must be on.", location.isLocationEnabled)
        network = TestNetwork(isolated = true)
        runBlocking { app = AppInstance.open(context, "place-${UUID.randomUUID()}") }
    }

    @After
    fun putBack() {
        job.cancel()
        try {
            network?.close()
        } finally {
            try {
                provider?.let(location::removeTestProvider)
            } finally {
                oldMockMode?.let { mockMode(it) }
                app?.close()
            }
        }
    }

    @Test
    fun aBackgroundFixTagsTheMatchingHistoryRow() {
        setUpMockProvider()
        exercise(listOf(place), PlaceTag(place.id, place.name))
    }

    @Test
    fun aCallWithNoSavedPlaceHasNoHistoryTag() {
        exercise(emptyList(), expected = null)
    }

    private fun exercise(places: List<Place>, expected: PlaceTag?) = runBlocking {
        val instance = checkNotNull(app)
        places.forEach { instance.repositories.places.save(it) }
        val fixed = CompletableDeferred<PlaceTag?>()
        val tags = instance.callPlaces
        AndroidData(context, graph.dispatchers, CallPlaces { tags.tags() }).use { phone ->
            checkNotNull(network).ring(NUMBER)
            waitForState(NUMBER, CallState.Ringing)
            val id = callOf(NUMBER).id
            send(id, CallAction.Answer)
            waitForState(NUMBER, CallState.Active)
            device.pressHome()
            waitUntil("the dialer's activities to be in the background", check = ::inBackground)

            val current = CurrentPlace(AndroidLocationSource(context))
            val tagger = CallTagger(
                LiveCalls.board.calls,
                TagWorld(
                    stamp = graph::stamp,
                    tagNow = {
                        val saved = instance.repositories.places.places().first()
                        val tag = findCallTag(current, Reading.Value(saved), PlaceSettings())
                        fixed.complete(tag)
                        tag
                    },
                    logId = ::callIdOf,
                    save = tags::tag,
                ),
                CoroutineScope(Dispatchers.Main.immediate + job),
            )
            val stamp = checkNotNull(onMain { graph.stamp(id) })
            val historyIds = listOf(stamp.createdAt, stamp.connectedAt).filter { it > 0 }
                .map { callIdOf(it, stamp.number) }
            assertTrue(historyIds.isNotEmpty())
            tagger.start()
            val feed = provider?.let { name ->
                launch(Dispatchers.IO) {
                    while (!fixed.isCompleted) {
                        pushLocation(name)
                        delay(250)
                    }
                }
            }
            val seen = try {
                withTimeout(15_000) { fixed.await() }
            } finally {
                feed?.cancel()
            }
            assertTrue("A dialer activity came to the foreground during the fix.", inBackground())
            assertEquals(expected, seen)
            if (expected != null) {
                withTimeout(15_000) { tags.tags().first { all -> historyIds.all { all[it] == expected } } }
            }

            send(id, CallAction.End)
            val rowId = waitForHistory(phone, historyIds)
            val row = checkNotNull(withTimeout(15_000) { phone.callLog.call(rowId).first { it != null } })
            assertEquals(CallKind.Incoming, row.kind)
            assertEquals(expected, row.place)
            assertEquals(expected, tags.tags().first()[rowId])
            val party = row.party as Party.Known
            val person = party.person ?: PersonId.ofNumber(party.number)
            assertRenderedHistory(instance.repositories(phone), person, expected)
        }
    }

    private fun assertRenderedHistory(data: Repositories, person: PersonId, expected: PlaceTag?) {
        val origin = DataOrigin.Real
        val destination = Destination.History(person)
        ActivityScenario.launch(ComponentActivity::class.java).use { screen ->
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

    private suspend fun waitForHistory(phone: AndroidData, ids: List<CallId>): CallId = withTimeout(15_000) {
        phone.callLog.calls(limit = 20).first { calls -> calls.any { it.id in ids } }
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
