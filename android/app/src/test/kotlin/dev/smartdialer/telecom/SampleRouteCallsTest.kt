package dev.smartdialer.telecom

import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.KeypadState
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomEvent
import dev.smartdialer.domain.telecom.VideoResult
import dev.smartdialer.domain.telecom.VoicemailResult
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import dev.smartdialer.sample.telecom.SimulatedTelecom
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A sample page is given the pretend phone and nothing else. These hold that against a real phone
 * that would take every call: the phone app role and the permission are there.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SampleRouteCallsTest {
    private val pretendEmergency = PhoneNumber("5550199")
    private val ordinary = PhoneNumber("5550134")

    /** The real phone, ready to call. It only counts. */
    private class ReadyPhone : PhoneSystem {
        val log = mutableListOf<String>()

        override fun blocker() = null

        override fun sims() = setOf(SimId("a"))

        override fun videoSims() = sims()

        override fun request(number: PhoneNumber, sim: SimId?): Boolean {
            log += "place ${number.raw}"
            return true
        }

        override fun requestVideo(number: PhoneNumber, sim: SimId?): Boolean {
            log += "video ${number.raw}"
            return true
        }

        override fun openSystemDialer(number: PhoneNumber): Boolean {
            log += "system ${number.raw}"
            return true
        }

        override fun voicemail(sim: SimId?): VoicemailResult {
            log += "voicemail"
            return VoicemailResult.Calling
        }
    }

    private object NoCalls : LiveCallControl {
        override val calls = MutableStateFlow(emptyList<PhoneCall>())
        override val audio = MutableStateFlow(CallAudio())
        override val keypad = MutableStateFlow(emptyMap<CallId, KeypadState>())
        override val events = emptyFlow<TelecomEvent>()
        override val accounts = MutableStateFlow(emptyList<Sim>())
        override val rtt = MutableStateFlow(emptyMap<CallId, RttSession>())

        override fun send(id: CallId, action: CallAction): ActionResult = ActionResult.Requested

        override fun setMuted(muted: Boolean): ActionResult = ActionResult.Requested

        override fun setRoute(route: AudioRouteId): ActionResult = ActionResult.Requested

        override fun silenceRinger(): ActionResult = ActionResult.Requested
    }

    @Test
    fun nothingAskedOfTheSamplePhoneReachesAReadyRealOne() = runTest {
        val real = ReadyPhone()
        // Made as in the app, so that both exist side by side.
        RealTelecomGateway(
            system = real,
            emergency = { it == pretendEmergency },
            readSims = { emptyList() },
            scope = backgroundScope,
            main = StandardTestDispatcher(testScheduler),
            live = NoCalls,
        )
        val sample = SamplePhone(SimulatedTelecom(TestTimeSource()::now))

        sample.place(ordinary)
        sample.place(pretendEmergency)
        sample.callVoicemail()
        sample.videoBlocker(ordinary)
        assertTrue(sample.placeVideo(ordinary) is VideoResult.Refused)

        assertEquals(emptyList<String>(), real.log)
    }

    @Test
    fun theRealGatewayStillCallsAsBefore() = runTest {
        val real = ReadyPhone()
        val gateway = RealTelecomGateway(
            system = real,
            emergency = { it == pretendEmergency },
            readSims = { emptyList() },
            scope = backgroundScope,
            main = StandardTestDispatcher(testScheduler),
            live = NoCalls,
        )

        assertEquals(PlaceResult.Placed(SimId("a")), gateway.place(ordinary, SimId("a")))
        // An emergency number is never tied to a SIM.
        assertEquals(PlaceResult.Placed(null), gateway.place(pretendEmergency, SimId("a")))
        gateway.callVoicemail()
        gateway.placeVideo(ordinary)
        gateway.placeVideo(pretendEmergency)

        assertEquals(listOf("place 5550134", "place 5550199", "voicemail", "video 5550134"), real.log)
    }

    // The only places that ask Android for a call sit behind core:domain's router, which keeps the
    // emergency rules: the app's calls to Android and the widgets' own.
    @Test
    fun onlyTheRoutersPhonesAskAndroidForACall() {
        val modules = File("..").walk()
            .onEnter { it.name != "build" }
            .filter { it.extension == "kt" && "${File.separator}main${File.separator}" in it.path }
            .toList()
        assertTrue(modules.size > 300)
        fun mentioning(pattern: String) =
            modules.filter { Regex(pattern).containsMatchIn(it.readText()) }.map { it.name }.sorted()

        assertEquals(
            listOf("AndroidDialer.kt", "WidgetPhone.kt"),
            mentioning("placeCall\\(|Intent\\.ACTION_CALL\\b|ACTION_CALL_EMERGENCY"),
        )
        // AndroidCallSystem is reached only through AndroidPhoneSystem, a router's phone.
        assertEquals(listOf("AndroidDialer.kt", "AndroidPhoneSystem.kt"), mentioning("\\bAndroidCallSystem\\b"))
        // Where a router is made, beside where it is written.
        assertEquals(
            listOf(
                "AndroidDialer.kt",
                "Placing.kt",
                "RealTelecomGateway.kt",
                "SimulatedTelecom.kt",
                "WidgetPhone.kt",
            ),
            mentioning("\\bOutgoingCallRouter\\("),
        )
    }

    // Unit tests run in the module's directory. The pages' modules must have no way to the phone
    // but the gateway they are given, and the activity must hand them no dialer of its own.
    @Test
    fun noPageHasAnotherWayToThePhone() {
        val dialing = Regex(
            "placeCall\\(|Intent\\.ACTION_CALL\\b|ACTION_CALL_EMERGENCY|SCHEME_VOICEMAIL|TelecomManager|KeypadDialer",
        )
        val sources = File("../feature").walk()
            .filter { it.extension == "kt" && "${File.separator}main${File.separator}" in it.path }
            .toList()
        assertTrue(sources.size > 50)
        assertEquals(emptyList<String>(), sources.filter { dialing.containsMatchIn(it.readText()) }.map { it.name })

        val activity = File("src/main/kotlin/dev/smartdialer/MainActivity.kt").readText()
        // The activity asks the dialer only why calls are blocked.
        assertEquals(
            listOf("blockedReason"),
            Regex("\\bdialer\\.(\\w+)").findAll(activity).map { it.groupValues[1] }.toList(),
        )
        assertTrue("provides dialer" !in activity)
    }
}
