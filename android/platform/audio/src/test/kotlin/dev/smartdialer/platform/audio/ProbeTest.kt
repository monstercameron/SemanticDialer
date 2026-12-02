package dev.smartdialer.platform.audio

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.platform.audio.capability.AbilityStatus
import dev.smartdialer.platform.audio.capability.CallSetups
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.probe.AudioProbe
import dev.smartdialer.platform.audio.probe.ProbeConfirmation
import dev.smartdialer.platform.audio.probe.ProbeResults
import dev.smartdialer.platform.audio.probe.ProbeState
import dev.smartdialer.platform.audio.probe.ProbeStep
import dev.smartdialer.platform.audio.probe.ProbeVoice
import dev.smartdialer.platform.audio.probe.SpeechAnswer
import dev.smartdialer.platform.audio.probe.judge
import dev.smartdialer.platform.audio.shizuku.ShizukuAccess
import dev.smartdialer.platform.audio.shizuku.ShizukuApi
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.audio.speech.SpeechPlayer
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

private val SURE = ProbeConfirmation(otherPersonAgreed = true, notAnEmergencyNumber = true)

@OptIn(ExperimentalCoroutinesApi::class)
class AudioProbeTest {
    private val audio = FakeAudio()
    private val calls = FakeCalls()
    private val mute = FakeMute()
    private val file = FakeProbeFile()
    private val store = results(file)
    private val abilities = capabilities(store, calls = calls)

    private val sentences = mutableListOf<String>()
    private val voice = ProbeVoice { text ->
        sentences += text
        flowOf(CallAudioChunk(ByteArray(64_000) { 1 }, 16_000))
    }

    /** The digits of the last test sentence. */
    private fun code() = sentences.last().substringAfter(":").filter { it.isDigit() }

    private fun TestScope.probe() = AudioProbe(
        audio,
        calls,
        SpeechPlayer(audio, calls, mute, FakeFocus(), setups()),
        store,
        MutableStateFlow(ShizukuState.Ready),
        mute,
        TestTimeSource(testScheduler),
        setups(),
        Random(1),
    )

    private var speaking = ProbeStep.TheySpeak

    /** A phone on which each side is loud only while its own person speaks. */
    private fun goodPhone() {
        audio.measurement = { side, _ ->
            val theirTurn = speaking == ProbeStep.TheySpeak
            val loud = (side == CaptureSide.Caller) == theirTurn
            Measurement(null, if (loud) -20.0 else -70.0)
        }
    }

    private suspend fun TestScope.step(probe: AudioProbe) {
        (probe.state.value as? ProbeState.Waiting)?.let { speaking = it.step }
        probe.runStep()
    }

    private suspend fun TestScope.toSpeech(probe: AudioProbe) {
        assertNull(probe.begin(CALL, SURE, voice))
        step(probe)
        step(probe)
        step(probe)
    }

    @Test
    fun needsBothConfirmationsAndAConnectedOrdinaryCall() = runTest {
        val probe = probe()
        assertEquals(AudioFailure.NotProven, probe.begin(CALL, SURE.copy(otherPersonAgreed = false), voice))
        assertEquals(AudioFailure.NotProven, probe.begin(CALL, SURE.copy(notAnEmergencyNumber = false), voice))
        calls.change { it.copy(emergency = true) }
        assertEquals(AudioFailure.EmergencyCall, probe.begin(CALL, SURE, voice))
        calls.change { it.copy(emergency = false, connected = false) }
        assertEquals(AudioFailure.CallNotConnected, probe.begin(CALL, SURE, voice))
        calls.endAll()
        assertEquals(AudioFailure.CallEnded, probe.begin(CALL, SURE, voice))
        probe.runStep()
        assertEquals(0, audio.connections)
    }

    @Test
    fun onlyARightAnswerAboutTheSpeechMakesTheNoticeSpeakable() = runTest {
        goodPhone()
        val probe = probe()
        assertEquals(false, abilities.canSpeakNotice(CallOutput.Earpiece))
        toSpeech(probe)
        assertEquals(ProbeState.Asking, probe.state.value)
        // Played and routed correctly, and still not proven.
        assertEquals(false, abilities.canSpeakNotice(CallOutput.Earpiece))
        assertTrue(abilities.canRecord(CallOutput.Earpiece))
        probe.answer(SpeechAnswer(code().toList().joinToString(" "), heardFromThisPhone = false))
        assertTrue(probe.state.value is ProbeState.Finished)
        assertTrue(abilities.canSpeakNotice(CallOutput.Earpiece))
        assertEquals(false, abilities.canSpeakNotice(CallOutput.Bluetooth))
        assertEquals(SpeechRoute.Redirect, abilities.routes.speechRoute(setupOf()))
        // The first way that worked for the caller.
        assertEquals(CaptureRoute.Redirect, abilities.routes.captureRoute(CaptureSide.Caller, setupOf()))
        // The microphone was muted while speaking and is open again.
        assertEquals(false, mute.muted)
        assertEquals(listOf(true, false), mute.changes)
    }

    @Test
    fun wrongNumbersTryTheNextWayThenFail() = runTest {
        goodPhone()
        val probe = probe()
        toSpeech(probe)
        probe.answer(SpeechAnswer("000000", heardFromThisPhone = false))
        assertEquals(ProbeState.Waiting(ProbeStep.Speech), probe.state.value)
        step(probe)
        assertEquals(SpeechRoute.DirectTelephony, audio.speeches.last().route)
        probe.answer(SpeechAnswer("", heardFromThisPhone = false))
        assertTrue(probe.state.value is ProbeState.Finished)
        assertEquals(AbilityStatus.DoesNotWork, abilities.status(AudioAbility.SpeakToCaller, setupOf()))
    }

    @Test
    fun soundFromThisPhoneEndsTheSpeechTestAsFailed() = runTest {
        goodPhone()
        val probe = probe()
        toSpeech(probe)
        probe.answer(SpeechAnswer(code(), heardFromThisPhone = true))
        assertEquals(false, abilities.canSpeakNotice(CallOutput.Earpiece))
        assertEquals(1, audio.speeches.size)
        assertEquals(
            AudioFailure.PlayedAloud,
            store.all.value.single { it.ability == AudioAbility.SpeakToCaller }.failure,
        )
    }

    @Test
    fun aRouteTheServiceRejectsIsSkippedWithoutAsking() = runTest {
        goodPhone()
        audio.speechRefusal = { AudioFailure.Unsupported }
        val probe = probe()
        toSpeech(probe)
        assertTrue(probe.state.value is ProbeState.Finished)
        assertEquals(AbilityStatus.DoesNotWork, abilities.status(AudioAbility.SpeakToCaller, setupOf()))
    }

    @Test
    fun aMicrophoneInPlaceOfTheCallerIsNotProof() = runTest {
        // Both PSTN captures hear whoever speaks; software loopback is not used in PSTN mode.
        audio.measurement = { _, route ->
            if (route == CaptureRoute.CommunicationLoopback) {
                Measurement(AudioFailure.Unsupported)
            } else {
                Measurement(null, -20.0)
            }
        }
        val probe = probe()
        assertNull(probe.begin(CALL, SURE, voice))
        step(probe)
        step(probe)
        assertEquals(false, abilities.canRecord(CallOutput.Earpiece))
        assertTrue(store.all.value.all { it.failure == AudioFailure.SidesNotSeparate })
    }

    @Test
    fun listeningOpensNoCaptureThatReturnsSound() = runTest {
        goodPhone()
        val probe = probe()
        assertNull(probe.begin(CALL, SURE, voice))
        step(probe)
        step(probe)
        assertTrue(audio.captures.isEmpty())
        assertEquals(10, audio.measured.size)
    }

    @Test
    fun theMicrophoneIsOpenedForTheUsersTurnAndRestored() = runTest {
        goodPhone()
        mute.state = true
        val probe = probe()
        probe.begin(CALL, SURE, voice)
        step(probe)
        step(probe)
        assertEquals(listOf(false, true), mute.changes)
    }

    @Test
    fun aCallThatEndsDuringAStepSavesNothing() = runTest {
        goodPhone()
        val probe = probe()
        probe.begin(CALL, SURE, voice)
        val running = launch { probe.runStep() }
        runCurrent()
        assertEquals(ProbeState.Running(ProbeStep.TheySpeak), probe.state.value)
        calls.endAll()
        runCurrent()
        assertTrue(running.isCompleted)
        assertEquals(ProbeState.Interrupted(ProbeStep.TheySpeak, AudioFailure.CallEnded), probe.state.value)
        assertNull(file.text)
    }

    @Test
    fun aChangedOutputInterrupts() = runTest {
        goodPhone()
        val probe = probe()
        probe.begin(CALL, SURE, voice)
        calls.change { it.copy(output = CallOutput.Bluetooth) }
        probe.runStep()
        assertEquals(ProbeState.Interrupted(ProbeStep.TheySpeak, AudioFailure.RouteChanged), probe.state.value)
    }

    @Test
    fun aDisturbanceIsNotAVerdictAndTheStepCanBeRunAgain() = runTest {
        audio.measurement = { _, _ -> Measurement(AudioFailure.ServiceLost) }
        val probe = probe()
        probe.begin(CALL, SURE, voice)
        probe.runStep()
        assertEquals(ProbeState.Interrupted(ProbeStep.TheySpeak, AudioFailure.ServiceLost), probe.state.value)
        assertNull(file.text)
        goodPhone()
        probe.runStep()
        assertEquals(ProbeState.Waiting(ProbeStep.YouSpeak), probe.state.value)
    }

    @Test
    fun stoppingEndsTheTest() = runTest {
        goodPhone()
        val probe = probe()
        probe.begin(CALL, SURE, voice)
        val running = launch { probe.runStep() }
        advanceTimeBy(1_000)
        probe.stop()
        runCurrent()
        assertTrue(running.isCompleted)
        assertEquals(ProbeState.Idle, probe.state.value)
        assertNull(file.text)
    }

    @Test
    fun aVoiceThatSaysTooLittleProvesNothing() = runTest {
        goodPhone()
        val probe = probe()
        probe.begin(CALL, SURE, { flowOf(CallAudioChunk(ByteArray(320) { 1 }, 16_000)) })
        step(probe)
        step(probe)
        step(probe)
        assertEquals(ProbeState.Interrupted(ProbeStep.Speech, AudioFailure.BadAudio), probe.state.value)
        assertEquals(AbilityStatus.NotTested, abilities.status(AudioAbility.SpeakToCaller, setupOf()))
    }

    @Test
    fun theReportNamesNoCallOrNumber() = runTest {
        goodPhone()
        val probe = probe()
        probe.checkSetup()
        toSpeech(probe)
        probe.answer(SpeechAnswer(code(), heardFromThisPhone = false))
        val report = probe.report()
        assertEquals(BUILD, report.build)
        val spoke = report.results.single { it.result.ability == AudioAbility.SpeakToCaller }
        assertTrue(spoke.counts)
        assertEquals(setupOf(), spoke.result.setup)
        assertEquals("Redirect", spoke.result.route)
        val everything = report.toString() + report.results.map { it.result.setup }
        assertTrue(!everything.contains(CALL.value))
        assertTrue(!everything.contains("sim-account-1"))
    }

    @Test
    fun judgesBySpeechAndSilence() {
        val loud = Measurement(null, -20.0)
        assertNull(judge(loud, Measurement(null, -31.0)))
        assertEquals(AudioFailure.SidesNotSeparate, judge(loud, Measurement(null, -25.0)))
        assertEquals(AudioFailure.NoSound, judge(Measurement(null, -60.0), Measurement(null, -100.0)))
        assertEquals(AudioFailure.Unsupported, judge(Measurement(AudioFailure.Unsupported), loud))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CapabilitiesTest {
    private val file = FakeProbeFile()
    private val shizuku = MutableStateFlow(ShizukuState.Ready)

    private val calls = FakeCalls()

    private fun phone(store: ProbeResults = results(file), setups: CallSetups = setups()) =
        capabilities(store, shizuku, calls, setups)

    @Test
    fun nothingIsAbleBeforeATest() {
        val phone = phone()
        CallOutput.entries.forEach {
            assertEquals(false, phone.canSpeakNotice(it))
            assertEquals(false, phone.canRecord(it))
        }
    }

    @Test
    fun resultsSurviveARestartButNotASystemUpdate() {
        results(file).prove()
        assertTrue(phone().canSpeakNotice(CallOutput.Earpiece))
        val updated = phone(setups = setups(build = "maker/phone:17/NEW/2"))
        assertEquals(false, updated.canSpeakNotice(CallOutput.Earpiece))
        assertEquals(
            AbilityStatus.ChangedSinceTest,
            updated.qualification(ordinaryCall()).abilities[AudioAbility.SpeakToCaller],
        )
    }

    @Test
    fun aDamagedFileMeansNothingWasTested() {
        results(file).prove()
        file.text = file.text + "garbage\n"
        assertEquals(false, phone().canSpeakNotice(CallOutput.Earpiece))
        file.text = "another format\n"
        assertEquals(false, phone().canSpeakNotice(CallOutput.Earpiece))
    }

    @Test
    fun aResultThatCannotBeSavedIsNotTakenOn() {
        val store = results(file)
        file.broken = true
        assertTrue(runCatching { store.prove(AudioAbility.SpeakToCaller) }.isFailure)
        assertEquals(false, phone(store).canSpeakNotice(CallOutput.Earpiece))
    }

    @Test
    fun needsShizukuEveryTime() {
        results(file).prove()
        val phone = phone()
        shizuku.value = ShizukuState.NotRunning
        assertEquals(false, phone.canSpeakNotice(CallOutput.Earpiece))
    }

    @Test
    fun probesSayWhatIsMissing() = runTest {
        val store = results(file)
        val phone = phone(store)
        assertEquals(
            CapabilityState.Paused(PauseReason.NoSpeechIntoCalls, Fix.RunAudioTest),
            phone.speechProbe().state().first(),
        )
        assertEquals(
            CapabilityState.Paused(PauseReason.NoCallAudio, Fix.RunAudioTest),
            phone.recordingProbe().state().first(),
        )
        store.prove(AudioAbility.HearCaller)
        assertEquals(CapabilityState.Available, phone.hearingProbe().state().first())
        assertTrue(phone.recordingProbe().state().first() is CapabilityState.Paused)
        store.prove()
        assertEquals(CapabilityState.Available, phone.recordingProbe().state().first())
        shizuku.value = ShizukuState.NoPermission
        assertEquals(
            CapabilityState.Paused(PauseReason.PermissionMissing, Fix.StartShizuku),
            phone.speechProbe().state().first(),
        )
        shizuku.value = ShizukuState.NotInstalled
        assertEquals(
            CapabilityState.Paused(PauseReason.ShizukuNotRunning, Fix.StartShizuku),
            phone.shizukuProbe().state().first(),
        )
    }
}

private class Api : ShizukuApi {
    var installed = true
    var running = true
    var version = 13
    var allowed = true
    var dies = false
    var asked = 0
    var changed: () -> Unit = {}
    var identity: String? = SERVER

    override fun installed() = installed

    override fun identity() = identity

    override fun running() = running

    override fun version(): Int = if (dies) error("dead") else version

    override fun allowed() = allowed

    override fun requestPermission() {
        asked++
    }

    override fun watch(changed: () -> Unit) {
        this.changed = changed
    }
}

class ShizukuAccessTest {
    private val api = Api()

    @Test
    fun tellsTheStatesApart() {
        val access = ShizukuAccess(api)
        fun after(change: Api.() -> Unit): ShizukuState {
            api.change()
            api.changed()
            return access.state.value
        }
        assertEquals(ShizukuState.Ready, access.state.value)
        assertEquals(ShizukuState.NoPermission, after { allowed = false })
        assertEquals(ShizukuState.Outdated, after { version = 12 })
        assertEquals(ShizukuState.NotRunning, after { running = false })
        assertEquals(ShizukuState.NotInstalled, after { installed = false })
        assertEquals(
            ShizukuState.NotRunning,
            after {
                running = true
                dies = true
            },
        )
    }

    @Test
    fun namesTheServerOnlyWhileReadyAndSeesItChange() {
        val access = ShizukuAccess(api)
        assertEquals(SERVER, access.server.value)
        api.identity = "uid 0, api 13.5, app 1100"
        api.changed()
        assertEquals("uid 0, api 13.5, app 1100", access.server.value)
        api.running = false
        api.changed()
        assertNull(access.server.value)
        api.running = true
        api.identity = null
        api.changed()
        assertEquals(ShizukuState.Ready, access.state.value)
        assertNull(access.server.value)
    }

    @Test
    fun asksForPermissionOnlyWhenThatIsMissing() {
        val access = ShizukuAccess(api)
        access.requestPermission()
        api.allowed = false
        access.requestPermission()
        api.running = false
        access.requestPermission()
        assertEquals(1, api.asked)
    }
}
