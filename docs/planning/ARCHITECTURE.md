# Architecture

A description of the code as it is on 2026-12-01. It was checked by reading the code; nothing was
built or run for it. Section numbers are cited in code comments and build files, so keep them. For a
shorter tour, see the [guide](../guide/README.md).

Paths are relative to `android/`. `app:` means `app/src/main/kotlin/dev/smartdialer/`, `domain:`
means `core/domain/src/main/kotlin/dev/smartdialer/domain/`.

## 1. Shape and leftovers

Screens depend on interfaces in `core:domain`. Android, storage and model code implement them in
separate modules. The `app` module builds the objects and connects them.

Where the code still differs from the intended structure:

| Leftover | Where |
|---|---|
| The old shared `AppState` and `SampleData` still back the sample preview | `core/ui/src/main/kotlin/dev/smartdialer/ui/data/`, `data:sample`, `core:storage` |
| So `core:storage` and `data:sample` depend on `core:ui` | `gradle/module-rules.gradle.kts` (`temporary`) |
| Routes are mirrored into `AppState` for screens that still read it | `app:SampleRouteBridge.kt` |
| An older copy of the region table and of the saved recording choices serves the sample screens (the rules themselves are only in `core:domain`) | `ui/data/Places.kt`, `ui/data/RegionTable.kt` |
| The app, not `platform:telecom`, owns Android's calls | `app:phone/` |
| `:checks:engines` remains although the app now includes both engines | `checks/engines/` |
| No Compose stability configuration for `core:model` | build files |

Other open problems are in [BACKLOG.md](BACKLOG.md).

## 2. Modules

```text
app                  composition root: Application, AppGraph, activities, shell, call service
core/model           pure Kotlin: ids and immutable types
core/domain          pure Kotlin: interfaces and rules
core/testing         pure Kotlin: fakes, test clock, contract tests
core/designsystem    theme and colors
core/ui              components, navigation, formatting; old sample state
core/storage         real database, number lists, export/import; sample preview storage
data/sample          sample implementations of the repositories and a pretend phone
data/android         contacts, call log, SIMs, location, media import, voicemail
platform/telecom     call screening, caller signals, gestures
platform/audio       call capture and speech through Shizuku, audio test, encrypted sound
engine/speech        speech to text, voice, model import
engine/summary       summaries
feature/*            everyday, calls, records, portraits, sound, places, settings
checks/engines       empty app that exposes what the engines add to a manifest
benchmark            startup measurements and baseline profile
```

The list matches [settings.gradle.kts](../../android/settings.gradle.kts). A diagram is in the
[guide](../guide/architecture.md).

### Dependency direction

```text
app          -> core/*, data/*, platform/*, engine/*, feature/*; benchmark (baseline profile only)
feature/*    -> core/ui, core/designsystem, core/domain, core/model
data/*, platform/*, engine/*  -> core/domain, core/model
core/storage -> core/domain, core/model
core/ui      -> core/designsystem, core/domain, core/model
core/domain  -> core/model
core/testing -> core/domain, core/model
benchmark    -> app
checks/engines -> engine/*
(temporary)  core/storage, data/sample -> core/ui
```

- Features never depend on each other, or on data, platform, engine or storage modules.
- Implementation modules never depend on each other. `app` connects them through domain interfaces.
- Third-party runtimes stay inside the module that wraps them (`implementation`, not `api`).
- `core/testing` is allowed in test configurations only.
- `checkModuleDependencies` fails the build on a forbidden dependency, and `testModuleRules` tests
  the rules. Both are in [module-rules.gradle.kts](../../android/gradle/module-rules.gradle.kts).
- Offline checks: `checkOffline<Variant>` for every app module, and `forbidInternet<Variant>` and
  `forbidPlay<Variant>` for `:app`.

Versions are in [libs.versions.toml](../../android/gradle/libs.versions.toml), and downloads are
checked against `gradle/verification-metadata.xml`. There is no Room and no injection library: the
database is the platform's SQLite.

## 3. Interfaces

Conventions: reads are `Flow`, writes are `suspend`, types are immutable, ids are typed
(`PersonId`, `CallId`), times are `Instant` and `Duration`, and the UI formats all text.

| Area | Main types (in `domain:`) | Real implementation |
|---|---|---|
| Time, threads, ids | `TimeSource`, `AppDispatchers`, `IdSource` (`platform/`) | `SystemTimeSource`, `RandomIds` |
| Data | `Repositories`: contacts, call log, notes, transcripts, recordings, messages, person choices, rules, places, portraits, sounds, `SettingsStores` (`data/`) | `core:storage`, `data:android` |
| Phone | `TelecomGateway`, `OutgoingCallRouter` (`telecom/`) | `app:telecom/RealTelecomGateway.kt`, `app:phone/LiveCallBoard.kt` |
| Features | `FeatureRegistry`, `FeatureSpec`, `CapabilityProbe`, `CapabilityState`, `Fix` (`capability/`) | `DefaultFeatureRegistry`, specs in `app:features/` |
| Blocking | `RulesEngine`, `OrderedRulesEngine` (`rules/`) | pure Kotlin |
| Number lists | `NumberListRepository`, `CallerLists` (`lists/`) | `core:storage` |
| Location | `LocationSource`, `CountryGuesser`, `CurrentPlace` (`location/`) | `data:android` |
| Recording | `ConsentPolicy`, `RecordingController`, `RecordingGrant`, `CallAudioCapture`, `CallAudioInjector`, `NoticeAudio` (`recording/`) | `NoticeRecordingController`, `platform:audio` |
| Engines | `SpeechToText`, `Voice`, `Summarizer`, `ModelStore`, `ModelCoordinator` (`speech/`) | `engine:speech`, `engine:summary` |
| Assistant | `CallAssistant`, `TypeToSpeak`, `AssistantPorts` (`assistant/`) | `app:assistant/` |
| Export | `DataTransfer`, `ExportMedia` (`export/`) | `core:storage` `export/` |
| Voicemail | `VoicemailRepository`, `CombinedMessages` (`voicemail/`) | `data:android`; not connected |

### Behaviour the interfaces promise

- **Settings** are one small immutable type per area, never one shared class.
- **Telecom**: requests are only requests. What happened appears in `calls` and `audio`. Screens
  never see Android's telecom types.
- **Rules** are pure and without state. When something is not known, the call rings.
- **Recording**: a `RecordingGrant` can be made only inside `NoticeRecordingController`, which always
  applies `LocationConsentPolicy`. See [recording consent](../guide/recording-consent.md).
- **Engines** run off the main thread, can be cancelled, and load a model only when needed.
  `ModelCoordinator` limits what is loaded and makes large models wait during a call.

### Feature registry

`FeatureId` lists every feature in build-list order (`Calls` through `Translation`). A feature is
`NotEnabled` if it, or anything it requires, is switched off. Otherwise the first requirement, then
the first probe, that is not available decides, and the result is `Paused` with a reason and
sometimes a `Fix`. A probe that has not answered counts as paused. The specs are all in
`app:features/FeatureSpecs.kt`; every `FeatureId` is switched on and gated by its requirements and
probes (Watch/Auto covers phone-side Telecom controls only).

`CapabilityNotice` in `core/ui` shows the state. A `Fix` is data; `app:permissions/FixLauncher.kt`
turns it into an Android screen. Recording on a live call checks the phone and the consent rules
directly (`app:recording/RecordingFacts.kt`), not only the registry.

## 4. Sample and real data

- `data:sample` implements the repository interfaces over invented data. `core:storage` implements
  the real ones; contacts and the call log come from `data:android`.
- `Repositories` has a `DataOrigin`. A real bundle refuses any write that carries an id starting with
  `sample:` (`domain:data/SampleGuard.kt`).
- A `Route` carries its origin. A page opened from a page stays in the same origin; only
  `openSample` enters a preview and only the app's own tabs leave it.
- `app:PageEnvironment.kt` gives each page the repositories, phone, ids and media of its origin.
- A feature that is not enabled shows a notice and a labelled preview. A real page never shows sample
  rows.
- Android services get only real objects. `platform/*` cannot depend on `data/sample`.
- The app starts on real data. Sample and real data use separate databases; nothing moves between
  them.

## 5. Dependency injection

By hand, with constructor parameters.

- `SmartDialerApp` holds a lazy `AppGraph` and the `CallModule` that the screening service needs
  (`app:AppGraph.kt`). Starting the process builds nothing else.
- Everything in the graph is made when first used, so a ringing call waits for nothing unrelated and
  loads no large model.
- `RealData.repositories` exists at once. Until the database opens, reads and writes wait and
  settings show cautious values (`app:data/DeferredRepositories.kt`). If it cannot be opened, the
  bundle is empty and says why (`app:data/UnavailableData.kt`).
- Recording and the assistant have their own hubs (`app:recording/RecordingHub.kt`,
  `app:assistant/AssistantHub.kt`), built from the graph.
- Pages read composition locals (`core/ui` `nav/Locals.kt`): `LocalRoute`, `LocalRepositories`,
  `LocalTelecom`, `LocalIds`, `LocalFeatures`, `LocalTimeSource`, `LocalFix`. Features add their own
  for services that have no domain interface. Only a page's entry function reads them and passes
  narrow interfaces to its `ViewModel`, keyed by the route.

## 6. Storage

| Store | Content | Protection |
|---|---|---|
| `real-data.db` | The user's data | Values sealed with a data key that the Keystore wraps once; keyed hashes for lookup |
| `number-lists.db` | Imported lists | Its own wrapped key |
| `sample-data.db` and `settings` preferences | Sample preview | Values sealed under a Keystore key; plain preferences for appearance and similar |
| Files | Audio, portraits, ringtones, greetings, models | Recordings and messages encrypted; the others not |

- The database has versioned migrations (`core/storage` `db/Schema.kt`). A released version is never
  edited.
- Search keeps no index: it opens the sealed rows a page at a time and keeps only what it finds. How
  long that takes on a phone with thousands of calls has not been measured
  ([performance](performance.md)).
- A recording cannot be stored without a consent record.
- Unreadable rows are kept. Choices that protect someone are never replaced by looser defaults.
- Android backup and device transfer are excluded. Moving data uses the
  [export file](../export-format.md).

Details: [data and privacy](../guide/data-and-privacy.md).

## 7. Migration

The app began as screens over one sample state. The move to the structure above is nearly complete.

### Routes

`Navigator` keeps a stack of `Route`s, each a typed `Destination` plus a `DataOrigin`
(`core/ui` `nav/Route.kt`, `Navigator.kt`). `open(page)` still exists for screens that have not moved
to destinations; `RouteBridge` finds their arguments.

### Waves

| Wave | Task | State |
|---|---|---|
| 0-4 | Git, new modules, model types, contracts, fakes, sample adapters, rules, consent, registry | Done |
| 5 | Graph, routes, composition locals, capability notice, formats | Done |
| 6 | Features moved to repositories, routes and view models | Done for real pages; some preview code still reads `AppState` |
| 7a | Give sample data its own state and delete the adapters over `AppState` | Not done |
| 7b | Delete `ui:data`, the `AppState` storage code, the route bridge and the temporary dependencies; move components that draw `PortraitCard` to the model type | Not done |

The order in which real features are connected and enabled is [BUILD-LIST.md](../../BUILD-LIST.md).
Moving Android's calls from `app:phone/` to `platform:telecom` is also still to do.

### Working rules

- When agents work in parallel, each edits only its own files. One integrator at a time owns the
  shared ones: `settings.gradle.kts`, root and `app` Gradle files, the version catalog, the app
  manifest, `AppGraph.kt`, `PageHost.kt`, `Page.kt`, `ShellLayout.kt` and the contracts in
  `core/model` and `core/domain`.
- Modules declare their own permissions and services in their own manifests.
- One build at a time (`tools/gradle.ps1`).

### Done means

- No screen imports an implementation module, `SampleData` or an Android telecom type.
- Rules, consent, registry and repositories have computer tests using fake time.
- Before real calls are trusted on a real phone: a ringing call shows with the screen locked after a
  cold start. Measure that time, app start and list scrolling on a phone, and keep the numbers. Not
  done.
