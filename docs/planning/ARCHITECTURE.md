# Architecture

A proposal, written from a snapshot of the code on 2026-12-01 at about 04:00. Three agents were
editing then (persistence, call screens, recording consent), so findings in `core/storage`,
`feature/calls` and consent code may already be out of date. Nothing was built or run.

Paths are relative to `android/`. `app:` means `app/src/main/kotlin/dev/smartdialer/`, `ui:` means
`core/ui/src/main/kotlin/dev/smartdialer/ui/`, `storage:` means
`core/storage/src/main/kotlin/dev/smartdialer/storage/`.

## 1. Problems today

Worth keeping: the storage module's care with unreadable data, the internet-permission build check,
the one place that applies insets, and the consent tests.

| # | Problem | Where |
|---|---|---|
| 1 | One mutable `AppState` holds domain data, settings, navigation arguments and simulated status. Every screen can change anything, and most features need edits to this file. | `ui:data/AppState.kt`, `ui:data/Settings.kt` |
| 2 | People are identified by display name: favorites, notes, SIM, sound, portrait, region, recording choice, deleted messages. Two equal names or a rename break this. | `ui:data/People.kt`, `Sound.kt`, `Portraits.kt`, `Places.kt` |
| 3 | Screens read the global `SampleData` directly, so there is no seam for real data. | `feature/everyday` (Home, Search, Keypad, History), `feature/calls/IncomingPages.kt`, `ui:data/Places.kt` |
| 4 | Display text is stored as data: "Today, 2:14 PM", lengths as "0:38", consent as a sentence that is parsed back with a regex, message kind chosen by the sender's name. | `ui:data/Calls.kt`, `Contacts.kt`, `feature/records/CallNotesModel.kt`, `Messages.kt` |
| 5 | Navigation has no arguments; callers set globals (`person`, `callId`, `placeId`, `patternId`) first. `CallStore.byId` falls back to the first record, so a bad id shows another person's notes. | `ui:nav/Navigator.kt`, `ui:data/Calls.kt` |
| 6 | Real and simulated calls share nothing. `CallActivity` has its own screen; the designed call pages drive `CallSession`. The keypad opens a simulated call even when the app is the default dialer. | `app:phone/*`, `feature/calls/CallSession.kt`, `feature/everyday/Keypad.kt` |
| 7 | The real call path is a global `LiveCalls` holding the service. There is no notification, SIM choice, conference or contact name, and the activity is started directly from the service. | `app:phone/LiveCalls.kt`, `DialerInCallService.kt` |
| 8 | Domain rules and types live in a Compose UI module, so storage depends on UI and services would too. | `ui:data/`, `core/storage/build.gradle.kts` |
| 9 | Consent is enforced twice, in the policy and again in the screen layer; the time of a "yes" is hard-coded as 161 seconds. Real recording must not depend on a screen. | `ui:data/Places.kt`, `feature/calls/CallSession.kt` |
| 10 | Passing state is kept in `WeakHashMap<AppState, ...>` globals. | `CallSession.kt`, `feature/everyday/EverydayStore.kt` |
| 11 | Storage saves a fixed list built at start: call records added later get no saved part. Each change re-encodes the whole item (a full transcript while typing) on the main thread. All rows are loaded at start, each needing a Keystore operation. This suits sample data, not thousands of calls or search. | `storage:PrivateParts.kt`, `Keeper.kt`, `AppStorage.kt`, `Vault.kt` |
| 12 | The sample database also holds things the user really typed (blocked numbers, rules, places, notes), keyed to sample people. Settings are shared with no sample/real split. | `storage:Android.kt`, `PrivateParts.kt` |
| 13 | Time and threads are taken directly (`System.currentTimeMillis`, `SystemClock`, executors, `delay`), including ids made from the time. | `app:phone/CallActivity.kt`, `PlaceEditor.kt`, `feature/sound/Editor.kt`, `AppStorage.kt` |
| 14 | There is no feature switch or capability state (BUILD-LIST expects one). "Not enabled yet" is a toast in one module; other statuses are booleans such as `shizukuRunning`. | `feature/everyday/Common.kt`, `ui:data/Settings.kt` |
| 15 | Adding a page touches central files: `Page`, `PageHost`, `ShellLayout`, the area's `when`. These collide between parallel agents. | `ui:nav/Page.kt`, `app:ShellLayout.kt` |
| 16 | Screenshot extras are accepted by the exported activity in every build. | `app:MainActivity.kt` |
| 17 | The folder is not a git repository, so parallel edits cannot be reviewed, merged or undone. | project root |

## 2. Target modules

```
app                composition root: Application, AppGraph, activities, shell
core/model         pure Kotlin: ids and immutable entities                     (new)
core/domain        pure Kotlin: interfaces, rules, consent, feature registry   (new)
core/testing       pure Kotlin: fakes, test clock                              (new)
core/designsystem  as now
core/ui            components and navigation; no data after migration
core/storage       real database, settings, files, export/import
data/sample        sample implementations of every repository and the gateway  (new)
data/android       contacts, call log, SIMs, location, media import            (new)
platform/telecom   in-call and screening services, notifications, ringer       (new)
platform/audio     playback, capture, speaking into calls (Shizuku)            (new)
engine/speech      speech to text, voice                                       (new)
engine/summary     summaries                                                   (new)
feature/*          the seven existing modules
```

`core/storage` keeps its name to avoid churn. Create a module only when a wave needs it.

### Dependency direction

```
app -> feature/*, data/*, platform/*, engine/*, core/*
feature/*                               -> core/ui, core/designsystem, core/domain, core/model
core/storage, data/*, platform/*, engine/* -> core/domain, core/model
core/ui     -> core/designsystem, core/domain, core/model
core/domain -> core/model
```

- Features never depend on each other, or on data, platform, engine or storage modules.
- Implementation modules never depend on each other. `app` connects them through domain interfaces.
- A root Gradle task fails the build on a forbidden project dependency.
- Until wave 7, `core/storage` and `data/sample` may also depend on `core/ui` (for `AppState`).
- List `core/model` in a Compose stability configuration, so its immutable types skip recomposition.

### Libraries

| Add | Why |
|---|---|
| `org.jetbrains.kotlin.jvm` plugin | Pure modules with fast computer-only tests |
| `kotlinx-coroutines-core`, `-android`, `-test` | Used today only transitively; declare it, and test with virtual time |
| `lifecycle-viewmodel-compose` | Page state that survives folding; replaces the `WeakHashMap` stores |
| A model runtime, later | Needed for on-device models; keep it inside `engine/*` and choose it then |

No Room (platform SQLite is enough and avoids code generation) and no DI library.

## 3. Interfaces

Rules for all of them: reads are `Flow`, writes are `suspend`, types are immutable, ids are typed,
times are `Instant` and `Duration`, and text is formatted in the UI. Implementations are main-safe.

### Model (the shared vocabulary)

```kotlin
@JvmInline value class PersonId(val value: String)   // contact lookup key, or normalized number
@JvmInline value class CallId(val value: String)     // our own id; survives call-log trimming
@JvmInline value class PhoneNumber(val raw: String)
sealed interface Party { data class Known(val number: PhoneNumber, val person: PersonId?) : Party
                         data object Hidden : Party }
```

### Time, threads, ids

```kotlin
interface TimeSource { fun now(): Instant; fun elapsed(): Duration; fun zone(): ZoneId }
data class AppDispatchers(val main: CoroutineDispatcher, val io: CoroutineDispatcher,
                          val compute: CoroutineDispatcher)
fun interface IdSource { fun newId(): String }
```

### Repositories

```kotlin
enum class DataOrigin { Real, Sample }
class Repositories(val origin: DataOrigin, val contacts: ContactRepository,
    val callLog: CallLogRepository, val notes: CallNotesRepository, /* the rest below */)

interface ContactRepository {
    fun contacts(query: String = ""): Flow<List<Contact>>
    fun person(id: PersonId): Flow<Person?>
    suspend fun lookup(number: PhoneNumber): Person?
    suspend fun setFavorite(id: PersonId, favorite: Boolean)
}
interface CallLogRepository {
    fun calls(filter: CallFilter, limit: Int): Flow<List<CallEntry>>
    suspend fun delete(ids: Set<CallId>)
}
interface CallNotesRepository {
    fun notes(id: CallId): Flow<CallNotes?>
    suspend fun apply(id: CallId, edit: NotesEdit)           // small edits, not whole records
    suspend fun search(text: String, limit: Int): List<SearchHit>
}
interface RecordingRepository { fun recordings(): Flow<List<Recording>>
    suspend fun create(call: CallId, grant: RecordingGrant): RecordingSink
    suspend fun delete(id: RecordingId) }
interface TranscriptRepository { fun lines(id: CallId): Flow<List<TranscriptLine>>
    suspend fun append(id: CallId, line: TranscriptLine)
    suspend fun correct(id: CallId, line: LineId, text: String?) }
interface MessageRepository { fun messages(): Flow<List<VoiceMessage>>
    suspend fun markRead(id: MessageId); suspend fun delete(id: MessageId) }
interface PersonPrefsRepository { fun prefs(id: PersonId): Flow<PersonPrefs>   // note, SIM, region, sound
    suspend fun update(id: PersonId, change: (PersonPrefs) -> PersonPrefs) }
interface RuleRepository { fun rules(): Flow<BlockingConfig>; suspend fun save(config: BlockingConfig) }
interface PlaceRepository { fun places(): Flow<List<Place>>; suspend fun save(place: Place)
    suspend fun delete(id: PlaceId) }
interface PortraitRepository { fun portrait(id: PersonId): Flow<Portrait>; suspend fun save(p: Portrait) }
interface SoundRepository { fun catalog(): Flow<SoundCatalog>; suspend fun save(p: VibrationPattern) }
interface SettingsStore<T> { val value: StateFlow<T>; suspend fun update(change: (T) -> T) }
```

Settings are one small data class per area (`RingSettings`, `RecordingSettings`, and so on), never
one shared class.

### Telecom gateway

```kotlin
interface TelecomGateway {
    val calls: StateFlow<List<PhoneCall>>        // id, party, state, abilities, connectedAt, sim
    val audio: StateFlow<CallAudio>              // muted, route, available routes
    suspend fun place(number: PhoneNumber, sim: SimId? = null): PlaceResult
    fun send(id: CallId, action: CallAction): ActionResult
                 // Answer, Reject, End, Hold, Resume, Merge, Swap, Dtmf, ChooseSim
    fun setMuted(muted: Boolean)
    fun setRoute(route: AudioRoute)
}
```

`platform/telecom` owns the Android `Call` objects; nothing else sees them. The call pages render a
state made from this interface, so real and sample calls use the same screens. Android expects the
default dialer to show every call, so these pages must handle all call states before they replace
`CallActivity`'s screen.

### Feature registry and capability state

```kotlin
enum class FeatureId { Calls, CallAudio, Recents, Gestures, Portraits, Ringtones, Vibration,
    Blocking, SpamLists, Places, Backup, Recording, Transcripts, Summaries, TakeMessage,
    ManualScreening, AutoScreening, TypeToSpeak, RecordingBackup, WatchAndCar, CallerNames,
    VisualVoicemail, Translation }                    // B1 to B23, in order

sealed interface CapabilityState {
    data object Available : CapabilityState
    data class Paused(val reason: PauseReason, val fix: Fix?) : CapabilityState
    data object NotEnabled : CapabilityState
}
// PauseReason: NotDefaultDialer, PermissionMissing, ShizukuNotRunning, NoCallAudio,
//              NoSpeechIntoCalls, ModelMissing, DependencyPaused(feature)
fun interface CapabilityProbe { fun state(): Flow<CapabilityState> }
class FeatureSpec(val id: FeatureId, val enabled: Boolean, val requires: Set<FeatureId>,
                  val probes: List<CapabilityProbe>)
interface FeatureRegistry { fun state(id: FeatureId): StateFlow<CapabilityState> }
```

A disabled feature is `NotEnabled`. Otherwise the first paused requirement or probe wins. Specs are
listed in one file in `app`. One shared `CapabilityNotice` component shows the reason, the fix and
the ordinary action offered instead. A `Fix` is data; `app` turns it into an Android intent.

### Speech and summary engines

```kotlin
interface SpeechToText {
    fun live(audio: Flow<AudioChunk>): Flow<TranscriptEvent>          // partial and final lines
    suspend fun transcribe(audio: AudioSource, onProgress: (Float) -> Unit): List<TranscriptLine>
}
interface Voice { fun speak(text: String, voice: VoiceId): Flow<AudioChunk> }
interface Summarizer { suspend fun summarize(lines: List<TranscriptLine>): CallSummary }
interface ModelStore { fun models(): Flow<List<ModelInfo>>
    suspend fun import(source: FileRef, kind: ModelKind): ImportResult
    suspend fun delete(id: ModelId) }
interface CallAudioCapture { fun capture(call: CallId, grant: RecordingGrant): Flow<AudioChunk> }
interface CallAudioInjector { suspend fun play(call: CallId, audio: Flow<AudioChunk>): InjectResult }
```

Engines run off the main thread, can be cancelled, load a model only when needed and release it.
Run one large model at a time. After-call work must resume after the process is stopped.

### Rules and recording policy

```kotlin
fun interface RulesEngine { fun decide(call: IncomingCall, context: RuleContext): RuleDecision }
// RuleContext: config, isContact, emergencyCallback, recentCalls, spamMatch, verification, now, zone
// RuleDecision(action: RuleAction, reason: RuleReason)

fun interface ConsentPolicy { fun evaluate(input: ConsentInput): ConsentDecision }
interface RecordingController { fun state(call: CallId): StateFlow<RecordingState>
    fun confirm(call: CallId, answer: ConsentAnswer); fun stop(call: CallId) }
```

Both policies are pure functions with table tests. Contacts and emergency callbacks are never
blocked. `RecordingGrant` can be created only inside the recording package of `core/domain`, so
capture and saving cannot start without consent. Hearing the yes needs a separate, memory-only
path that cannot save (see PLAN phase 3); design it in B12.

## 4. Sample and real data

- `data/sample` and `core/storage` implement the same interfaces. `app` builds two `Repositories`.
- A page receives exactly one bundle. A route carries its `DataOrigin`, and opening a page from a
  sample page stays in sample. One list can therefore never mix the two.
- A `NotEnabled` page says so and offers a labeled sample preview. A not-enabled section inside a
  real page shows the notice, never sample rows.
- Sample has its own simulated gateway and engines. Android services get only the real objects, and
  `platform/*` cannot depend on `data/sample`.
- Separate database files and settings files. The real database starts empty: nothing is migrated
  from `sample-data.db`. Say so before the first real feature, because it holds typed-in rules and
  notes. Appearance settings may carry over.
- Sample ids start with `sample:` and the real database rejects them.

## 5. Dependency injection

By hand, with constructor parameters. No library: there is one app and a few dozen objects, and a
framework adds build time and code generation.

```kotlin
class SmartDialerApp : Application() { val graph by lazy { AppGraph(this) } }
class AppGraph(app: Application) {
    val time: TimeSource; val dispatchers: AppDispatchers; val appScope: CoroutineScope
    val real: Repositories; val sample: Repositories
    val telecom: TelecomGateway; val sampleTelecom: TelecomGateway
    val features: FeatureRegistry
}
```

- Services and activities read the graph from the application. Everything is `lazy`, so a ringing
  call does not wait for unrelated data or load any model.
- `app` provides `LocalRepositories`, `LocalTelecom` and `LocalFeatures` per page. Only a page's
  entry function reads them and passes narrow interfaces to its `ViewModel`.
- No other singletons. Tests construct classes with fakes from `core/testing`.

## 6. Storage decision to make

Real data needs tables with indexes, paged queries and versioned migrations in platform SQLite.
The current per-value sealing makes search and bulk reads hard (problem 11). Recommended: seal
sensitive columns with a data key that the Keystore wraps once, and search with an index held in
memory. If that proves slow, the choice is a plain index in app-private storage (relying on
Android's disk encryption). That weakens protection, so it needs your approval. Audio and media are
files, referenced by rows.

## 7. Migration

### Working rules

- Only the files listed for a task may be edited. Anything else is a request to the integrator.
- One integrator at a time owns the shared files: `settings.gradle.kts`, root and `app` Gradle
  files, `gradle/libs.versions.toml`, the app manifest, `AppGraph.kt`, `PageHost.kt`, `Page.kt`,
  `ShellLayout.kt`. Contracts in `core/model` and `core/domain` also change only through it.
- Modules declare their own permissions and services in their own manifests.
- One build at a time (`tools/gradle.ps1`). A wave ends when the app builds and tests pass; then
  commit. Tasks that share a module (waves 3 and 4) touch only their own files; a broken file is
  fixed by its owner.

"domain/x" means `core/domain/src/{main,test}/kotlin/dev/smartdialer/domain/x/`.

| Wave | Task | Owns |
|---|---|---|
| 0 | Land the three running tasks; start git | no new edits |
| 1 | Scaffold new core and sample modules, dependency check | Gradle files, new modules' build files |
| 2 | Model types | `core/model/**` |
| 3a | Time, ids, capability contracts | `domain/platform`, `domain/capability` |
| 3b | Repository contracts | `domain/data` |
| 3c | Telecom contract | `domain/telecom` |
| 3d | Speech, model and audio contracts | `domain/speech` |
| 3e | Rules and recording contracts | `domain/rules`, `domain/recording` |
| 4a | Fakes and test clock | `core/testing/**` |
| 4b | Sample repositories and gateway, as adapters over `AppState` so there is one source of truth | `data/sample/**` |
| 4c | Rules engine and tests | `domain/rules` |
| 4d | Consent policy and controller, ported from `Places.kt` with its tests and region table | `domain/recording`, `tools/generate-android-data.mjs` |
| 4e | Feature registry | `domain/capability` |
| 5a | Graph (the real bundle starts empty), application class, routes with arguments (old `open(page)` stays; routes also set the old globals), locals, new module dependencies | integrator files, `app:**`, `ui:nav/**`, `core/ui` and feature `build.gradle.kts` |
| 5b | Capability notice and formatting of times and lengths | new files `ui:components/Capability.kt`, `Format.kt` |
| 6a-g | Move one feature each to repositories, routes and `ViewModel`s: everyday, records, calls, settings, places, sound, portraits | `feature/<name>/**` |
| 7a | Give sample data its own state; delete the adapters | `data/sample/**` |
| 7b | Then, alone: delete `ui:data`, `AppState` storage code, route bridge, old dependencies | `core/ui/**`, `core/storage/**`, `app/**`, integrator files |

Components that draw `PortraitCard` (`ui:components/Media.kt`, `PortraitArt.kt`) move to the model
type in 7b. If a feature in wave 6 needs a missing contract
method, add it in a short contract task between batches.

### Real features (after wave 7, in BUILD-LIST order)

Each batch ends with an integrator task (manifest, graph, enable the switch after its check passes).

| Batch | Parallel tasks and their files |
|---|---|
| B1-B2 | `platform/telecom/**` (take over from `app:phone`, notifications, SIM choice; the integrator deletes the old files); `feature/calls/**`; audio probe in `platform/audio/**` |
| B3 | database and person preferences in `core/storage/**`; `data/android/**` contacts, call log, SIMs; `feature/everyday/**` |
| B4-B7, B10 | gestures and ringer in `platform/telecom/**`; `feature/sound/**`; portraits: `feature/portraits/**` plus `data/android/media/**`; places: `feature/places/**` plus `data/android/location/**` |
| B8-B9 | screening service in `platform/telecom/**`; `domain/rules` and list import in `core/storage/**`; blocking pages in `feature/settings/**` |
| B11 | export and import in `core/storage/**`; its page in `feature/settings/**` |
| B12 | `platform/audio/**`; `domain/recording`; recording tables in `core/storage/**` |
| B13-B14 | `engine/speech/**`; `engine/summary/**`; `feature/records/**` |
| B15-B23 | one task per module touched, planned when reached |

Rows run one after another unless their files do not overlap. Engines (B13-B14) may be built early
against fakes, since their contracts exist after wave 3.

### Done means

- No screen imports an implementation module, `SampleData` or an Android telecom type.
- Rules, consent, registry and repositories have computer-only tests using fake time.
- Before B1 reaches a real phone: a ringing call shows with the screen locked after a cold start.
  Measure that time, app start and list scrolling on a phone, and keep the numbers.
