package dev.smartdialer.features

import android.Manifest
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.DefaultFeatureRegistry
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.voicemail.GatedVoicemail
import dev.smartdialer.domain.voicemail.VoicemailBlock
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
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
    private var usable = true
    private val captured = MutableStateFlow<CapabilityState>(
        CapabilityState.Paused(PauseReason.NoCallAudio, Fix.RunAudioTest),
    )
    private val imported = MutableStateFlow(emptySet<ModelKind>())
    private val speaks = MutableStateFlow<CapabilityState>(
        CapabilityState.Paused(PauseReason.NoSpeechIntoCalls, Fix.RunAudioTest),
    )
    private val hears = MutableStateFlow<CapabilityState>(
        CapabilityState.Paused(PauseReason.NoCallAudio, Fix.RunAudioTest),
    )

    @Test
    fun everyFeatureHasOneSpec() = runTest {
        val specs = featureSpecs(probes(StandardTestDispatcher(testScheduler)))
        assertEquals(FeatureId.entries.toList(), specs.map { it.id }.sortedBy { it.ordinal })
        // Building it also proves that no features require each other.
        DefaultFeatureRegistry(specs, backgroundScope)
    }

    @Test
    fun onlyWhatIsWiredIsSwitchedOn() = runTest {
        val specs = featureSpecs(probes(StandardTestDispatcher(testScheduler)))
        assertEquals(
            setOf(
                FeatureId.Calls,
                FeatureId.Recents,
                FeatureId.Gestures,
                FeatureId.Portraits,
                FeatureId.Ringtones,
                FeatureId.Vibration,
                FeatureId.Blocking,
                FeatureId.SpamLists,
                FeatureId.Places,
                FeatureId.Backup,
                FeatureId.CallAudio,
                FeatureId.Recording,
                FeatureId.Transcripts,
                FeatureId.Summaries,
                FeatureId.RecordingBackup,
                FeatureId.CallerNames,
                FeatureId.TakeMessage,
                FeatureId.ManualScreening,
                FeatureId.AutoScreening,
                FeatureId.TypeToSpeak,
                FeatureId.Translation,
                FeatureId.VisualVoicemail,
            ),
            specs.filter { it.enabled }.map { it.id }.toSet(),
        )
    }

    @Test
    fun whatIsNotBuiltStaysOff() = runTest {
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        listOf(
            FeatureId.WatchAndCar,
        ).forEach { assertEquals(it.name, CapabilityState.NotEnabled, registry.state(it).value) }
    }

    /** The registry's answer is what the Records route's voicemail goes by. */
    @Test
    fun voicemailIsUsedExactlyWhileTheRegistrySaysItCanBe() = runTest {
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        var made = 0
        val voicemail = GatedVoicemail(
            {
                made++
                error("The phone's voicemail is not reached without the role.")
            },
            registry.state(FeatureId.VisualVoicemail),
        )
        val state = voicemail.inbox(limit = 1).first().state
        assertEquals(
            CapabilityState.Paused(PauseReason.NotDefaultDialer, Fix.BecomeDefaultDialer),
            registry.state(FeatureId.VisualVoicemail).value,
        )
        assertEquals(VoicemailState.Blocked(VoicemailBlock.NotDefaultPhoneApp), state)
        assertEquals(0, made)

        // The role is all it takes: no contacts or call permission.
        dialer = true
        changes.changed()
        runCurrent()
        assertEquals(CapabilityState.Available, registry.state(FeatureId.VisualVoicemail).value)
    }

    @Test
    fun theAssistantNeedsItsTestsModelsAndPermissions() = runTest {
        dialer = true
        granted += DATA_READ_PERMISSIONS + CALL_PERMISSIONS
        captured.value = CapabilityState.Available
        imported.value = setOf(ModelKind.Transcription)
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        val screening = registry.state(FeatureId.ManualScreening)
        val automatic = registry.state(FeatureId.AutoScreening)
        val message = registry.state(FeatureId.TakeMessage)
        val typing = registry.state(FeatureId.TypeToSpeak)

        fun assertMissing(reason: PauseReason, fix: Fix) {
            runCurrent()
            assertEquals(CapabilityState.Paused(reason, fix), message.value)
            assertEquals(
                CapabilityState.Paused(PauseReason.DependencyPaused(FeatureId.TakeMessage), fix),
                screening.value,
            )
        }

        assertMissing(PauseReason.NoSpeechIntoCalls, Fix.RunAudioTest)
        speaks.value = CapabilityState.Available
        assertMissing(PauseReason.NoCallAudio, Fix.RunAudioTest)
        hears.value = CapabilityState.Available
        assertMissing(PauseReason.ModelMissing, Fix.ImportModel(ModelKind.Voice))
        imported.value += ModelKind.Voice
        assertMissing(PauseReason.ModelMissing, Fix.ImportModel(ModelKind.LiveTranscription))
        runCurrent()
        assertEquals(CapabilityState.Available, typing.value)
        imported.value += ModelKind.LiveTranscription
        assertMissing(
            PauseReason.PermissionMissing,
            Fix.GrantPermissions(setOf(Manifest.permission.POST_NOTIFICATIONS)),
        )
        granted += ASSISTANT_PERMISSIONS
        changes.changed()
        runCurrent()
        assertEquals(CapabilityState.Available, message.value)
        assertEquals(CapabilityState.Available, screening.value)
        assertEquals(CapabilityState.Available, automatic.value)
    }

    @Test
    fun translationNeedsHearingTheCallerAndBothModelsButNoSpeech() = runTest {
        dialer = true
        granted += DATA_READ_PERMISSIONS + CALL_PERMISSIONS
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        val translation = registry.state(FeatureId.Translation)

        fun assertMissing(reason: PauseReason, fix: Fix) {
            runCurrent()
            assertEquals(CapabilityState.Paused(reason, fix), translation.value)
        }

        assertMissing(PauseReason.NoCallAudio, Fix.RunAudioTest)
        hears.value = CapabilityState.Available
        assertMissing(PauseReason.ModelMissing, Fix.ImportModel(ModelKind.LiveTranscription))
        imported.value = setOf(ModelKind.LiveTranscription)
        assertMissing(PauseReason.ModelMissing, Fix.ImportModel(ModelKind.Summary))
        imported.value += ModelKind.Summary
        runCurrent()
        assertEquals(CapabilityState.Available, translation.value)
    }

    @Test
    fun typingNeedsOnlySpeechIntoCallsAndAVoice() = runTest {
        // A phone that can speak into calls and cannot capture them.
        dialer = true
        granted += DATA_READ_PERMISSIONS + CALL_PERMISSIONS
        imported.value = setOf(ModelKind.Voice)
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        val typing = registry.state(FeatureId.TypeToSpeak)
        val recording = registry.state(FeatureId.Recording)
        runCurrent()
        assertEquals(CapabilityState.Paused(PauseReason.NoSpeechIntoCalls, Fix.RunAudioTest), typing.value)

        speaks.value = CapabilityState.Available
        runCurrent()
        assertEquals(CapabilityState.Available, typing.value)
        assertEquals(
            CapabilityState.Paused(PauseReason.DependencyPaused(FeatureId.CallAudio), Fix.RunAudioTest),
            recording.value,
        )

        // It is still a thing only the phone app does.
        dialer = false
        changes.changed()
        runCurrent()
        assertEquals(
            CapabilityState.Paused(PauseReason.DependencyPaused(FeatureId.Calls), Fix.BecomeDefaultDialer),
            typing.value,
        )
    }

    @Test
    fun recordingIsAvailableOnlyAfterTheCallAudioTest() = runTest {
        dialer = true
        granted += DATA_READ_PERMISSIONS + CALL_PERMISSIONS
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        val recording = registry.state(FeatureId.Recording)
        val transcripts = registry.state(FeatureId.Transcripts)
        runCurrent()
        assertEquals(
            CapabilityState.Paused(PauseReason.DependencyPaused(FeatureId.CallAudio), Fix.RunAudioTest),
            recording.value,
        )
        captured.value = CapabilityState.Available
        runCurrent()
        assertEquals(CapabilityState.Available, recording.value)
        assertEquals(
            CapabilityState.Paused(PauseReason.ModelMissing, Fix.ImportModel(ModelKind.Transcription)),
            transcripts.value,
        )
        imported.value = setOf(ModelKind.Transcription)
        runCurrent()
        assertEquals(CapabilityState.Available, transcripts.value)
    }

    @Test
    fun whatNeedsSavedDataPausesWhenItCannotBeOpened() = runTest {
        usable = false
        dialer = true
        granted += DATA_READ_PERMISSIONS + CALL_PERMISSIONS
        val registry = DefaultFeatureRegistry(
            featureSpecs(probes(StandardTestDispatcher(testScheduler))),
            backgroundScope,
        )
        val places = registry.state(FeatureId.Places)
        val recents = registry.state(FeatureId.Recents)
        runCurrent()
        assertEquals(CapabilityState.Paused(PauseReason.Unknown), places.value)
        // The phone's own data needs nothing saved.
        assertEquals(CapabilityState.Available, recents.value)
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

    private fun probes(io: CoroutineDispatcher) = CheckingProbes(
        { dialer },
        { it in granted },
        flow { emit(usable) },
        changes.changes,
        io,
        audio = { CallAudioProbes({ flowOf(CapabilityState.Available) }, { captured }, { speaks }, { hears }) },
        models = { imported },
    )
}
