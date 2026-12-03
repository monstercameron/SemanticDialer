// Puts the assistant and type-to-speak together from the phone's parts, as the header of
// core:domain's CallAssistant describes. The process keeps one, for real calls only.

package dev.smartdialer.assistant

import android.app.Application
import android.util.Log
import dev.smartdialer.R
import dev.smartdialer.aftercall.sideOf
import dev.smartdialer.androiddata.DataResult
import dev.smartdialer.data.RealData
import dev.smartdialer.domain.assistant.AssistantAbilities
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.AssistantPorts
import dev.smartdialer.domain.assistant.CallAssistant
import dev.smartdialer.domain.assistant.CallOpenings
import dev.smartdialer.domain.assistant.GreetingRecordings
import dev.smartdialer.domain.assistant.SpeechTurns
import dev.smartdialer.domain.assistant.TypeToSpeak
import dev.smartdialer.domain.assistant.TypingAbility
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.RandomIds
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.speech.AudioSide
import dev.smartdialer.domain.speech.AudioSource
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Speaker
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.telecom.CallJudgement
import dev.smartdialer.recording.CallAudioKeepAlive
import dev.smartdialer.recording.RecordingHub
import dev.smartdialer.recording.callOutput
import dev.smartdialer.ringing.CallAlertRinger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "SmartDialerAssistant"

/** How long a first call waits for the checks of the phone to answer. */
private const val READY_MILLIS = 3_000L

private val ASSISTANT_FEATURES = listOf(
    FeatureId.TakeMessage,
    FeatureId.ManualScreening,
    FeatureId.AutoScreening,
    FeatureId.TypeToSpeak,
)

/** What the hub takes from the app. */
internal class AssistantParts(
    val app: Application,
    val dispatchers: AppDispatchers,
    val time: TimeSource,
    /** Lives as long as the process, off the main thread. */
    val processScope: CoroutineScope,
    val recording: RecordingHub,
    /** The phone itself, never the controls the user's screens are given. */
    val phone: TelecomGateway,
    val data: RealData,
    val features: () -> FeatureRegistry,
    val models: () -> ModelStore,
    val voice: () -> Voice,
    val turns: SpeechTurns,
    val openings: CallOpenings,
    val greetings: GreetingRecordings,
    /** An emergency call, or one that may be a call back after one. In doubt, true. */
    val emergency: (PhoneCall) -> Boolean,
    /** Throws when the phone cannot tell. */
    val isEmergencyNumber: (PhoneNumber) -> Boolean,
    /** The newest calls the user made. */
    val outgoingCalls: suspend () -> DataResult<List<CallEntry>>,
    /** The rules' answer for a live call, or null when it cannot be had. */
    val judge: suspend (CallId) -> CallJudgement?,
    /** Which calls the app's ringing leaves out may have changed. */
    val ringingChanged: () -> Unit,
    /** Kept told which call the assistant has, in case this process ends during it. */
    val stranded: StrandedCalls,
    /** Rings the user for a call the assistant gives back. */
    val alertRinger: CallAlertRinger,
)

/** Make it and use it on the main thread. Making it starts nothing: [start] does. */
internal class AssistantHub(private val parts: AssistantParts) {
    private val app = parts.app
    private val repositories = parts.data.repositories
    private val system = parts.recording.system

    private val main = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Main.immediate +
            CoroutineExceptionHandler { _, failed ->
                Log.w(TAG, "The assistant failed: ${failed.javaClass.simpleName}")
            },
    )

    private val models: StateFlow<Set<ModelKind>> = parts.models().models()
        .map { all -> all.map { it.kind }.toSet() }
        .catch { emit(emptySet()) }
        .stateIn(parts.processScope, SharingStarted.Eagerly, emptySet())

    private val alert = RingingAlert(AndroidAlertDevice(app, parts.alertRinger))

    private val archive = AppAssistantArchive(
        data = {
            val bundle = parts.data.await()
            bundle.messageWriter?.let { MessageData(it, bundle.repositories.messages) }
        },
        sound = { grant, ledger, audio -> system.messageRecorder(ledger).save(grant, audio) },
        ids = RandomIds,
        missingWords = ::writeDownLater,
    )

    private val history = AppAssistantHistory(
        notes = repositories.notes,
        name = ::nameOf,
        kept = archive::takeKept,
        tag = { mode ->
            app.getString(
                if (mode == AssistantMode.Screening) {
                    R.string.assistant_tag_screened
                } else {
                    R.string.assistant_tag_message
                },
            )
        },
        notices = AndroidAssistantNotices(app),
    )

    private val facts = AbilityFacts(
        feature = { parts.features().state(it).value },
        savedData = { parts.data.state.value?.let { it.unavailable == null && it.messageWriter != null } == true },
        shizuku = { system.shizuku.state.value },
        testing = { parts.recording.testingNow },
        output = { callOutput(parts.phone.audio.value) },
        hears = { output ->
            system.capabilities.canHearCaller(output) || system.shizuku.state.value == ShizukuState.Ready
        },
        speaks = { output ->
            system.capabilities.canSpeakNotice(output) || system.shizuku.state.value == ShizukuState.Ready
        },
        models = { models.value },
    )

    private val emergencyNumbers = EmergencyNumbers { parts.isEmergencyNumber(it) }

    private val assistant: CallAssistant = CallAssistant(
        AssistantPorts(
            telecom = parts.phone,
            ownership = parts.stranded::mark,
            recorder = parts.recording.controller,
            voice = parts.voice(),
            speechToText = parts.recording.speech,
            injector = parts.turns.taking(system.injector),
            capture = system.callerCapture,
            transcripts = HeardWords(repositories.transcripts, archive::heard),
            archive = archive,
            history = history,
            alert = alert,
            spam = spamReports(repositories.rules),
            abilities = AssistantAbilities { _, mode -> assistantBlocker(facts, mode) },
            emergency = emergencyNumbers,
            screening = repositories.settings.screening,
            takeMessage = repositories.settings.takeMessage,
            openings = parts.openings,
            ids = RandomIds,
            time = parts.time,
            missedWords = parts.recording::missedWords,
        ),
        main,
    )

    private val typing = TypeToSpeak(
        telecom = parts.phone,
        voice = parts.voice(),
        injector = parts.turns.taking(system.typedSpeechInjector(muteMicrophone = true)),
        recorder = parts.recording.controller,
        transcripts = repositories.transcripts,
        emergency = emergencyNumbers,
        ability = TypingAbility { _ ->
            typingBlocker(facts, parts.phone.calls.value.any(parts.emergency))
        },
        assistantOwns = assistant::owns,
        chosenVoice = { repositories.settings.screening.value.value.voice },
        ids = RandomIds,
        time = parts.time,
        scope = main,
    )

    /** The wiring to the calls, the buttons and the app's ringing. */
    val coordinator = AssistantCoordinator(
        assistant,
        typing,
        AssistantWorld(
            calls = parts.phone.calls,
            audio = parts.phone.audio,
            lookup = { call ->
                ready()
                parts.judge(call.id)?.let { found ->
                    val lately = emergencyCalledLately(
                        parts.outgoingCalls(),
                        parts.time.now(),
                        parts.isEmergencyNumber,
                    )
                    val judged = judgementOf(found, lately || parts.emergency(call))
                    val choice = screeningChoice(call.party, repositories.contacts, repositories.personPrefs)
                    judged.copy(caller = judged.caller.copy(screening = choice))
                }
            },
            emergency = parts.emergency,
            feature = { parts.features().state(it).value },
            takeMessage = { repositories.settings.takeMessage.value.value },
            keepAlive = CallAudioKeepAlive(app),
            ringingChanged = parts.ringingChanged,
            ownershipChanged = { parts.recording.recording.refresh() },
            screeningAllowed = { it in parts.recording.recording.screeningAllowed.value },
        ),
        main,
        replyRanker = { parts.recording.screeningReplyRanker },
    )

    private var started = false

    /**
     * Starts watching calls. Call it when a call arrives and when the call screen is made; again
     * changes nothing.
     */
    fun start() {
        if (started) return
        started = true
        parts.recording.start()
        // Asked early, so that the checks have answered before a call needs them.
        ASSISTANT_FEATURES.forEach { parts.features().state(it) }
        coordinator.start()
        main.launch {
            combine(
                parts.recording.recording.screeningAllowed,
                parts.features().state(FeatureId.ManualScreening),
                models,
                system.shizuku.state,
                parts.data.state,
            ) { _, _, _, _, _ -> Unit }.collect { parts.ringingChanged() }
        }
        main.launch { assistant.state.collect { if (it?.isOver == true) parts.stranded.released() } }
        main.launch { quietly("repair messages") { archive.recover(parts.recording::storedSound) } }
    }

    /** The calls are gone: nothing may go on ringing. */
    fun callsGone() = alert.stopAll()

    /** Waits for the saved data and, for a little while, for the checks of the phone. */
    private suspend fun ready() {
        parts.data.await()
        withTimeoutOrNull(READY_MILLIS) {
            for (id in ASSISTANT_FEATURES) {
                parts.features().state(id).first {
                    (it as? CapabilityState.Paused)?.reason != PauseReason.Unknown
                }
            }
            if (parts.features().state(FeatureId.TakeMessage).value == CapabilityState.Available) {
                models.first { ModelKind.Voice in it && ModelKind.LiveTranscription in it }
            }
        }
    }

    private suspend fun nameOf(party: Party): String? =
        (party as? Party.Known)?.let { repositories.contacts.lookup(it.number)?.name }

    /** The words of a message whose live transcript fell short, from its stored sound. */
    private fun writeDownLater(message: MessageId, audio: FileRef) {
        parts.processScope.launch {
            quietly("write down a message") {
                val side = AudioSide(sideOf(audio, 0), Speaker.Them)
                val lines = parts.recording.speech.transcribe(AudioSource(listOf(side)))
                val words = lines.joinToString("\n") { it.text }
                if (words.isNotBlank()) parts.data.await().messageWriter?.setMessageTranscript(message, words)
            }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun quietly(what: String, action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            Log.w(TAG, "Could not $what: ${failed.javaClass.simpleName}")
        }
    }
}
