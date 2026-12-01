# Architecture overview

The app is one Gradle project in [android](../../android) with 22 modules, listed in
[settings.gradle.kts](../../android/settings.gradle.kts). Screens talk to interfaces; the `app`
module connects them to the code that uses Android.

## Modules

Arrows show the project dependencies the main code declares. Test-only dependencies are left out.

```mermaid
flowchart TD
    app[":app"]
    subgraph features["Screens"]
        feature[":feature:everyday, calls, records,<br/>portraits, sound, places, settings"]
    end
    subgraph impl["Implementations"]
        android[":data:android"]
        sample[":data:sample"]
        telecom[":platform:telecom"]
        audio[":platform:audio"]
        speech[":engine:speech"]
        summary[":engine:summary"]
    end
    storage[":core:storage"]
    ui[":core:ui"]
    design[":core:designsystem"]
    domain[":core:domain"]
    model[":core:model"]
    testing[":core:testing (tests only)"]
    bench[":benchmark"]
    check[":checks:engines"]

    app --> feature
    app --> impl
    app --> storage
    app --> ui
    app --> domain
    app -. baseline profile .-> bench
    bench -. measures .-> app

    feature --> ui
    feature --> domain

    android --> domain
    sample --> domain
    sample -. temporary .-> ui
    telecom --> domain
    audio --> domain
    speech --> domain
    summary --> domain

    storage --> domain
    storage -. temporary .-> ui

    ui --> design
    ui --> domain
    domain --> model
    testing --> domain

    check --> speech
    check --> summary
```

Most modules that point to `:core:domain` also see `:core:model`, directly or through it.

| Module | Holds |
|---|---|
| `:app` | Application class, [AppGraph](../../android/app/src/main/kotlin/dev/smartdialer/AppGraph.kt), activities, the call service, wiring of recording and the assistant |
| `:core:model` | Ids and immutable data types. Pure Kotlin |
| `:core:domain` | Interfaces and rules: calls, data, features, blocking, recording, assistant, export. Pure Kotlin |
| `:core:testing` | Fakes, test clock and shared contract tests. Pure Kotlin |
| `:core:designsystem` | Colors and theme |
| `:core:ui` | Shared components, navigation, formatting. Also the old sample state |
| `:core:storage` | The encrypted database, number lists, export and import, and the sample preview's saved state |
| `:data:android` | Contacts, call log, SIMs, location, media import, voicemail |
| `:data:sample` | Invented data and a pretend phone for previews |
| `:platform:telecom` | Call screening, caller signals, gestures |
| `:platform:audio` | Call audio through Shizuku, the audio test, encrypted sound files |
| `:engine:speech` | Speech to text, the voice, model import |
| `:engine:summary` | Summaries |
| `:feature:*` | The seven groups of screens |
| `:benchmark` | Startup measurements and the baseline profile |
| `:checks:engines` | An empty app that shows what the engines add to a manifest |

## Module rules

[module-rules.gradle.kts](../../android/gradle/module-rules.gradle.kts) enforces these. Every
`check`, `assemble` and `bundle` task runs `checkModuleDependencies`.

| Module | May depend on |
|---|---|
| `:app` | `core`, `data`, `engine`, `feature` and `platform` modules; `:benchmark` for the baseline profile only |
| `:feature:*` | `:core:domain`, `:core:model`, `:core:ui`, `:core:designsystem` |
| `:core:ui` | `:core:domain`, `:core:model`, `:core:designsystem` |
| `:core:domain` | `:core:model` |
| `:core:testing` | `:core:domain`, `:core:model` |
| `:core:storage` | `:core:domain`, `:core:model`; `:core:ui` for now |
| `:data:*`, `:engine:*`, `:platform:*` | `:core:domain`, `:core:model`; `:data:sample` also `:core:ui` for now |
| `:benchmark` | `:app` |
| `:checks:engines` | `:engine:*` |
| `:core:model`, `:core:designsystem` | no module |

- Any module may use `:core:testing`, but only in tests.
- Features never depend on each other or on implementation modules. Implementation modules never
  depend on each other.
- Google Play, Play services and Firebase libraries are rejected. Every app module also fails to
  build if its merged manifest asks for the internet (see
  [build.gradle.kts](../../android/build.gradle.kts) and
  [app/build.gradle.kts](../../android/app/build.gradle.kts)).

A new kind of module needs a new rule.

## Five ideas that explain most of the code

1. **One graph.** `AppGraph` builds the long-lived objects by hand, each when first used, so that a
   ringing call waits for nothing it does not need. There is no injection library.
2. **Real or sample, never both.** Data comes in a `Repositories` bundle with a `DataOrigin`. Each
   page gets the bundle and phone of its route's origin through
   [PageEnvironment](../../android/app/src/main/kotlin/dev/smartdialer/PageEnvironment.kt). The real
   bundle refuses ids that start with `sample:`.
3. **A feature registry.** [FeatureRegistry](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/capability/FeatureRegistry.kt)
   says whether each feature is available, paused (with a reason and often a fix) or not enabled.
4. **Unreadable is not default.** Where a saved choice protects someone, a value that cannot be read
   blocks the action instead of falling back to a looser default. See `Reading` in
   [Consent.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/recording/Consent.kt).
5. **When in doubt, ring.** Screening, ringing and the assistant leave a call ringing, or give it
   back to you, when something fails.
