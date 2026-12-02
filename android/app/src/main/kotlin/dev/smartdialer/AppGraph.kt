package dev.smartdialer

import android.app.Application
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.util.Log
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.androiddata.calllog.CallPlaces
import dev.smartdialer.androiddata.location.AndroidLocationSource
import dev.smartdialer.androiddata.location.NetworkCountryGuesser
import dev.smartdialer.androiddata.media.AndroidPortraitMedia
import dev.smartdialer.androiddata.valueOrNull
import dev.smartdialer.androiddata.voicemail.AndroidVoicemailRepository
import dev.smartdialer.assistant.AndroidAlertDevice
import dev.smartdialer.assistant.AndroidGreetingStudio
import dev.smartdialer.assistant.AppGreetingRecordings
import dev.smartdialer.assistant.AssistantControls
import dev.smartdialer.assistant.AssistantCoordinator
import dev.smartdialer.assistant.AssistantGateway
import dev.smartdialer.assistant.AssistantHub
import dev.smartdialer.assistant.AssistantParts
import dev.smartdialer.assistant.ControlsInTurn
import dev.smartdialer.assistant.NotificationScreening
import dev.smartdialer.assistant.PreferenceOwnedCallMarker
import dev.smartdialer.assistant.RingingAlert
import dev.smartdialer.assistant.StrandedCalls
import dev.smartdialer.assistant.StrandedWorld
import dev.smartdialer.callscreen.AppLiveNotes
import dev.smartdialer.callscreen.CallLooks
import dev.smartdialer.callscreen.CallNames
import dev.smartdialer.callscreen.CallPreviewRing
import dev.smartdialer.callscreen.CallScreenViewModel
import dev.smartdialer.callscreen.callerPicture
import dev.smartdialer.callscreen.chosenPortrait
import dev.smartdialer.data.AppFiles
import dev.smartdialer.data.AppMedia
import dev.smartdialer.data.AppVoicemailAudio
import dev.smartdialer.data.PickedFileSource
import dev.smartdialer.data.RealData
import dev.smartdialer.data.openRealData
import dev.smartdialer.data.simDiallingPlan
import dev.smartdialer.data.spamCheck
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.domain.assistant.CallOpenings
import dev.smartdialer.domain.assistant.SpeechTurns
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.DefaultFeatureRegistry
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.ContactPictureSync
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.followRenamed
import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.lists.ListedCaller
import dev.smartdialer.domain.lists.NumberListRepository
import dev.smartdialer.domain.lists.NumberLookupResult
import dev.smartdialer.domain.location.CurrentPlace
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.RandomIds
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.speech.ModelCoordinator
import dev.smartdialer.domain.speech.ModelStore
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.voicemail.GatedVoicemail
import dev.smartdialer.domain.voicemail.TranscribedVoicemail
import dev.smartdialer.domain.voicemail.VoicemailRepository
import dev.smartdialer.engine.speech.models.androidModelStore
import dev.smartdialer.engine.speech.tts.deviceVoice
import dev.smartdialer.feature.calls.CallPreviewSupport
import dev.smartdialer.feature.calls.PreviewRingState
import dev.smartdialer.feature.everyday.SpamCheck
import dev.smartdialer.feature.places.PlacesDevice
import dev.smartdialer.feature.portraits.PortraitMediaStore
import dev.smartdialer.feature.portraits.callPortraitRenderer
import dev.smartdialer.feature.portraits.portraitStill
import dev.smartdialer.feature.records.SealedAudio
import dev.smartdialer.feature.settings.ports.SettingsPorts
import dev.smartdialer.feature.sound.ring.androidCallRingPreview
import dev.smartdialer.features.CallAudioProbes
import dev.smartdialer.features.CheckingProbes
import dev.smartdialer.features.ControlledFeatures
import dev.smartdialer.features.DATA_READ_PERMISSIONS
import dev.smartdialer.features.DATA_WRITE_PERMISSIONS
import dev.smartdialer.features.DeviceChanges
import dev.smartdialer.features.featureSpecs
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.models.ForegroundModelStore
import dev.smartdialer.models.ImportKeepAlive
import dev.smartdialer.phone.DialerInCallService
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.phone.OutsideCalls
import dev.smartdialer.phone.callId
import dev.smartdialer.places.CallStamp
import dev.smartdialer.platform.audio.store.recordingFiles
import dev.smartdialer.platform.telecom.CallJudgement
import dev.smartdialer.platform.telecom.CallModule
import dev.smartdialer.platform.telecom.CallModuleOwner
import dev.smartdialer.platform.telecom.screening.ScreeningRole
import dev.smartdialer.platform.widget.WidgetCallOwner
import dev.smartdialer.portraits.AppAvatarPictures
import dev.smartdialer.portraits.AppPortraitMedia
import dev.smartdialer.portraits.notificationPictureSide
import dev.smartdialer.recording.AssistantOnCalls
import dev.smartdialer.recording.CallScreenRecording
import dev.smartdialer.recording.RecordingHub
import dev.smartdialer.recording.RecordingParts
import dev.smartdialer.recording.SealedRecordings
import dev.smartdialer.recording.scheduleRetention
import dev.smartdialer.ringing.CallAlertRinger
import dev.smartdialer.ringing.CallRinging
import dev.smartdialer.ringing.androidCallRinging
import dev.smartdialer.sample.SampleIds
import dev.smartdialer.sample.SampleRepositories
import dev.smartdialer.settings.AppBackupFiles
import dev.smartdialer.settings.AppSettingsPorts
import dev.smartdialer.settings.PickedDocuments
import dev.smartdialer.settings.databaseRecovery
import dev.smartdialer.settings.importedVoices
import dev.smartdialer.storage.AppStorage
import dev.smartdialer.storage.lists.OpenListsResult
import dev.smartdialer.storage.lists.openNumberLists
import dev.smartdialer.telecom.AndroidPhoneSystem
import dev.smartdialer.telecom.AppCallData
import dev.smartdialer.telecom.BlockedSpamReport
import dev.smartdialer.telecom.RealTelecomGateway
import dev.smartdialer.telecom.SamplePhone
import dev.smartdialer.telecom.ScreeningBoard
import dev.smartdialer.telecom.showBlockedSpam
import dev.smartdialer.ui.components.AvatarPictures
import dev.smartdialer.voicemail.VoicemailTranscriber
import dev.smartdialer.voicemail.voicemailSounds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.smartdialer.sample.sampleTelecom as newSampleTelecom

/**
 * Makes the app's [graph] and the call module, which Android's screening service reaches however
 * the process was started. Starting the process builds nothing else.
 */
class SmartDialerApp :
    Application(),
    CallModuleOwner,
    WidgetCallOwner {
    internal val graph by lazy { AppGraph(this) }

    override fun callFromWidget(number: PhoneNumber, done: (PlaceResult, Boolean) -> Unit): Boolean =
        graph.outsideCalls.call(number, done)

    override val callModule by lazy { CallModule(this, graph.callData) }

    override fun onCreate() {
        super.onCreate()
        // Asking Android's scheduler waits for another process, which no screen needs to do.
        Dispatchers.IO.asExecutor().execute { scheduleRetention(this) }
    }
}

/** The app's graph, for an activity or service. */
internal val android.content.Context.appGraph: AppGraph
    get() = (applicationContext as SmartDialerApp).graph

/** How many of the user's newest calls are looked at for an emergency call before the assistant acts. */
private const val EMERGENCY_CHECKED_CALLS = 50

/**
 * The app's few long-lived objects, wired by hand (ARCHITECTURE.md section 5). Everything is made
 * when first used, so that a ringing call waits for nothing it does not need. Use it from the main
 * thread.
 *
 * Android services get only the real objects, never the sample ones.
 */
internal class AppGraph(private val app: Application) {
    val dispatchers by lazy { AppDispatchers(Dispatchers.Main.immediate, Dispatchers.IO, Dispatchers.Default) }

    val time: TimeSource by lazy { SystemTimeSource(SystemClock::elapsedRealtimeNanos) }

    /** Lives as long as the process. */
    val appScope by lazy { CoroutineScope(SupervisorJob() + dispatchers.compute) }

    /** The saved state of the sample preview. It holds nothing real. */
    val storage by lazy { AppStorage.get(app) }

    private val lazyAndroidData = lazy {
        // Collected only once the log is read, when both this and the saved data exist.
        val places = CallPlaces {
            flow {
                // The history does not wait for the saved data to open.
                emit(emptyMap())
                realData.await().callPlaces?.let { emitAll(it.tags()) }
            }
        }
        AndroidData(app, dispatchers, places) { rawContact, create ->
            realData.await().contactPictureOwner?.invoke(rawContact, create)
        }
    }

    /** The phone's own contacts, call log and SIMs. */
    val androidData: AndroidData by lazyAndroidData

    private val lazyVoicemail = lazy {
        AndroidVoicemailRepository.create(app, androidData.contacts, dispatchers)
    }

    /**
     * The phone's voicemail with its source's words only, and none of it while the feature cannot
     * be used.
     */
    private val gatedVoicemail by lazy {
        // The registry is made on the main thread.
        val capability = flow { emitAll(features.state(FeatureId.VisualVoicemail)) }.flowOn(dispatchers.main)
        GatedVoicemail({ lazyVoicemail.value }, capability)
    }

    /** The voicemail other apps keep on the phone, with the words written down here. */
    val voicemail: VoicemailRepository by lazy {
        TranscribedVoicemail(gatedVoicemail) { realData.await().voicemailTexts }
    }

    /** Writes down the voicemail that came without words. Main thread only. */
    val voicemailText: VoicemailTranscriber by lazy {
        val hub = recording
        val models = modelStore
        VoicemailTranscriber(
            voicemail = gatedVoicemail,
            store = { realData.await().voicemailTexts },
            speech = { hub.speech },
            automatic = flow {
                val settings = realData.await().consent.recordingSettings()
                emitAll(settings.map { (it as? Reading.Value)?.value?.transcribe == true })
            },
            models = flow { emitAll(models.models().map { all -> all.map { it.kind }.toSet() }) },
            callActive = callActive,
            scope = appScope,
        )
    }

    private val files by lazy { AppFiles(app.filesDir) }

    /** The files saved data names, with recordings and messages encrypted. */
    private val media by lazy { AppMedia(files, recordingFiles(app)) }

    private val numberLists by lazy {
        appScope.async(start = CoroutineStart.LAZY) {
            openNumberLists(app, dispatchers, time, PickedFileSource(app.contentResolver))
        }
    }

    /** The imported number lists, or null when they cannot be opened. */
    private suspend fun lists(): NumberListRepository? = (numberLists.await() as? OpenListsResult.Ready)?.lists

    /** What the imported lists say about a number the user asks about. Nothing leaves the phone. */
    suspend fun lookUpNumber(number: PhoneNumber): NumberLookupResult =
        lists()?.lookUp(number, simDiallingPlan(app)) ?: NumberLookupResult.Unavailable

    /** The user's own data. */
    val realData by lazy {
        RealData(appScope, androidData.contacts, androidData.callLog) {
            openRealData(app, androidData, dispatchers, time, media, ::lists, voicemail) { simDiallingPlan(app) }
        }
    }

    val contactPictures by lazy {
        ContactPictureSync({ realData.await().contactPictureJournal }, androidData.contacts.manager)
    }

    private val sample by lazy { SampleRepositories(storage.state, time, dispatchers.main).repositories }

    private val callerLists = CallerLists { number, contact, home ->
        (numberLists.await() as? OpenListsResult.Ready)?.lists?.identify(number, contact, home)
            ?: ListedCaller.Nothing
    }

    /** What screening and the sensors read while a call rings. */
    val callData by lazy {
        AppCallData({ realData.await() }, callerLists, { simDiallingPlan(app) }, blockedSpam::decided)
    }

    private val blockedSpam by lazy {
        BlockedSpamReport(
            recent = { (app as? CallModuleOwner)?.callModule?.recentScreenings().orEmpty() },
            time = time,
            show = { showBlockedSpam(app, it) },
        )
    }

    private val mainScope by lazy { CoroutineScope(SupervisorJob() + dispatchers.main) }

    /** The contact names that call notifications show. Main thread only. */
    val callNames by lazy {
        CallNames(
            lookup = { number -> androidData.contacts.lookup(number)?.name },
            scope = mainScope,
            // Posted, so that a notification is never changed while it is being made.
            found = { mainHandler.post { LiveCalls.changed() } },
        )
    }

    private val lazyCallLooks = lazy {
        CallLooks(
            chosen = { number ->
                val data = realData.repositories
                chosenPortrait(data.contacts, data.portraits, number)
            },
            still = { chosen ->
                // Off the main thread from the first step: even making the media store looks at folders.
                withContext(dispatchers.io) {
                    val side = notificationPictureSide(app)
                    portraitStill(chosen.portrait, chosen.name, realPortraits, side, dispatchers.compute)
                }
            },
            scope = mainScope,
            // Posted, so that a notification is never changed while it is being made.
            changed = { mainHandler.post { LiveCalls.changed() } },
        )
    }

    /** What saved portraits add to the call notifications. Main thread only. */
    val callLooks: CallLooks<Bitmap> by lazyCallLooks

    /** The calls are over: their pictures are let go of. Main thread only. */
    fun callPicturesGone() {
        if (lazyCallLooks.isInitialized()) callLooks.clear()
        if (lazyRealPortraits.isInitialized()) realPortraits.trim()
    }

    /** The notes typed during real calls. Main thread only. */
    val liveNotes by lazy {
        AppLiveNotes(
            notes = realData.repositories.notes,
            calls = phone.calls,
            nameOf = { number -> realData.repositories.contacts.lookup(number)?.name },
            time = time,
            scope = mainScope,
        )
    }

    /** The ringing of real calls. Main thread only. */
    val ringing: CallRinging by lazy { newCallRinging() }

    /** The ringing of a call the assistant gives back to the user. Main thread only. */
    private val alertRinger by lazy {
        CallAlertRinger(newCallRinging()) { call ->
            LiveCalls.calls.firstOrNull { callId(it.key) == call }?.asRinging(Call.STATE_RINGING)
        }
    }

    private fun newCallRinging() = androidCallRinging(
        context = app,
        repositories = { realData.repositories },
        processScope = appScope,
        dispatchers = dispatchers,
        ready = { realData.await() },
        toneFile = { file -> files.find(file)?.let { Uri.fromFile(it).toString() } },
        videoSound = { file -> realPortraits.soundFile(file)?.let { Uri.fromFile(it).toString() } },
        showCallScreen = { DialerInCallService.showCall(app) },
    )

    /** Whether there is a real call. Large models wait while there is one. */
    val callActive = MutableStateFlow(false)

    private val modelCoordinator by lazy { ModelCoordinator(callActive) }

    private val modelStore: ModelStore by lazy {
        val store = androidModelStore(app, time, dispatchers) { modelCoordinator.loaded.value }
        ForegroundModelStore(store, ImportKeepAlive(app))
    }

    /** Installed picker tests supply the real importer pointed at an isolated catalog and folder. */
    internal var settingsModelStoreForTest: ModelStore? = null

    private val voice by lazy { deviceVoice(app, modelCoordinator, dispatchers) }

    private val backups by lazy {
        val recovery = databaseRecovery(
            app,
            unusable = { realData.await().unavailable != null },
            phone = { androidData },
            dispatchers = dispatchers,
            time = time,
            files = { media },
        )
        val documents = PickedDocuments(app.contentResolver)
        AppBackupFiles({ realData.await().transfer }, documents, dispatchers.io, recovery)
    }

    private val greetings by lazy {
        AndroidGreetingStudio(app, files, appScope, dispatchers.io) { callActive.value }
    }

    /** The settings pages' services, with [sample]'s stand-ins for the sample pages. */
    fun settingsPorts(sample: SettingsPorts): SettingsPorts = AppSettingsPorts(
        sample,
        { if (BuildConfig.DEBUG) settingsModelStoreForTest ?: modelStore else modelStore },
        { backups },
        importedVoices { voice },
        { greetings },
    )

    /** Plays the encrypted recordings and the voicemail of real pages. */
    fun sealedAudio(): SealedAudio =
        AppVoicemailAudio(app.contentResolver, SealedRecordings(app.filesDir, recordingFiles(app)))

    private val lazyRealPortraits = lazy { AppPortraitMedia(AndroidPortraitMedia(app, dispatchers)) }

    private val realPortraits: AppPortraitMedia get() = lazyRealPortraits.value

    private val samplePortraits by lazy { AppPortraitMedia(AndroidPortraitMedia(app, dispatchers, sample = true)) }

    fun portraitMedia(origin: DataOrigin): PortraitMediaStore = appPortraits(origin)

    private fun appPortraits(origin: DataOrigin): AppPortraitMedia = when (origin) {
        DataOrigin.Real -> realPortraits
        DataOrigin.Sample -> samplePortraits
    }

    private val avatars = HashMap<DataOrigin, AvatarPictures>()

    /** The pictures of the avatars on the pages of [origin]. Main thread only. */
    fun avatarPictures(origin: DataOrigin): AvatarPictures = avatars.getOrPut(origin) {
        AppAvatarPictures(
            repositories = repositories(origin),
            pictures = { appPortraits(origin) },
            // Sample pages never read the phone's contacts.
            contactPhoto = { photo ->
                if (origin == DataOrigin.Real) androidData.contactPhotos.read(photo).valueOrNull() else null
            },
            dispatchers = dispatchers,
            scope = appScope,
        )
    }

    private val previewRings = HashMap<DataOrigin, CallPreviewRing>()

    /**
     * What the previews on the call pages of [origin] draw and play, in the user's [theme]. Main
     * thread only.
     */
    fun callPreview(origin: DataOrigin, theme: ThemeSettings): CallPreviewSupport {
        val renderer = callPortraitRenderer(portraitMedia(origin))
        return CallPreviewSupport(
            picture = { portrait, name -> callerPicture(renderer, portrait, name) },
            ring = previewRings.getOrPut(origin) { newPreviewRing(origin) },
            theme = theme,
        )
    }

    private fun newPreviewRing(origin: DataOrigin): CallPreviewRing {
        val real = origin == DataOrigin.Real
        val preview = androidCallRingPreview(
            context = app,
            repositories = repositories(origin),
            scope = mainScope,
            dispatchers = dispatchers,
            sample = !real,
            toneFile = { file -> if (real) files.find(file)?.let { Uri.fromFile(it).toString() } else null },
            videoSound = { file -> appPortraits(origin).soundFile(file)?.let { Uri.fromFile(it).toString() } },
        )
        val heard = preview.state
            .map { PreviewRingState(it.playing, it.notice) }
            .stateIn(mainScope, SharingStarted.Eagerly, PreviewRingState())
        return CallPreviewRing(heard, preview::toggle, preview::stop, callActive, mainScope)
    }

    private val location by lazy { AndroidLocationSource(app) }

    /** Kept once, so that what it learned about the position carries from one question to the next. */
    private val currentPlace by lazy { CurrentPlace(location, NetworkCountryGuesser(app)) }

    /**
     * Location for the places pages of real data, and whether a test on this phone has shown that
     * the recording notice can be spoken into a call.
     */
    val placesDevice by lazy {
        // Whether any kind of call has proven it. Each call is checked again when it is used.
        val spoken = recording.system.capabilities.speechProbe().state().map { it == CapabilityState.Available }
        PlacesDevice(location, currentPlace, spoken)
    }

    private val lazyRecording = lazy {
        RecordingHub(
            RecordingParts(
                app = app,
                dispatchers = dispatchers,
                time = time,
                processScope = appScope,
                gateway = { phone },
                data = realData,
                emergency = ::isEmergency,
                coordinator = modelCoordinator,
                models = { modelStore },
                voice = { voice },
                place = currentPlace,
                callActive = callActive,
                turns = speechTurns,
                openings = callOpenings,
                greetings = greetingRecordings,
                assistant = assistantOnCalls,
                stamp = ::stamp,
                sounds = { recordings -> voicemailSounds(app.contentResolver, recordings) },
            ),
        )
    }

    /** The production Telecom timestamp mapping, also checked by the installed place-tag test. */
    internal fun stamp(call: CallId): CallStamp? {
        val details = LiveCalls.calls.firstOrNull { callId(it.key) == call }?.details ?: return null
        return CallStamp(
            number = details.handle?.schemeSpecificPart.orEmpty(),
            createdAt = details.creationTimeMillis,
            connectedAt = details.connectTimeMillis,
        )
    }

    /** Recording, transcripts, summaries and the call audio test, for real calls only. */
    val recording: RecordingHub get() = lazyRecording.value

    /** One sound at a time into calls, for the notice, the assistant and typing. */
    private val speechTurns by lazy { SpeechTurns() }

    private val callOpenings by lazy { CallOpenings() }

    private val greetingRecordings by lazy { AppGreetingRecordings(files, dispatchers.io) }

    private val assistantOnCalls = object : AssistantOnCalls {
        override fun owns(call: CallId): Boolean =
            madeStranded?.holds(call) == true || madeAssistant?.owns(call) == true

        override fun holdsMicrophone(): Boolean =
            madeStranded?.pending == true || madeAssistant?.holdsMicrophone() == true
    }

    private val lazyStranded: Lazy<StrandedCalls> = lazy {
        StrandedCalls(
            PreferenceOwnedCallMarker(app),
            StrandedWorld(
                phone = phone,
                alert = RingingAlert(AndroidAlertDevice(app, alertRinger)),
                createdAt = { call ->
                    LiveCalls.calls.firstOrNull { callId(it.key) == call }?.details?.creationTimeMillis
                },
                emergency = ::isEmergency,
                changed = { if (lazyRecording.isInitialized()) recording.recording.refresh() },
            ),
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            // Its mark is a file, which the main thread must not wait for.
            reading = dispatchers.io,
            writing = dispatchers.io,
        )
    }

    private val madeStranded: StrandedCalls?
        get() = if (lazyStranded.isInitialized()) lazyStranded.value else null

    /**
     * Takes up a call the assistant had when an earlier process ended. Call it as each call is
     * added, before anything else may act on the call. It never fails.
     */
    @Suppress("TooGenericExceptionCaught")
    fun recoverStrandedCall() {
        try {
            lazyStranded.value.start()
        } catch (failed: RuntimeException) {
            Log.w("SmartDialerAssistant", "A stranded call could not be looked after: ${failed.javaClass.simpleName}")
        }
    }

    private val lazyAssistant: Lazy<AssistantHub> = lazy {
        AssistantHub(
            AssistantParts(
                app = app,
                dispatchers = dispatchers,
                time = time,
                processScope = appScope,
                recording = recording,
                phone = phone,
                data = realData,
                features = { features },
                models = { modelStore },
                voice = { voice },
                turns = speechTurns,
                openings = callOpenings,
                greetings = greetingRecordings,
                emergency = ::isEmergency,
                isEmergencyNumber = {
                    checkNotNull(app.getSystemService(TelephonyManager::class.java)).isEmergencyNumber(it.raw)
                },
                outgoingCalls = {
                    val outgoing = CallFilter(kinds = setOf(CallKind.Outgoing))
                    androidData.callLog.callsResult(outgoing, EMERGENCY_CHECKED_CALLS).first()
                },
                judge = ::judge,
                // Posted, so that the call service never hears of it in the middle of a change.
                ringingChanged = { mainHandler.post { LiveCalls.changed() } },
                stranded = lazyStranded.value,
                alertRinger = alertRinger,
            ),
        )
    }

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /** Screening, Take a Message and type-to-speak, for real calls only. Main thread only. */
    val assistant: AssistantHub get() = lazyAssistant.value

    private val madeAssistant: AssistantCoordinator?
        get() = if (lazyAssistant.isInitialized()) lazyAssistant.value.coordinator else null

    /** Installed notification tests can supply an assistant backed by fixture audio. Main thread only. */
    internal var notificationScreeningOverride: NotificationScreening? = null

    private val notificationScreening: NotificationScreening? get() = notificationScreeningOverride ?: madeAssistant

    /** What the call controls ask first, or null while there is nothing to ask. */
    val assistantControls: AssistantControls?
        get() = listOfNotNull(madeStranded, madeAssistant).takeIf { it.isNotEmpty() }?.let(::ControlsInTurn)

    @Suppress("TooGenericExceptionCaught")
    fun offersScreening(call: CallId): Boolean = try {
        notificationScreening?.offersScreening(call) == true
    } catch (_: RuntimeException) {
        false
    }

    fun screenFromNotification(call: CallId) {
        notificationScreening?.screenFromNotification(call)
    }

    /** Whether the app's ringing leaves [call] out for now. In doubt, it rings. */
    @Suppress("TooGenericExceptionCaught")
    fun assistantHoldsRinging(call: CallId): Boolean = try {
        madeAssistant?.holdsRinging(call) == true
    } catch (_: RuntimeException) {
        false
    }

    /** Whether the assistant keeps the microphone of a call off. */
    fun assistantHoldsMicrophone(): Boolean = assistantOnCalls.holdsMicrophone()

    /** The calls are gone. */
    fun assistantCallsGone() {
        if (lazyAssistant.isInitialized()) lazyAssistant.value.callsGone()
    }

    private suspend fun judge(call: CallId): CallJudgement? {
        val live = LiveCalls.calls.firstOrNull { callId(it.key) == call } ?: return null
        return (app as? CallModuleOwner)?.callModule?.judge(live.call)
    }

    /**
     * An emergency call, or one that may be a call back after one. In doubt, true. It goes by the
     * call's one decision, which screening, ringing, the screens and the sensors share. For the
     * moment that is being made, `PhoneCall.emergencyUndecided` holds back what would act on it.
     */
    private fun isEmergency(call: PhoneCall): Boolean =
        call.emergencyCallback || LiveCalls.mayBeEmergency(call.id) || isEmergencyNumber(call.party)

    private fun isEmergencyNumber(party: Party): Boolean {
        val number = (party as? Party.Known)?.number ?: return false
        return try {
            checkNotNull(app.getSystemService(TelephonyManager::class.java)).isEmergencyNumber(number.raw)
        } catch (unknown: RuntimeException) {
            true
        }
    }

    /** Marks the real numbers that an imported list calls likely spam, for those a page asks about. */
    val spamCheck: SpamCheck by lazy {
        val data = realData.repositories
        spamCheck(data.rules.rules(), data.rules.numberLists(), dispatchers.compute) { number ->
            callerLists.identify(number, ContactStatus.NotContact, simDiallingPlan(app)).spam != null
        }
    }

    /** The call screening role, or null when it cannot be told apart. */
    fun screeningRole(): ScreeningRole? = (app as? CallModuleOwner)?.callModule?.screeningRole

    /** What one window's real call screen shows beyond the phone. */
    fun callScreenModel(): CallScreenViewModel = callScreenModel(recording.forCallScreen())

    /** The assistant for the call screens, or null should it not start: the screens work without it. */
    @Suppress("TooGenericExceptionCaught")
    private fun startedAssistant(): AssistantCoordinator? = try {
        assistant.start()
        assistant.coordinator
    } catch (failed: RuntimeException) {
        Log.w("SmartDialerAssistant", "The assistant is unavailable: ${failed.javaClass.simpleName}")
        null
    }

    private fun callScreenModel(shown: CallScreenRecording) = CallScreenViewModel(
        assistant = startedAssistant(),
        gateway = telecom(DataOrigin.Real),
        contacts = realData.repositories.contacts,
        portraits = realData.repositories.portraits,
        signals = ScreeningBoard.signals,
        spam = ScreeningBoard.spam,
        touchBlocked = ScreeningBoard.touchBlocked,
        renderer = callPortraitRenderer(portraitMedia(DataOrigin.Real)),
        recorder = shown.recorder,
        transcripts = shown.transcripts,
        captions = shown.captions,
        translations = shown.translations,
        notes = liveNotes,
        replies = realData.repositories.settings.replies.value,
    )

    private val lazyTelecom = lazy {
        val telephony = app.getSystemService(TelephonyManager::class.java)
        RealTelecomGateway(
            system = AndroidPhoneSystem(app),
            emergency = { checkNotNull(telephony).isEmergencyNumber(it.raw) },
            readSims = { androidData.sims.sims().valueOrNull().orEmpty() },
            scope = appScope,
            main = dispatchers.main,
            live = LiveCalls.board,
        )
    }

    /** The real phone, for the app's own parts. Screens are given [telecom]. */
    private val phone: TelecomGateway get() = lazyTelecom.value

    /** The real phone as the user's controls see it: the assistant is asked first. */
    private val userTelecom by lazy { AssistantGateway(phone) { assistantControls } }

    private val sampleTelecom by lazy { SamplePhone(newSampleTelecom(time)) }

    private val sampleIds by lazy { SampleIds(RandomIds) }

    private val deviceChanges = DeviceChanges()

    private var dataPermissions: Set<String>? = null

    val features: FeatureRegistry by lazy {
        val saved = flow { emit(realData.await().unavailable == null) }
        // Both are made here, on the main thread; the checks collect from them elsewhere.
        val capabilities = recording.system.capabilities
        val models = modelStore
        val probes = CheckingProbes(
            ::isDefaultDialer,
            ::isGranted,
            saved,
            deviceChanges.changes,
            dispatchers.io,
            audio = {
                CallAudioProbes(
                    capabilities.shizukuProbe(),
                    capabilities.recordingProbe(),
                    capabilities.speechProbe(),
                    capabilities.hearingProbe(),
                )
            },
            models = { models.models().map { all -> all.map { it.kind }.toSet() } },
        )
        ControlledFeatures(DefaultFeatureRegistry(featureSpecs(probes), appScope), assistantStateForTests, appScope)
    }

    /** Test seam, always null in the app: installed tests set what the assistant feature reports. */
    val assistantStateForTests = MutableStateFlow<CapabilityState?>(null)

    /** The calls a missed call's notification and the widgets ask for. Main thread only. */
    val outsideCalls by lazy {
        OutsideCalls(
            telecom = { telecom(DataOrigin.Real) },
            contacts = { realData.repositories.contacts },
            prefs = { realData.repositories.personPrefs },
            scope = mainScope,
        )
    }

    fun repositories(origin: DataOrigin): Repositories = when (origin) {
        DataOrigin.Real -> realData.repositories
        DataOrigin.Sample -> sample
    }

    fun telecom(origin: DataOrigin): TelecomGateway = when (origin) {
        DataOrigin.Real -> userTelecom
        DataOrigin.Sample -> sampleTelecom
    }

    fun ids(origin: DataOrigin): IdSource = when (origin) {
        DataOrigin.Real -> RandomIds
        DataOrigin.Sample -> sampleIds
    }

    fun isGranted(permission: String): Boolean =
        app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun isDefaultDialer(): Boolean =
        app.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == app.packageName

    /**
     * Finishes interrupted contact picture edits before moving saved choices to contacts' new
     * lookup keys. A change that cannot be made is tried again on the next resume.
     */
    @Suppress("TooGenericExceptionCaught")
    fun followRenamedContacts() {
        appScope.launch {
            try {
                val saved = realData.await()
                if (saved.unavailable == null) {
                    contactPictures.reconcile()
                    saved.repositories.followRenamed()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                Log.w("SmartDialerContacts", "Renamed contacts were not followed: ${failed.javaClass.simpleName}")
            }
        }
    }

    /**
     * Call when permissions or the phone app role may have changed. It updates what already
     * exists and builds nothing.
     */
    fun deviceChanged() {
        deviceChanges.changed()
        if (lazyRecording.isInitialized()) lazyRecording.value.system.shizuku.refresh()
        val granted = (DATA_READ_PERMISSIONS + DATA_WRITE_PERMISSIONS).filter(::isGranted).toSet()
        // Lists already on screen read again only when a permission differs.
        if (granted != dataPermissions && lazyAndroidData.isInitialized()) androidData.refresh()
        // Becoming the phone app is what lets voicemail be read, and changes no permission above.
        if (lazyVoicemail.isInitialized()) lazyVoicemail.value.refresh()
        dataPermissions = granted
        if (lazyTelecom.isInitialized()) lazyTelecom.value.refresh()
    }
}
