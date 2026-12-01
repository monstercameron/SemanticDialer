package dev.smartdialer.platform.audio

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.model.CallBearer
import dev.smartdialer.platform.audio.capability.AbilityStatus
import dev.smartdialer.platform.audio.capability.CallSetups
import dev.smartdialer.platform.audio.capability.PhoneAudioCapabilities
import dev.smartdialer.platform.audio.capability.SetupPart
import dev.smartdialer.platform.audio.capture.PrivilegedCallCapture
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.probe.AudioProbe
import dev.smartdialer.platform.audio.probe.ProbeConfirmation
import dev.smartdialer.platform.audio.probe.ProbeState
import dev.smartdialer.platform.audio.probe.ProbeStep
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.audio.speech.PrivilegedCallInjector
import dev.smartdialer.platform.audio.speech.SpeechPlayer
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val HEADSET = ordinaryCall(output = CallOutput.Bluetooth, device = "00:11:22:33:44:55")

/** Calls that differ from [HEADSET] in one thing that changes how their sound travels. */
private val OTHERS = mapOf(
    "another SIM" to HEADSET.copy(account = "sim-account-2"),
    "4G to 5G" to HEADSET.copy(bearer = CallBearer.Nr),
    "VoLTE to Wi-Fi calling" to HEADSET.copy(bearer = CallBearer.WifiCalling),
    "VoLTE to 3G" to HEADSET.copy(bearer = CallBearer.ThirdGeneration),
    "another headset" to HEADSET.copy(device = "66:77:88:99:AA:BB"),
    "the earpiece" to HEADSET.copy(output = CallOutput.Earpiece, device = null),
)

class QualificationTest {
    private val file = FakeProbeFile()
    private val shizuku = MutableStateFlow(ShizukuState.Ready)
    private val calls = FakeCalls(HEADSET)

    private fun phone(setups: CallSetups = setups()) = capabilities(results(file), shizuku, calls, setups)

    private fun PhoneAudioCapabilities.all(output: CallOutput) =
        listOf(canSpeakNotice(output), canRecord(output), canHearCaller(output))

    private fun proveHeadset() = results(file).prove(call = HEADSET)

    @Test
    fun aProofCountsForItsOwnConfiguration() {
        proveHeadset()
        assertEquals(listOf(true, true, true), phone().all(CallOutput.Bluetooth))
        assertTrue(phone().qualification(HEADSET).abilities.values.all { it == AbilityStatus.Works })
    }

    @Test
    fun noOtherSimNetworkOrOutputInheritsIt() {
        proveHeadset()
        val phone = phone()
        OTHERS.forEach { (what, call) ->
            calls.calls.value = listOf(call)
            assertEquals(what, listOf(false, false, false), phone.all(call.output))
            assertTrue(what, phone.qualification(call).abilities.values.all { it == AbilityStatus.NotTested })
        }
    }

    @Test
    fun aChangedSystemOrShizukuAsksForTheTestAgain() {
        proveHeadset()
        val changed = mapOf(
            "build" to setups(build = "maker/phone:17/NEW/2"),
            "security patch" to setups(patch = "2026-12-05"),
            "Shizuku" to setups(server = MutableStateFlow("uid 2000, api 13.6, app 1200")),
        )
        changed.forEach { (what, setups) ->
            val phone = phone(setups)
            assertEquals(what, listOf(false, false, false), phone.all(CallOutput.Bluetooth))
            assertTrue(
                what,
                phone.qualification(HEADSET).abilities.values.all { it == AbilityStatus.ChangedSinceTest },
            )
            assertTrue(what, phone.proven(AudioAbility.SpeakToCaller).isEmpty())
            assertTrue(what, phone.results.value.none(phone::countsNow))
        }
    }

    @Test
    fun anUnknownPartMeansNotQualified() {
        proveHeadset()
        val unknown = mapOf(
            SetupPart.Sim to HEADSET.copy(account = null),
            SetupPart.Network to HEADSET.copy(bearer = CallBearer.Unknown),
            SetupPart.BluetoothDevice to HEADSET.copy(device = null),
            SetupPart.Output to HEADSET.copy(output = CallOutput.Other),
        )
        val phone = phone()
        unknown.forEach { (part, call) ->
            calls.calls.value = listOf(call)
            assertEquals(listOf(false, false, false), phone.all(call.output))
            val found = phone.qualification(call)
            assertNull(found.setup)
            assertEquals(setOf(part), found.unknown)
        }
        listOf(
            setups(build = "unknown") to SetupPart.System,
            setups(patch = "") to SetupPart.System,
            setups(server = MutableStateFlow(null)) to SetupPart.Shizuku,
        ).forEach { (setups, part) ->
            assertNull(setups.of(HEADSET))
            assertEquals(setOf(part), setups.missing(HEADSET))
        }
    }

    @Test
    fun liveAnswersFollowTheCallsThereAreNow() {
        proveHeadset()
        val phone = phone()
        // No call: what was proven is listed, and nothing may be done.
        calls.endAll()
        assertEquals(listOf(false, false, false), phone.all(CallOutput.Bluetooth))
        assertEquals(1, phone.proven(AudioAbility.SpeakToCaller).size)
        // A ringing call alone is asked about as it is.
        calls.calls.value = listOf(HEADSET.copy(connected = false))
        assertTrue(phone.canSpeakNotice(CallOutput.Bluetooth))
        // A held call on another SIM does not decide for the connected one.
        val other = OTHERS.getValue("another SIM").copy(id = dev.smartdialer.model.CallId("other"))
        calls.calls.value = listOf(HEADSET, other.copy(connected = false, held = true))
        assertTrue(phone.canSpeakNotice(CallOutput.Bluetooth))
        // Of two connected calls, one unproven is enough to say no.
        calls.calls.value = listOf(HEADSET, other)
        assertEquals(false, phone.canSpeakNotice(CallOutput.Bluetooth))
    }

    @Test
    fun eachConfigurationKeepsItsOwnResult() {
        val store = results(file)
        store.prove(call = HEADSET)
        val second = OTHERS.getValue("another headset")
        store.prove(call = second)
        store.disprove(AudioAbility.SpeakToCaller, setupOf(second), AudioFailure.NotHeard)
        val phone = phone()
        assertEquals(AbilityStatus.Works, phone.status(AudioAbility.SpeakToCaller, setupOf(HEADSET)))
        assertEquals(AbilityStatus.DoesNotWork, phone.status(AudioAbility.SpeakToCaller, setupOf(second)))
    }

    @Test
    fun theFileKeepsCodesInPlaceOfTheSimAndHeadset() {
        proveHeadset()
        val saved = checkNotNull(file.text)
        assertTrue(!saved.contains("sim-account-1"))
        assertTrue(!saved.contains("00:11:22"))
        assertTrue(saved.contains(PATCH) && saved.contains(SERVER))
    }

    @Test
    fun resultsOfTheOlderFormatCountForNothing() {
        file.text = "smartdialer-audio-test 1\n$BUILD\tSpeakToCaller\tEarpiece\ttrue\tRedirect\t\t0\n"
        assertTrue(results(file).all.value.isEmpty())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChangeDuringUseTest {
    private val audio = FakeAudio()
    private val calls = FakeCalls(HEADSET)
    private val server = MutableStateFlow<String?>(SERVER)
    private val setups = setups(server = server)
    private val store = results().apply { prove(call = HEADSET) }
    private val phone = capabilities(store, calls = calls, setups = setups)
    private val failure = MutableStateFlow<AudioFailure?>(null)
    private val player = SpeechPlayer(audio, calls, FakeMute(), FakeFocus(), setups)
    private val injector = PrivilegedCallInjector(player, calls, phone.routes, true, failure)

    private val changes: List<Pair<String, () -> Unit>> = listOf<Pair<String, () -> Unit>>(
        "Shizuku" to { server.value = "uid 2000, api 13.6, app 1200" },
        "Shizuku unknown" to { server.value = null },
    ) + (OTHERS + ("unknown network" to HEADSET.copy(bearer = CallBearer.Unknown))).map { (what, call) ->
        what to { calls.calls.value = listOf(call) }
    }

    private fun reset() {
        server.value = SERVER
        calls.calls.value = listOf(HEADSET)
    }

    private fun TestScope.capture() = PrivilegedCallCapture(
        audio,
        calls,
        phone.routes,
        listOf(CaptureSide.Caller, CaptureSide.Own),
        TestTimeSource(testScheduler),
    )

    @Test
    fun captureStopsWhenTheConfigurationChanges() = runTest {
        val grant = grantRecording(CALL).grant
        val source = capture()
        changes.forEach { (what, change) ->
            reset()
            var ended: AudioFailure? = null
            val heard = mutableListOf<CallAudioChunk>()
            val job = launch {
                try {
                    source.capture(CALL, grant).collect { heard += it }
                } catch (failed: CallAudioException) {
                    ended = failed.failure
                }
            }
            runCurrent()
            val open = audio.captures.takeLast(2)
            change()
            open.first().hear(ByteArray(640) { 1 })
            runCurrent()
            assertTrue(what, job.isCompleted)
            assertEquals(what, AudioFailure.NotProven, ended)
            assertTrue(what, heard.isEmpty())
            assertTrue(what, open.all { it.closed })
        }
    }

    @Test
    fun speechStopsWhenTheConfigurationChanges() = runTest {
        changes.forEach { (what, change) ->
            reset()
            val result = async {
                injector.play(
                    CALL,
                    flow {
                        emit(CallAudioChunk(ByteArray(640) { 3 }, 16_000))
                        awaitCancellation()
                    },
                )
            }
            runCurrent()
            change()
            runCurrent()
            assertEquals(what, InjectResult.Interrupted, result.await())
            assertTrue(what, audio.speeches.last().closed)
        }
    }

    @Test
    fun aServerFoundChangedOnConnectingOpensNothing() = runTest {
        val late = dev.smartdialer.platform.audio.privileged.PrivilegedAudioProvider {
            server.value = "uid 2000, api 13.6, app 1200"
            audio
        }
        val speaking = PrivilegedCallInjector(
            SpeechPlayer(late, calls, FakeMute(), FakeFocus(), setups),
            calls,
            phone.routes,
            true,
            failure,
        )
        speaking.play(CALL, flowOf(CallAudioChunk(ByteArray(640) { 3 }, 16_000)))
        assertEquals(AudioFailure.SetupChanged, failure.value)
        server.value = SERVER
        val source = PrivilegedCallCapture(
            late,
            calls,
            phone.routes,
            listOf(CaptureSide.Caller),
            TestTimeSource(testScheduler),
        )
        val grant = grantRecording(CALL).grant
        var ended: AudioFailure? = null
        launch {
            try {
                source.capture(CALL, grant).collect {}
            } catch (failed: CallAudioException) {
                ended = failed.failure
            }
        }
        runCurrent()
        assertEquals(AudioFailure.NotProven, ended)
        assertTrue(audio.speeches.isEmpty() && audio.captures.isEmpty())
    }

    private fun TestScope.probe() = AudioProbe(
        audio,
        calls,
        player,
        store,
        MutableStateFlow(ShizukuState.Ready),
        null,
        TestTimeSource(testScheduler),
        setups,
    )

    private val sure = ProbeConfirmation(otherPersonAgreed = true, notAnEmergencyNumber = true)
    private val voice = dev.smartdialer.platform.audio.probe.ProbeVoice {
        flowOf(CallAudioChunk(ByteArray(64_000) { 1 }, 16_000))
    }

    @Test
    fun aCallWithAnUnknownPartIsNotTested() = runTest {
        val probe = probe()
        calls.calls.value = listOf(HEADSET.copy(bearer = CallBearer.Unknown))
        assertEquals(AudioFailure.UnknownSetup, probe.begin(CALL, sure, voice))
        server.value = null
        assertEquals(AudioFailure.ShizukuUnavailable, probe.begin(CALL, sure, voice))
        assertEquals(ProbeState.Idle, probe.state.value)
    }

    @Test
    fun aChangeBetweenOrDuringStepsSavesNothing() = runTest {
        audio.measurement = { _, _ -> Measurement(null, -20.0) }
        val before = store.all.value
        changes.filterNot { it.first == "the earpiece" }.forEach { (what, change) ->
            reset()
            val probe = probe()
            assertNull(what, probe.begin(CALL, sure, voice))
            probe.runStep()
            assertEquals(what, ProbeState.Waiting(ProbeStep.YouSpeak), probe.state.value)
            // During the second step.
            val running = launch { probe.runStep() }
            runCurrent()
            change()
            runCurrent()
            assertTrue(what, running.isCompleted)
            val interrupted = ProbeState.Interrupted(ProbeStep.YouSpeak, AudioFailure.SetupChanged)
            assertEquals(what, interrupted, probe.state.value)
            // And again while still changed.
            probe.runStep()
            assertEquals(what, interrupted, probe.state.value)
            probe.stop()
        }
        assertEquals(before, store.all.value)
        assertNotNull(before.firstOrNull())
    }
}
