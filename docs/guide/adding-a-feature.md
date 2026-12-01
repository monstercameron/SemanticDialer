# Adding a feature

A feature usually needs a switch in the registry, a check of what the phone allows, data, a page,
strings and tests. The example is **Gestures** (flip to silence, pocket protection), which is small
and touches every layer.

Short names: `domain/` is `android/core/domain/src/main/kotlin/dev/smartdialer/domain/`, and
`app/` is `android/app/src/main/kotlin/dev/smartdialer/`.

## 1. Name the feature

- Add an entry to `FeatureId` in
  [FeatureId.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/capability/FeatureId.kt).
  The order follows [BUILD-LIST.md](../../BUILD-LIST.md). Here: `FeatureId.Gestures`.
- Give it a name the user reads: a branch in `featureNameRes` in
  [Capability.kt](../../android/core/ui/src/main/kotlin/dev/smartdialer/ui/components/Capability.kt)
  and the string `ui_feature_gestures`.

## 2. Describe the data

- Type in `core:model`: `GestureSettings` in
  [AppSettings.kt](../../android/core/model/src/main/kotlin/dev/smartdialer/model/AppSettings.kt).
- Interface in `core:domain`. A small group of settings is a `SettingsStore<T>` in `SettingsStores`
  ([Repositories.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/data/Repositories.kt)).
  A list of things gets its own repository interface in `domain/data/`.
- Rules for every repository: reads are `Flow`, writes are `suspend`, types are immutable, and
  implementations are safe to call from the main thread.
- If a write can carry an id, guard it in
  [SampleGuard.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/data/SampleGuard.kt).
  Gesture settings carry none, so the guard passes the store through.

## 3. Implement it everywhere

| Implementation | Gestures example |
|---|---|
| Saved data | `gestureLayout` and the `SettingStore` in `RealSettings`: [Settings.kt](../../android/core/storage/src/main/kotlin/dev/smartdialer/storage/db/Settings.kt) |
| Sample preview | [SampleSettings.kt](../../android/data/sample/src/main/kotlin/dev/smartdialer/sample/SampleSettings.kt) |
| Fake for tests | `fakeSettingsStores` in [FakeRepositories.kt](../../android/core/testing/src/main/kotlin/dev/smartdialer/testing/data/FakeRepositories.kt) |
| Before the database opens | [DeferredRepositories.kt](../../android/app/src/main/kotlin/dev/smartdialer/data/DeferredRepositories.kt) |
| When it cannot be opened | [UnavailableData.kt](../../android/app/src/main/kotlin/dev/smartdialer/data/UnavailableData.kt) (both gestures off) |

A new saved field or record also changes the export file. Read "Changing the format" in
[export-format.md](../export-format.md) first. Never edit a released database migration; add one in
[Schema.kt](../../android/core/storage/src/main/kotlin/dev/smartdialer/storage/db/Schema.kt).

## 4. Use it

Whatever acts on the data asks through an interface that `app` implements. Gestures:

1. `platform:telecom` declares `gestureSettings()` in
   [CallData.kt](../../android/platform/telecom/src/main/kotlin/dev/smartdialer/platform/telecom/CallData.kt).
2. [AppCallData](../../android/app/src/main/kotlin/dev/smartdialer/telecom/AppCallData.kt) answers
   from the real database, turns both gestures off while a possible emergency callback rings, and
   throws if the choices cannot be read.
3. [InCallCoordinator](../../android/platform/telecom/src/main/kotlin/dev/smartdialer/platform/telecom/incall/InCallCoordinator.kt)
   passes them to `CallGestures`. Without them the sensors stay off.

## 5. Register the switch and its checks

In `featureSpecs`
([FeatureSpecs.kt](../../android/app/src/main/kotlin/dev/smartdialer/features/FeatureSpecs.kt)):

```kotlin
// Flip to silence, pocket protection and the appearance choices.
on(FeatureId.Gestures, probes.savedData(), requires = needing(FeatureId.Calls)),
```

- `on` or `off` is the switch. Turn it on only when the parts are connected to the real phone and
  real data.
- `requires` lists features that must be available first. Cycles are rejected.
- Each probe is a `CapabilityProbe`. Until it has answered, the feature counts as paused.

Existing probes are in
[DeviceProbes.kt](../../android/app/src/main/kotlin/dev/smartdialer/features/DeviceProbes.kt). For
a new kind of check, add a method there. A new `PauseReason` or `Fix`
([CapabilityState.kt](../../android/core/domain/src/main/kotlin/dev/smartdialer/domain/capability/CapabilityState.kt))
also needs its words in `Capability.kt` and its action in
[FixLauncher.kt](../../android/app/src/main/kotlin/dev/smartdialer/permissions/FixLauncher.kt).

## 6. Add the page

| File | Change |
|---|---|
| [Page.kt](../../android/core/ui/src/main/kotlin/dev/smartdialer/ui/nav/Page.kt) | `Page.Gestures`, its area and title |
| [Route.kt](../../android/core/ui/src/main/kotlin/dev/smartdialer/ui/nav/Route.kt) | `Destination.of` and `takesNoArguments`. A page with arguments gets its own `Destination` class |
| [ShellLayout.kt](../../android/app/src/main/kotlin/dev/smartdialer/ShellLayout.kt) | Its tab, and which list it sits beside on wide screens |
| [SettingsPages.kt](../../android/feature/settings/src/main/kotlin/dev/smartdialer/feature/settings/SettingsPages.kt) | The `when` branch in the area's entry function |
| [SettingsHomePage.kt](../../android/feature/settings/src/main/kotlin/dev/smartdialer/feature/settings/home/SettingsHomePage.kt) | The link to it |
| [GesturesPage.kt](../../android/feature/settings/src/main/kotlin/dev/smartdialer/feature/settings/gestures/GesturesPage.kt) | The screen |
| [GesturesViewModel.kt](../../android/feature/settings/src/main/kotlin/dev/smartdialer/feature/settings/gestures/GesturesViewModel.kt) | State and saving |

Only the page function reads `LocalRepositories`; it hands the view model narrow interfaces:

```kotlin
val settings = LocalRepositories.current.settings
val model = pageViewModel { GesturesViewModel(settings.gestures, settings.appearance) }
```

It passes `gate = rememberGate(FeatureId.Gestures)` to its scaffold.
[Gate.kt](../../android/feature/settings/src/main/kotlin/dev/smartdialer/feature/settings/common/Gate.kt)
then shows the shared `CapabilityNotice` on real pages. A feature that is not enabled shows the
notice and a way to the labelled sample preview. Never show sample rows on a real page.

## 7. Add the strings

- Page title: `ui_page_gestures_title` in
  [core/ui strings](../../android/core/ui/src/main/res/values/strings.xml).
- Page text: `settings_gestures_*` in
  [settings strings](../../android/feature/settings/src/main/res/values/strings.xml). Each module
  has its own name prefix.
- Add the Spanish text in the matching `values-es` folder.
- Follow [i18n-and-a11y.md](../i18n-and-a11y.md): no joined sentences, numbered placeholders,
  curly apostrophes.

## 8. Test it

| Checks | Test file |
|---|---|
| View model saves | [PageViewModelsTest.kt](../../android/feature/settings/src/test/kotlin/dev/smartdialer/feature/settings/home/PageViewModelsTest.kt) |
| Saved and read back | [SavingTests.kt](../../android/core/storage/src/sharedTest/kotlin/dev/smartdialer/storage/db/SavingTests.kt) |
| Safety rule in the adapter | [AppCallDataTest.kt](../../android/app/src/test/kotlin/dev/smartdialer/telecom/AppCallDataTest.kt) |
| Behaviour during a call | [InCallCoordinatorTest.kt](../../android/platform/telecom/src/test/kotlin/dev/smartdialer/platform/telecom/incall/InCallCoordinatorTest.kt), [GestureTest.kt](../../android/platform/telecom/src/test/kotlin/dev/smartdialer/platform/telecom/gestures/GestureTest.kt) |
| Which switches are on | [FeatureSpecsTest.kt](../../android/app/src/test/kotlin/dev/smartdialer/features/FeatureSpecsTest.kt) (update it when you flip one) |
| Page titles | [PageTitleTest.kt](../../android/core/ui/src/test/kotlin/dev/smartdialer/ui/nav/PageTitleTest.kt) |
| String rules | [StringResourcesTest.kt](../../android/feature/settings/src/test/kotlin/dev/smartdialer/feature/settings/StringResourcesTest.kt) |
| Page on a device | [SettingsAccessibilityTest.kt](../../android/feature/settings/src/androidTest/kotlin/dev/smartdialer/feature/settings/SettingsAccessibilityTest.kt) |

A new repository interface should also get a contract test in `core:testing`, run against every
implementation. See [testing](testing.md).

Last: add any permission to the manifest of the module that needs it, and run
`.\tools\test-all.ps1`.
