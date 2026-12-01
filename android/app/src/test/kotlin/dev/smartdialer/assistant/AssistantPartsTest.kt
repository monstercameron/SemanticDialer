// The small decisions of the assistant's wiring.

package dev.smartdialer.assistant

import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.androiddata.UnavailableReason
import dev.smartdialer.data.AppFiles
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.phone.callId
import dev.smartdialer.phone.callKey
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.telecom.CallJudgement
import dev.smartdialer.platform.telecom.screening.CallTreatment
import dev.smartdialer.platform.telecom.screening.ScreeningOutcome
import dev.smartdialer.platform.telecom.screening.ScreeningVerdict
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** A phone's means of getting attention, each of which can be broken. */
internal class FakeAlertDevice : AlertDevice {
    val shown = mutableListOf<RingReason>()
    var sounds = 0
    var screens = 0
    var quiet = true
    var showing = false
    var cannotShow = false
    var cannotSound = false
    var cannotOpen = false

    override fun sound(call: CallId) {
        if (cannotSound) error("No sound.")
        sounds++
        quiet = false
    }

    override fun quiet(call: CallId) {
        quiet = true
    }

    override fun show(call: CallId, reason: RingReason): Boolean {
        if (cannotShow) return false
        shown += reason
        showing = true
        return true
    }

    override fun hide() {
        showing = false
    }

    override fun openScreen() {
        if (cannotOpen) error("No screen.")
        screens++
    }
}

class RingingAlertTest {
    private val device = FakeAlertDevice()
    private val alert = RingingAlert(device) {}
    private val call = CallId("live:7")

    @Test
    fun `it rings until stopped, and asking again only changes the reason`() {
        alert.ring(call, RingReason.CallerAnswered)
        alert.ring(call, RingReason.TimeLimit)
        assertEquals(listOf(RingReason.CallerAnswered, RingReason.TimeLimit), device.shown)
        assertEquals(1, device.sounds)
        assertEquals(1, device.screens)

        alert.stop(CallId("other"))
        assertFalse(device.quiet)
        alert.stop(call)
        assertTrue(device.quiet)
        assertFalse(device.showing)
    }

    @Test
    fun `one way of reaching the user is enough, and none is a failure`() {
        device.cannotShow = true
        device.cannotOpen = true
        alert.ring(call, RingReason.CallerSilent)
        assertEquals(1, device.sounds)
        alert.stopAll()
        assertTrue(device.quiet)

        device.cannotSound = true
        assertThrows(IllegalStateException::class.java) { alert.ring(call, RingReason.CallerSilent) }
    }
}

class AssistantAbilityTest {
    private val states = HashMap<FeatureId, CapabilityState>()
    private var saved = true
    private var shizuku = ShizukuState.Ready
    private var testing = false
    private var output = CallOutput.Earpiece
    private var hears = setOf(CallOutput.Earpiece)
    private var speaks = setOf(CallOutput.Earpiece)
    private var models = setOf(ModelKind.Voice, ModelKind.LiveTranscription)

    private val facts = AbilityFacts(
        feature = { states[it] ?: CapabilityState.Available },
        savedData = { saved },
        shizuku = { shizuku },
        testing = { testing },
        output = { output },
        hears = { it in hears },
        speaks = { it in speaks },
        models = { models },
    )

    private fun screening() = assistantBlocker(facts, AssistantMode.Screening)

    @Test
    fun `only everything proven lets the assistant work`() {
        assertNull(screening())
        assertNull(typingBlocker(facts, emergency = false))

        output = CallOutput.Bluetooth
        assertEquals(PauseReason.NoCallAudio, screening())
        assertEquals(PauseReason.NoSpeechIntoCalls, typingBlocker(facts, emergency = false))
        output = CallOutput.Earpiece
        speaks = emptySet()
        assertEquals(PauseReason.NoSpeechIntoCalls, screening())
        speaks = setOf(CallOutput.Earpiece)
        models = setOf(ModelKind.Voice)
        assertEquals(PauseReason.ModelMissing, screening())
        assertNull(typingBlocker(facts, emergency = false))
        models = setOf(ModelKind.LiveTranscription)
        assertEquals(PauseReason.ModelMissing, typingBlocker(facts, emergency = false))
        models = setOf(ModelKind.Voice, ModelKind.LiveTranscription)
        saved = false
        assertEquals(PauseReason.Unknown, screening())
        saved = true
        testing = true
        assertEquals(PauseReason.Unknown, screening())
        testing = false
        shizuku = ShizukuState.NotRunning
        assertEquals(PauseReason.ShizukuNotRunning, screening())
        shizuku = ShizukuState.NoPermission
        assertEquals(PauseReason.PermissionMissing, screening())
        shizuku = ShizukuState.Ready
        assertEquals(PauseReason.Unknown, typingBlocker(facts, emergency = true))
    }

    @Test
    fun `a phone that can only speak into calls can type to speak`() {
        hears = emptySet()
        assertEquals(PauseReason.NoCallAudio, screening())
        assertNull(typingBlocker(facts, emergency = false))
    }

    @Test
    fun `a paused feature gives the reason at the bottom of it`() {
        states[FeatureId.ManualScreening] =
            CapabilityState.Paused(PauseReason.DependencyPaused(FeatureId.TakeMessage))
        states[FeatureId.TakeMessage] = CapabilityState.Paused(PauseReason.ModelMissing)
        assertEquals(PauseReason.ModelMissing, screening())
        assertEquals(PauseReason.ModelMissing, assistantBlocker(facts, AssistantMode.TakingMessage))
        states[FeatureId.TakeMessage] = CapabilityState.NotEnabled
        assertEquals(PauseReason.Unknown, assistantBlocker(facts, AssistantMode.TakingMessage))
    }
}

class PhoneLookupTest {
    private val now = Instant.parse("2026-01-01T12:00:00Z")
    private val emergency = PhoneNumber("000-TEST-EMERGENCY")

    private fun called(number: PhoneNumber, ago: Duration) = DataResult.Ready(
        listOf(CallEntry(CallId("a"), Party.Known(number), CallKind.Outgoing, now - ago)),
    )

    @Test
    fun `an emergency call lately, or a history that cannot be read, means a callback may come`() {
        val check = { number: PhoneNumber -> number == emergency }
        assertTrue(emergencyCalledLately(called(emergency, Duration.ofMinutes(30)), now, check))
        assertFalse(emergencyCalledLately(called(emergency, Duration.ofHours(5)), now, check))
        assertFalse(emergencyCalledLately(called(PhoneNumber("+15550100"), Duration.ZERO), now, check))
        assertTrue(
            emergencyCalledLately(called(emergency, Duration.ZERO), now) { error("Cannot tell.") },
        )
        val unreadable = DataResult.Unavailable(UnavailableReason.ProviderFailed)
        assertTrue(emergencyCalledLately(unreadable, now, check))
    }

    @Test
    fun `a decision that was not made asks for nothing`() {
        val screened = ScreeningVerdict(CallTreatment.Ring, RuleReason.UnknownCaller, RuleAction.Screen)
        val judged = judgementOf(CallJudgement(screened, ContactStatus.NotContact), mayBeCallback = false)
        assertEquals(RuleAction.Screen, judged.decision.action)
        assertEquals(ContactStatus.NotContact, judged.caller.contact)
        assertFalse(judged.caller.possibleEmergencyCallback)

        val late = ScreeningVerdict(CallTreatment.Ring, outcome = ScreeningOutcome.TimedOut)
        val unmade = judgementOf(CallJudgement(late, ContactStatus.Unknown), mayBeCallback = false)
        assertEquals(RuleAction.Allow, unmade.decision.action)
        assertEquals(RuleReason.ContactsUnavailable, unmade.decision.reason)

        val callback = ScreeningVerdict(CallTreatment.Ring, RuleReason.EmergencyCallback)
        val protected = judgementOf(CallJudgement(callback, ContactStatus.NotContact), mayBeCallback = false)
        assertTrue(protected.caller.possibleEmergencyCallback)
    }

    @Test
    fun `a live call's key can be read back from its id`() {
        assertEquals(41, callKey(callId(41)))
        assertNull(callKey(CallId("sample:1")))
    }
}

class GreetingFileTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a saved greeting is read back into a call, and a broken file fails`() = runTest {
        val files = AppFiles(folder.root)
        val file = files.newFile(MediaKind.Greeting)
        val pcm = ByteArray(GREETING_RATE * 2 + 200) { (it % 7).toByte() }
        files.write(file).use { writeWav(it, pcm, GREETING_RATE) }

        val recordings = AppGreetingRecordings(files, Dispatchers.Unconfined)
        val pieces = recordings.read(file).toList()

        assertTrue(pieces.all { it.sampleRateHz == GREETING_RATE && it.channels == 1 })
        assertEquals(pcm.toList(), pieces.flatMap { it.pcm.toList() })

        val broken = files.newFile(MediaKind.Greeting)
        files.write(broken).use { it.write(ByteArray(100)) }
        listOf(broken, FileRef("media/greeting/none.bin")).forEach {
            val failure = runCatching { recordings.read(it).toList() }.exceptionOrNull()
            assertTrue("$failure", failure is IOException)
        }
    }
}
