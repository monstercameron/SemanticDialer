// Puts recording, the live transcript, the after-call work and the call audio test together from
// the phone's parts. The process keeps one, for real data only.

package dev.smartdialer.recording

import android.Manifest
import android.app.Application
import android.util.Log
import dev.smartdialer.aftercall.AfterCallKeepAlive
import dev.smartdialer.aftercall.AfterCallWork
import dev.smartdialer.aftercall.ChargingMonitor
import dev.smartdialer.aftercall.CustomLabelStore
import dev.smartdialer.aftercall.DiskJobFile
import dev.smartdialer.aftercall.JobStore
import dev.smartdialer.aftercall.SummaryLabelStore
import dev.smartdialer.aftercall.SummaryLabeler
import dev.smartdialer.aftercall.VoicemailSummaryStore
import dev.smartdialer.aftercall.WorkData
import dev.smartdialer.aftercall.announceUrgentCall
import dev.smartdialer.aftercall.announceUrgentMessage
import dev.smartdialer.aftercall.announceWork
import dev.smartdialer.aftercall.recordingSides
import dev.smartdialer.aftercall.voicemailCallKey
import dev.smartdialer.aftercall.voicemailJobKey
import dev.smartdialer.androiddata.calllog.callIdOf
import dev.smartdialer.data.RealData
import dev.smartdialer.domain.assistant.AssistantNoticeAudio
import dev.smartdialer.domain.assistant.CallOpenings
import dev.smartdialer.domain.assistant.GreetingRecordings
import dev.smartdialer.domain.assistant.SpeechTurns
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.followRenamed
import dev.smartdialer.domain.labels.SummaryLabels
import dev.smartdialer.domain.export.isContactKey
import dev.smartdialer.domain.location.CurrentPlace
import dev.smartdialer.domain.location.PlaceFinding
import dev.smartdialer.domain.location.gpsCallTag
import dev.smartdialer.domain.location.gpsPlaceTag
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.RandomIds
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingController
import dev.smartdialer.domain.speech.LabelRefiner
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.domain.speech.ScreeningReplyRanker
import dev.smartdialer.domain.speech.SpeechToText
import dev.smartdialer.domain.speech.Summarizer
import dev.smartdialer.domain.speech.SummaryClassifier
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.translation.CallTranslations
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.domain.translation.captionedLanguages
import dev.smartdialer.domain.voicemail.SavedVoicemailSummary
import dev.smartdialer.domain.voicemail.VoicemailSummaries
import dev.smartdialer.domain.voicemail.VoicemailSummaryState
import dev.smartdialer.engine.speech.models.installedModels
import dev.smartdialer.engine.speech.stt.RecordingOpener
import dev.smartdialer.engine.speech.stt.androidSpeechToText
import dev.smartdialer.engine.summary.gemmaLabelRefiner
import dev.smartdialer.engine.summary.gemmaSummarizer
import dev.smartdialer.engine.summary.gemmaTranslator
import dev.smartdialer.engine.summary.jevScreeningReplyRanker
import dev.smartdialer.engine.summary.jevSummaryClassifier
import dev.smartdialer.feature.calls.LiveTranscripts
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.captions.LiveCaptions
import dev.smartdialer.feature.calls.recording.CallRecorder
import dev.smartdialer.feature.calls.recording.UnavailableRecorder
import dev.smartdialer.feature.calls.translation.LiveTranslations
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.places.CallStamp
import dev.smartdialer.places.CallTagger
import dev.smartdialer.places.TagWorld
import dev.smartdialer.platform.audio.CallAudioSystem
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.probe.ProbeState
import dev.smartdialer.platform.audio.probe.ProbeVoice
import dev.smartdialer.platform.audio.speech.asCallAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.time.Duration

private const val TAG = "SmartDialerRecording"
private const val JOBS_FILE = "after-call-work.txt"
private const val VOICEMAIL_SUMMARIES_FILE = "voicemail-summaries.txt"
private const val SUMMARY_LABELS_FILE = "summary-labels.txt"
private const val CUSTOM_LABELS_FILE = "custom-labels.txt"
private const val AUTO_QUEUE_VOICEMAILS = 15
private const val LABEL_RECENT_CALLS = 60
private const val UNAVAILABLE_TRANSCRIPT = "Transcript not available"
private const val SWEEP_MILLIS = 6 * 60 * 60 * 1000L
private const val WAV_HEADER = 44L
private const val TAG_LOCATE_MILLIS = 12_000L

/** Resolves a call's history tag using live GPS position and any matching saved place. */
internal suspend fun findCallTag(
    current: CurrentPlace,
    saved: Reading<List<Place>>,
    settings: PlaceSettings,
): PlaceTag? {
    if (!settings.tagging) return null
    val places = (saved as? Reading.Value)?.value.orEmpty()
    if (places.isEmpty()) {
        val fix = withTimeoutOrNull(TAG_LOCATE_MILLIS) { current.currentGpsFix() }
        return fix?.let { gpsPlaceTag(it.point) }
    }
    val finding = withTimeoutOrNull(TAG_LOCATE_MILLIS) { current.find(saved) } ?: notFound(saved)
    val fix = finding.fix ?: withTimeoutOrNull(TAG_LOCATE_MILLIS) { current.currentGpsFix() }
    return gpsCallTag(finding.resolution, fix, settings, places)
}

/** What the hub takes from the app. */
internal class RecordingParts(
    val app: Application,
    val dispatchers: AppDispatchers,
    val time: TimeSource,
    /** Lives as long as the process, off the main thread. */
    val processScope: CoroutineScope,
    val gateway: () -> TelecomGateway,
    val data: RealData,
    val emergency: (PhoneCall) -> Boolean,
    val coordinator: ModelCoordinator,
    val models: () -> ModelStore,
    val voice: () -> Voice,
    val place: CurrentPlace,
    /** Whether there is a real call, as the model coordinator hears it. */
    val callActive: StateFlow<Boolean>,
    /** One sound at a time into calls, shared by the notice, the assistant and typing. */
    val turns: SpeechTurns,
    /** The greeting the assistant chose for each call it has. */
    val openings: CallOpenings,
    val greetings: GreetingRecordings,
    /** What the assistant has, so that recording leaves it alone. */
    val assistant: AssistantOnCalls,
    /** What names a live call in the call history, or null when the call is not there. */
    val stamp: (CallId) -> CallStamp?,
    /** Adds the other sounds speech to text opens, such as voicemail, to the recordings. */
    val sounds: (RecordingOpener) -> RecordingOpener = { it },
)

/** What the real call screen is given of recording. */
internal class CallScreenRecording(
    val recorder: CallRecorder,
    /** Null where there is no live transcript. */
    val transcripts: LiveTranscripts? = null,
    /** Null where there are no live captions. */
    val captions: LiveCaptions? = null,
    /** Null where there is no live translation. */
    val translations: LiveTranslations? = null,
)

/** What recording asks about the assistant. Asked on the main thread. */
internal interface AssistantOnCalls {
    fun owns(call: CallId): Boolean

    /** Whether the assistant keeps the microphone off, so that nothing else may turn it on. */
    fun holdsMicrophone(): Boolean
}

/** Make it and use it on the main thread. Making it starts nothing: [start] does. */
internal class RecordingHub(private val parts: RecordingParts) {
    private val app = parts.app
    private val dispatchers = parts.dispatchers
    private val time = parts.time
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gateway by lazy { parts.gateway() }
    private var started = false

    val audioCalls by lazy {
        // Unconfined, so that audio hears of a change on the thread it arrives on, at once.
        AppAudioCalls(gateway.calls, gateway.audio, parts.emergency, CoroutineScope(Dispatchers.Unconfined))
    }

    /** The one call audio of the process. */
    val system by lazy {
        CallAudioSystem(
            app,
            audioCalls,
            CallMute(gateway.audio) { muted ->
                // Speech that ends must not turn on a microphone the assistant keeps off.
                if (muted || !parts.assistant.holdsMicrophone()) gateway.setMuted(muted)
            },
            dispatchers,
            time,
        )
    }

    private val inHand = RecordingsInHand()

    private suspend fun recordingData(): RecordingData? {
        val bundle = parts.data.await()
        val writer = bundle.writer ?: return null
        return RecordingData(writer, bundle.repositories.recordings, bundle.repositories.notes)
    }

    private suspend fun recordingChoices(): Reading<RecordingSettings> =
        parts.data.await().consent.recordingSettings().first()

    /** On-device speech to text, one for the process. */
    val speech: SpeechToText by lazy {
        val recordings = recordingSides { system.files.recording(it) }
        androidSpeechToText(app, parts.coordinator, dispatchers, parts.sounds(recordings))
    }

    /** The one recording controller, which the assistant asks too. */
    val controller: RecordingController by lazy {
        NoticeRecordingController(
            parts.turns.taking(system.injector),
            AssistantNoticeAudio(parts.openings, parts.voice(), parts.greetings, { savedFacts.value?.voice }),
            main,
            time::now,
        )
    }

    /** Whether the call audio test is using a call. */
    val testingNow: Boolean get() = testing.value

    val summarizer: Summarizer by lazy {
        val installed = installedModels(app)
        gemmaSummarizer(app, parts.coordinator, { installed.directory(ModelKind.Summary) })
    }

    private val classifier: SummaryClassifier by lazy {
        val installed = installedModels(app)
        jevSummaryClassifier(app, parts.coordinator, { installed.directory(ModelKind.Decision) })
    }

    /** Live Jev-Style-2B reply pill ranker (coexists with Parakeet live STT during screening). */
    val screeningReplyRanker: ScreeningReplyRanker by lazy {
        val installed = installedModels(app)
        jevScreeningReplyRanker(app, parts.coordinator, { installed.directory(ModelKind.Decision) })
    }

    private val labelRefiner: LabelRefiner by lazy {
        val installed = installedModels(app)
        gemmaLabelRefiner(app, parts.coordinator, { installed.directory(ModelKind.Summary) })
    }

    private val jobs by lazy { JobStore(DiskJobFile(File(app.noBackupFilesDir, JOBS_FILE))) }

    private val voicemailSummaryStore by lazy {
        VoicemailSummaryStore(DiskJobFile(File(app.noBackupFilesDir, VOICEMAIL_SUMMARIES_FILE)))
    }

    private val summaryLabelStore by lazy {
        SummaryLabelStore(DiskJobFile(File(app.noBackupFilesDir, SUMMARY_LABELS_FILE)))
    }

    private val customLabelStore by lazy {
        CustomLabelStore(DiskJobFile(File(app.noBackupFilesDir, CUSTOM_LABELS_FILE)))
    }

    private val labeler: SummaryLabeler by lazy {
        SummaryLabeler(
            store = summaryLabelStore,
            classifier = { classifier },
            voicemailSummaries = voicemailSummaryStore.summaries,
            callNotes = { parts.data.repositories.notes.list(NotesFilter(), LABEL_RECENT_CALLS) },
            callActive = parts.callActive,
            notifyUrgentCall = { id, headline -> announceUrgentCall(app, id, headline) },
            notifyUrgentMessage = { id, headline -> announceUrgentMessage(app, id, headline) },
            scope = parts.processScope,
            queueRefinement = { afterCall.queueLabelRefinement(it) },
            customLabelStore = customLabelStore,
        )
    }

    /** Independent Jev-Style-2B triage labels for summarized calls and voicemails. */
    val summaryLabels: SummaryLabels get() = labeler

    /** Persisted on-device voicemail summaries, read by AppFunctions and background services. */
    val voicemailSummariesState: StateFlow<Map<MessageId, SavedVoicemailSummary>>
        get() = voicemailSummaryStore.summaries

    private val charging by lazy { ChargingMonitor(app) }

    val pluggedIn: StateFlow<Boolean> get() = charging.pluggedIn

    val afterCall by lazy {
        AfterCallWork(
            store = jobs,
            data = {
                val bundle = parts.data.await()
                val writer = bundle.writer
                if (writer == null) {
                    null
                } else {
                    val saved = bundle.repositories
                    WorkData(saved.recordings, saved.notes, saved.transcripts, writer::savedCall)
                }
            },
            settings = ::recordingChoices,
            speech = { speech },
            summarizer = { summarizer },
            callActive = parts.callActive,
            inHand = inHand,
            ids = RandomIds,
            keep = AfterCallKeepAlive(app),
            tell = { announceWork(app, it) },
            pluggedIn = charging.pluggedIn,
            messages = { parts.data.repositories.messages },
            voicemailSummaries = voicemailSummaryStore,
            labelRefiner = { labelRefiner },
            summaryLabelStore = summaryLabelStore,
            customLabelStore = customLabelStore,
            notifyUrgentCall = { id, headline -> announceUrgentCall(app, id, headline) },
            notifyUrgentMessage = { id, headline -> announceUrgentMessage(app, id, headline) },
        )
    }

    /** Shared FIFO voicemail summaries, deferred until plugged in unless overridden per message. */
    val voicemailSummaries: VoicemailSummaries by lazy {
        object : VoicemailSummaries {
            override fun stateFor(id: MessageId): Flow<VoicemailSummaryState> = combine(
                voicemailSummaryStore.summaries,
                afterCall.jobs,
                afterCall.progress,
                charging.pluggedIn,
            ) { saved, queuedJobs, active, isPluggedIn ->
                val ready = saved[id]
                if (ready != null) {
                    VoicemailSummaryState.Ready(ready.points, ready.todos)
                } else if (active?.call == voicemailCallKey(id)) {
                    VoicemailSummaryState.Working
                } else {
                    val job = queuedJobs.firstOrNull { it.recording == voicemailJobKey(id) }
                    when {
                        job == null -> VoicemailSummaryState.Idle
                        job.problem != null -> VoicemailSummaryState.Failed
                        !isPluggedIn && !job.summarizeNow -> VoicemailSummaryState.WaitingForPower
                        else -> VoicemailSummaryState.Queued
                    }
                }
            }.distinctUntilChanged()

            override fun queue(id: MessageId) = afterCall.queueVoicemail(id)

            override fun summarizeNow(id: MessageId) = afterCall.summarizeVoicemailNow(id)

            override fun toggleTodo(id: MessageId, index: Int) = voicemailSummaryStore.toggleTodo(id, index)
        }
    }

    private val upkeep by lazy {
        RecordingUpkeep(::recordingData, ::storedSound, ::recordingChoices, inHand, time, afterCall::add)
    }

    private val savedFacts = MutableStateFlow<SavedFacts?>(null)

    private fun phoneFacts(): PhoneAudioFacts = PhoneAudioFacts(
        shizuku = system.shizuku.state.value,
        record = CallOutput.entries.filter(system.capabilities::canRecord).toSet(),
        speak = CallOutput.entries.filter(system.capabilities::canSpeakNotice).toSet(),
        hear = CallOutput.entries.filter(system.capabilities::canHearCaller).toSet(),
    )

    /** What tests have proven, as it changes. */
    val phone: StateFlow<PhoneAudioFacts> by lazy {
        combine(
            system.shizuku.state,
            system.shizuku.server,
            system.capabilities.results,
            audioCalls.calls,
        ) { _, _, _, _ -> phoneFacts() }
            .stateIn(main, SharingStarted.Eagerly, phoneFacts())
    }

    private val testing: StateFlow<Boolean> by lazy {
        system.probe.state.map { it.usesCall() }
            .stateIn(main, SharingStarted.Eagerly, system.probe.state.value.usesCall())
    }

    private fun ProbeState.usesCall() = this != ProbeState.Idle && this !is ProbeState.Finished

    private val audioInUse by lazy { CallAudioKeepAlive(app) }

    /** The live transcript and captions of real calls. */
    val words by lazy {
        LiveWords({ speech }, parts.data.repositories.transcripts, main, dispatchers.compute, time, ::missedWords)
    }

    fun missedWords(length: Duration): String {
        // Rounded up: a gap is never said to be nothing.
        val seconds = ((length.toMillis() + 999) / 1_000).coerceAtLeast(1).toInt()
        return app.resources.getQuantityString(R.plurals.calls_live_words_missed, seconds, seconds)
    }

    private val captionModel: StateFlow<Boolean?> by lazy {
        parts.models().models()
            .map<_, Boolean?> { all -> all.any { it.kind == ModelKind.LiveTranscription } }
            .catch { emit(false) }
            .stateIn(parts.processScope, SharingStarted.Eagerly, null)
    }

    /** The languages captions can write down with the models imported now. */
    private val captionLanguages: StateFlow<Set<Language>> by lazy {
        parts.models().models()
            .map { all -> captionedLanguages(all.map { it.kind }.toSet()) }
            .catch { emit(captionedLanguages(emptySet())) }
            .stateIn(parts.processScope, SharingStarted.Eagerly, captionedLanguages(emptySet()))
    }

    private val world = object : RecordingWorld {
        override val saved: StateFlow<SavedFacts?> = savedFacts
        override val phone: StateFlow<PhoneAudioFacts> get() = this@RecordingHub.phone

        // Asked afresh, so that a call that just changed is never judged by what it was before.
        override val phoneNow: PhoneAudioFacts get() = phoneFacts()
        override val testing: StateFlow<Boolean> get() = this@RecordingHub.testing
        override val captionModel: StateFlow<Boolean?> get() = this@RecordingHub.captionModel

        override suspend fun party(number: PhoneNumber): PartyFacts = partyFacts(number)

        override suspend fun locate(places: Reading<List<Place>>): PlaceFinding = parts.place.find(places)
    }

    /** Recording and captions on real calls. */
    val recording: LiveRecording by lazy {
        LiveRecording(
            calls = gateway.calls,
            audio = audioCalls.calls,
            controller = controller,
            world = world,
            recorder = { grant, call, tap ->
                val ledger = RecordingLedger(::recordingData, inHand, call) { recording, of ->
                    // First, so that gaps are marked before the transcript is made from the file.
                    words.saved(of, recording)
                    parts.processScope.launch {
                        quietly("stitch screened audio") { mergeScreenedClipIfPresent(recording, of) }
                        afterCall.add(recording, of)
                    }
                }
                system.recorder(ledger, tap).record(grant)
            },
            captioner = system.callerCapture,
            listener = words,
            inUse = audioInUse,
            recordedCallOver = { call, lasted -> callOver(call, lasted) },
            scope = main,
            work = dispatchers.compute,
            time = time,
            assistantHas = parts.assistant::owns,
        )
    }

    /** Translation of the captions of real calls, with the language model the user imported. */
    private val translating by lazy {
        val installed = installedModels(app)
        val translator = gemmaTranslator(app, parts.coordinator, { installed.directory(ModelKind.Summary) })
        val languages = captionLanguages
        val calls = CallTranslations(translator, parts.processScope, dispatchers.compute, captioned = languages::value)
        LiveTranslating(recording.captions, words.words, calls, main, words::theySpeak)
    }

    /**
     * What the real call screen is given. Whatever goes wrong here, the call screen still works,
     * with recording shown as unavailable.
     */
    fun forCallScreen(): CallScreenRecording {
        start()
        return try {
            CallScreenRecording(recording, words, recording, translating)
        } catch (failed: RuntimeException) {
            Log.w(TAG, "Recording is unavailable: ${failed.javaClass.simpleName}")
            CallScreenRecording(UnavailableRecorder)
        }
    }

    /** A call's recordings, once the saved data is open. */
    fun recordingsOf(call: CallId): Flow<List<Recording>> = parts.data.repositories.recordings.forCall(call)

    /** What the notes of a call say about the call itself, or null when it has none. */
    fun savedCallOf(call: CallId): Flow<SavedCall?> = parts.data.repositories.notes.notes(call).map { it?.call }

    /** A call's saved transcript. */
    fun linesOf(call: CallId): Flow<List<TranscriptLine>> = parts.data.repositories.transcripts.lines(call)

    /** A voice for the test sentence: the one that would speak the notice. */
    val probeVoice = ProbeVoice { text -> parts.voice().speak(text, savedFacts.value?.voice).asCallAudio() }

    /** Runs a step of the call audio test, which goes on if its screen is left. */
    fun runTestStep() {
        main.launch {
            audioInUse.begin()
            try {
                system.probe.runStep()
            } finally {
                audioInUse.end()
            }
        }
    }

    /**
     * Starts watching calls and doing the work that waits. Call it when the app is opened and when
     * a call arrives; again changes nothing. It never fails: without it there is no recording.
     */
    fun start() {
        if (started) {
            afterCall.kick()
            return
        }
        started = true
        attempt { recording }
        attempt { tagger.start() }
        attempt {
            main.launch { readSavedFacts() }
            parts.processScope.launch {
                quietly("repair") { upkeep.recover() }
                afterCall.run()
            }
            parts.processScope.launch {
                parts.data.await().consent.recordingSettings().distinctUntilChanged()
                    .catch { }
                    .collect { quietly("delete old recordings") { upkeep.deleteOld() } }
            }
            parts.processScope.launch {
                while (true) {
                    delay(SWEEP_MILLIS)
                    quietly("delete old recordings") { upkeep.deleteOld() }
                }
            }
            parts.processScope.launch {
                parts.models().models()
                    .map { all -> all.map { it.kind }.toSet() }
                    .distinctUntilChanged()
                    .catch { }
                    .collect {
                        afterCall.modelsChanged(it)
                        if (ModelKind.Decision in it) labeler.kick()
                    }
            }
            parts.processScope.launch {
                labeler.run()
            }
            parts.processScope.launch {
                parts.data.repositories.messages.messages(MessageFilter(), AUTO_QUEUE_VOICEMAILS)
                    .catch { }
                    .collect { recent ->
                        // Enqueue oldest-first so FIFO summarizes in chronological order when plugged in.
                        recent.asReversed().forEach { message ->
                            val transcript = message.transcript?.trim()
                            if (!transcript.isNullOrEmpty() &&
                                !transcript.equals(UNAVAILABLE_TRANSCRIPT, ignoreCase = true)
                            ) {
                                afterCall.queueVoicemail(message.id)
                            }
                        }
                    }
            }
        }
    }

    private suspend fun readSavedFacts() {
        val bundle = parts.data.await()
        val consent = bundle.consent
        val settings = bundle.repositories.settings
        combine(
            consent.recordingRules(),
            consent.recordingSettings(),
            consent.places(),
            settings.places.value,
            settings.screening.value,
        ) { rules, recording, places, placeChoices, screening ->
            SavedFacts(
                usable = bundle.unavailable == null && bundle.writer != null,
                rules = rules,
                settings = recording,
                places = when (places) {
                    is Reading.Value -> Reading.Value(places.value.places)
                    Reading.Unreadable -> Reading.Unreadable
                },
                chosen = (places as? Reading.Value)?.value?.chosen,
                tagging = placeChoices.tagging,
                voice = screening.voice,
            )
        }.collect { savedFacts.value = it }
    }

    /** Where each real call was made, for the call history. */
    private val tagger by lazy {
        CallTagger(
            gateway.calls,
            TagWorld(
                stamp = parts.stamp,
                tagNow = ::tagNow,
                logId = ::callIdOf,
                save = { ids, at, tag -> parts.data.await().callPlaces?.tag(ids, at, tag) },
            ),
            main,
        )
    }

    private suspend fun tagNow(): PlaceTag? {
        val saved = savedFacts.filterNotNull().first()
        if (!saved.usable) return null
        return findCallTag(parts.place, saved.places, PlaceSettings(saved.tagging, saved.chosen))
    }

    private suspend fun partyFacts(number: PhoneNumber): PartyFacts {
        val bundle = parts.data.await()
        val person = bundle.repositories.contacts.lookup(number)
        val id = person?.id ?: PersonId.ofNumber(number)
        // A region set before Android gave this contact a new id must still count, so it is moved
        // to them first. Should that fail, the caller takes their region as unreadable.
        if (person is Contact &&
            bundle.repositories.personPrefs.changed().first().values
                .any { it.region != null && it.person != id && it.person.isContactKey }
        ) {
            bundle.repositories.followRenamed()
        }
        var region = bundle.consent.setRegion(id).first()
        // Without the contacts, someone with a region of their own may not be told apart.
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != GRANTED &&
            bundle.repositories.personPrefs.changed().first().values.any { it.region != null }
        ) {
            region = Reading.Unreadable
        }
        return PartyFacts(id, person is Contact, person?.name, region)
    }

    private suspend fun mergeScreenedClipIfPresent(recordingId: dev.smartdialer.model.RecordingId, call: CallId) =
        withContext(dispatchers.io) {
            val bundle = parts.data.await()
            val writer = bundle.writer ?: return@withContext
            val rec = bundle.repositories.recordings.forCall(call).first()
                .firstOrNull { it.id == recordingId } ?: return@withContext
            val screened = bundle.repositories.messages.messages(MessageFilter(), 30).first()
                .firstOrNull {
                    it.call == call && it.origin == MessageOrigin.Screened && it.audio != null
                } ?: return@withContext
            val screenedAudio = screened.audio ?: return@withContext
            val mergedDuration = stitchSealedRecordings(system.files, screenedAudio, rec.audio) ?: return@withContext
            writer.finishRecording(recordingId, mergedDuration)
            bundle.repositories.messages.delete(screened.id)
        }

    private suspend fun callOver(call: CallId, lasted: Duration) {
        quietly("note the call's length") {
            recordingData()?.let { noteCallLength(it, call, lasted) }
        }
        quietly("delete old recordings") { upkeep.deleteOld() }
        afterCall.kick()
    }

    /** Deletes the recordings older than the user keeps them. It never fails. */
    suspend fun deleteOldRecordings() = quietly("delete old recordings") { upkeep.deleteOld() }

    /** What an encrypted sound file holds. */
    suspend fun storedSound(file: FileRef): StoredSound = withContext(dispatchers.io) {
        val size = system.files.size(file)
        if (size != null && size <= WAV_HEADER) return@withContext StoredSound.Empty
        try {
            val sound = system.files.recording(file) ?: return@withContext StoredSound.Missing
            sound.use {
                if (it.frameCount == 0L) {
                    StoredSound.Empty
                } else {
                    StoredSound.Holds(Duration.ofMillis(it.frameCount * 1_000 / it.sampleRate))
                }
            }
        } catch (_: IOException) {
            StoredSound.Unreadable
        }
    }

    private fun attempt(action: () -> Unit) {
        try {
            action()
        } catch (failed: RuntimeException) {
            Log.w(TAG, "Recording could not start: ${failed.javaClass.simpleName}")
        }
    }

    private suspend fun quietly(what: String, action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            Log.w(TAG, "Could not $what: ${failed.javaClass.simpleName}")
        }
    }

    private companion object {
        const val GRANTED = android.content.pm.PackageManager.PERMISSION_GRANTED
    }
}
