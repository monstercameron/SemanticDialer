# Performance

## Data and screen work, 2026-12-01 (later the same day)

Done and checked on the computer only. No device or emulator was used, and **nothing here is a
timing**. The static review further down is older than this and than the real-data modules: its
file references to `AppState` screens, and its items on a missing release build and benchmark
module, no longer describe the code.

### Measured on the computer

2,000 calls, each with notes, one recording and five transcript lines; the database kept in memory
that the storage tests use. "Queries" are calls to `Database.select`.

| Operation | Before | After |
|-----------|--------|-------|
| Records behind a page of 200 calls (notes and recordings) | 602 queries, 1,000 rows | 5 queries, 600 rows |
| Recordings read for one person's history | all 2,000: 4,001 queries, 6,000 rows | the page's 200: 2 queries, 400 rows |
| Search that has to look at everything: most rows from one query | 10,000 | 50 |
| Same search: queries / rows read | 2 / 12,000 | 2,081 / 12,000 |
| JVM heap still held after that search (about, one run) | 3,970 KiB, grows with the data | 212 KiB |

Both sides were measured with the same temporary test, the "before" one on commit `74f38b1`.
`ScaleTest` (storage) and `HistoryReadsTest` (everyday, 3,000 calls) keep the query counts, page
sizes and read bounds as unit tests. Query plans were checked with the computer's SQLite 3.49
against a copy of the schema; Android 13 ships an older SQLite.

### What changed

- **History reads.** Home and a person's history ask `CallNotesRepository.savedFor` and
  `RecordingRepository.forCalls` for the calls of the page. Notes are found by item, or by the
  spans of time in which a live record of a listed call can be dated. Consent records for a list
  of recordings, messages or notes are read together, not once or twice for each row. `item IN`
  is asked without `live`, which SQLite would otherwise answer by walking every live row.
- **One visible difference.** While a person's history has older calls still to read, records
  older than the oldest listed call (a recording whose call Android dropped) appear when the list
  reaches them, no longer at its foot from the start. With all calls read, or the log unreadable,
  everything shows as before.
- **Search.** The in-memory index of opened text is gone. Each search reads 50 calls' notes, and
  at most 200 transcript lines or person notes, at a time, opens them off the main thread, keeps
  only hits and stops at the result limit or when cancelled. Nothing is cached or written, and no
  text is logged. The 150 ms typing pause stays; Recordings now reads nothing until it has passed.
- **The cost of that.** Every search opens rows again, where the old one opened them once per
  process. A word found nowhere opens every note and line, with one query for each call whose
  notes do not match. This is the main thing to time on a phone.
- **Main thread.** History, Home and contact rows are put together and sorted on a background
  dispatcher. The sample preview's storage (preferences file, sample database) is made only when a
  preview is shown, not at every start. The setup question reads permissions, role and
  preferences off the main thread. The daily cleanup is scheduled off the main thread.
- **Start.** Clearing stale call notifications and taking up waiting recording work run after the
  first frame.
- **Compose.** Lists of recordings, messages, history and favorites make their formatters once for
  the list. Before, each recording or message row watched the clock setting and kept its own
  clock, and each such row and each favorite asked the phone for its country. Search excerpts are
  remembered.
  Dialog lists have keys. Row models are `@Immutable`; `android/compose-stability.conf` declares
  the model and time types unchanging for `feature:everyday` and `feature:records`. Reading the
  keyboard inset, copying a pane's color scheme and making the theme no longer redraw whole pages
  (§2.1, §2.2 below).

### Still to measure on a device

- Search: first result and no-result times with 1,000 and 5,000 calls with long transcripts, on
  the slowest phone. If too slow, options are larger pages, one cursor for all lines of a page, or
  a bounded in-memory cache; never a stored plaintext index.
- Whether writes during a live call wait noticeably while a search runs.
- Query plans and times on the phone's SQLite, and the history with real call logs.
- Cold start to first frame and to ready content with the benchmark module; StrictMode in debug to
  find main-thread disk or provider access that reading the code missed.
- Recomposition counts while the keyboard opens and while lists scroll; frame times.
- That the first-frame deferral runs, that the setup questions still appear as before, and that
  wallpaper colors still follow a change of wallpaper.

### Not changed

- Call screens, ringing, recording consent and captions belong to other work. The cold ringing
  path's preference read (critic review, Performance row) is still there.
- Recording upkeep after start and the daily job still read every recording, off the main thread.
- The Recordings page still reads up to 500 calls' notes, and a person's history reads all their
  messages.
- `AndroidCallLogRepository.places()` reads the log rows of every tagged call.

# Earlier static review

Date: 2026-12-01, about 04:00. Scope: `android/`. No build, device, emulator or profiler was used.
Other agents were editing code during the review, so line numbers may drift. `PlainSettings.kt`
and `PrivateParts.kt` in `core/storage` are newer than the APK inspected here.

**No speed problem has been demonstrated.** Nothing was timed. The only measurements are of the
existing debug APK.

Labels used below:

- **Measured**: read from the APK file.
- **Code**: the behaviour follows from the source; its cost is not measured.
- **Suspected**: needs a device to confirm that it happens or that it matters.

Paths are relative to `android/`. File names without a path are in these folders:
`app/src/main/kotlin/dev/smartdialer/`, `core/*/src/main/kotlin/dev/smartdialer/*/`,
`feature/*/src/main/kotlin/dev/smartdialer/feature/*/`.

## 1. Order of work

| # | Item | Basis | Effort |
|---|------|-------|--------|
| 1 | Add a minified, resource-shrunk release variant (§8) | Measured size, Code | S |
| 2 | Add benchmark and baseline profile modules; record a baseline (§10, §11) | Code | M |
| 3 | Keep full storage loading off the incoming-call path (§4) | Code | S–M |
| 4 | Stop the keyboard animation from recomposing whole pages (§2.1) | Code | S |
| 5 | Debounce saves and move tree encoding off the main thread (§3.1) | Code | M |
| 6 | One lazy item per row before real call logs and contacts arrive (§5) | Code | M |
| 7 | Stop animations and timers that are not visible (§6) | Code | S |
| 8 | Replace `material-icons-extended` with the icons in use (§9) | Measured | S–M |

## 2. Recomposition and stability

Kotlin 2.4.21 with the Compose compiler plugin: strong skipping is the default, so an unstable
parameter is compared by instance. There is no stability configuration file and no compiler
report setup.

### 2.1 Keyboard animation reaches the whole page (Code; highest-value check)

1. `AppShell.kt:116` reads `WindowInsets.ime.getBottom(density) > 0` directly in the
   `BoxWithConstraints` content. The inset changes on each frame of the keyboard animation, so
   that scope is invalidated each time, although only the Boolean is used.
2. `AppShell.kt:95` then builds a new `ShellLayout`. It holds a `List<Page>`
   (`ShellLayout.kt:14`), so it is unstable, and `Panes` receives a new instance and cannot skip.
3. `AppShell.kt:245-246` calls `MaterialExpressiveTheme` with `scheme.copy(...)`, a new
   `ColorScheme` each time. In the APK's material3 1.5.0, `ColorScheme` has no `equals`, and the
   theme values are provided through `staticCompositionLocalOf`. A changed value in a static
   local recomposes all content under the provider.

Expected result: the visible page recomposes in full on every keyboard frame. The chain is read
from source and library bytecode; confirm it with recomposition counts (Layout Inspector, open the
keyboard on Search and on Call notes).

Fix:

- `val ime = WindowInsets.ime; val keyboardOpen by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }`
- `remember(scheme, color) { scheme.copy(surface = color, background = color) }`
- `remember` the layout, or mark `ShellLayout` `@Immutable` so it compares by value.

`feature/records/.../CallNotes.kt:89` has the same direct inset read. There it also recomputes the
filtered line list (`:120-123`) and passes a new `List<Int>` down. Apply the same `derivedStateOf`.

### 2.2 Smaller items

| Where | What | Basis |
|-------|------|-------|
| `Theme.kt:32,41` | Dynamic color scheme and `MotionScheme.expressive()` are not remembered. If `SmartDialerTheme` re-executes with wallpaper colors, a new scheme invalidates its whole content. Remember by `(context, dark)` and the configuration, so wallpaper changes still apply. | Code; how often it re-executes is unmeasured |
| `phone/CallActivity.kt:94,170-190` | `status()` returns a value, so its once-a-second `seconds` read invalidates `CallScreen`. Make the status line its own Unit composable. Children with stable arguments should still skip. | Code, small |
| `Home.kt:80-88,111-116,219`, `EverydayStore.kt` `recents()` | New lists on each recomposition, passed to `Favorites` and `FilterChipRow`, which therefore cannot skip. `remember`/`derivedStateOf` the lists. | Code |
| `Media.kt` `AudioPlayer` caller, `CallNotes.kt:264` | `markers = call.timedNotes.map {…}` allocates each time; playback updates 4 times a second (`records/Common.kt:132-139`). The recomposition is contained in the player block. | Code, small |
| `Controls.kt:145-166`, `Keypad.kt:214`, `PortraitGallery.kt:113` and similar | Animated corner and color values are read in composition, so the component recomposes on each animation frame while pressed. Scope is small. Change only if a trace shows it (draw or layer lambdas). | Code, cost suspected low |

Good as written: `CallNotes.kt:125` and `CallNotesSections.kt:103` use `derivedStateOf` so only
the changing transcript lines redraw; the portrait clock is read while drawing
(`MediaMotion.kt:40-57`).

## 3. Work in composition or on the main thread

### 3.1 Saving (Code)

- `AppStorage.kt:86-88`: each saved item has a `snapshotFlow` collected on the main dispatcher, and
  `watched.read()` builds the complete tree there. For a call this encodes every transcript line,
  summary and note (`PrivateParts.kt:81-93`, `encodeCall`).
- At startup every part is read on the main thread twice: in the `Watched` constructor
  (`Keeper.kt:10`) and in the first flow emission.
- There is no debounce. Each distinct change, such as a keystroke in a call note, queues a JSON
  write, a Keystore encryption and a database write (`Keeper.kt:62`, `Android.kt:103-109`); each
  setting change calls `commit()` (`Android.kt:163`). The executor queue has no limit.

Suggested: debounce text changes (about 500 ms, flush on `onStop`), coalesce queued writes per
item, take only an immutable snapshot on the main thread and encode on the worker.

### 3.2 In composition (Code; trivial with today's sample data of 9 contacts and 3 calls)

| Where | Work repeated on recomposition |
|-------|-------------------------------|
| `Search.kt:58-67` | Contact filter and full search of notes and transcripts, per keystroke |
| `Recordings.kt:81-91` | Same, inside a lazy item |
| `Keypad.kt:94`, `Matching.kt:16-34` | NFD normalization of every name word per typed digit |
| `Contacts.kt:24` | Sort and group, not remembered |
| `Home.kt:56-60,83-88` | Linear lookups inside filters |
| `CallNotes.kt:120-123,270+` | Line filter and match counts |

With real contacts and logs, move search and indexing to a background coroutine and `remember`
sorted results.

## 4. Startup path and incoming call

Launcher start: `MainActivity.onCreate` → `AppStorage.get` → on the main thread: `AppState()`
with sample data, build of all setting and private part lists, and `preferences.all`
(`AppStorage.kt:52-54`, `Android.kt:150`), which waits for the preferences file. A worker then
opens SQLite, reads every row and decrypts each (`AppStorage.kt:55-63`, `Vault.kt:53`).

- **Code:** the app shows an empty surface until all rows are decrypted and applied
  (`MainActivity.kt:56`). First frame and usable content are therefore separate moments, and
  `reportFullyDrawn` is not called.
- **Code:** `existingKey()` runs `containsAlias` and `getKey` for every row
  (`Android.kt:85-86,115`).
- **Suspected:** Keystore calls cross processes, so load time may grow noticeably with row count.
  Cache the `SecretKey`; measure with 10, 1,000 and 5,000 rows.

Incoming call: `DialerInCallService.onCallAdded` (`phone/DialerInCallService.kt:15`) →
`startActivity` → `CallActivity.onCreate` → `AppStorage.get` (`CallActivity.kt:65`).

- **Code:** in a cold process this starts the whole storage load, although the comment at `:64`
  says only the theme is needed. `finish()` is posted back to the main thread, where it applies
  saved data and encodes every part (§3.1), possibly while the call screen draws its first frames.
- Suggested: split a settings-only reader (theme) from the private store; start the private load
  after the first call frame, or not at all for this activity.
- **Suspected:** the launch relies on `startActivity` alone, with no full-screen-intent
  notification. Test locked, unlocked, screen off and after a reboot. This affects whether the
  screen appears as well as how fast.

No `Application` class or app-defined startup initializer was seen in the manifest.

## 5. Lists and keys

**Code:** several screens use a lazy list but put a whole group into one item, with `forEach`
inside. All rows of the group are composed together and have no per-row key.

| Screen | Where |
|--------|-------|
| Home recents (one item per day) | `Home.kt:121-146` |
| Contacts (one item per letter) | `Contacts.kt:46-65` |
| Search results | `Search.kt:81-119` |
| Call history | `History.kt` `Groups.forEach` → `inGroup.forEach` |
| Recordings (all results in one item) | `Recordings.kt:81-107` |
| Messages | `Messages.kt:97-108` |
| Live transcript and screening (`Column` + `verticalScroll`) | `LiveTranscriptPage.kt:128`, `ScreeningPage.kt:148` |

- Lazy items without a key: `ReviewTools.kt:164`, `Messages.kt:95,96,97,109,187`,
  `PlaceEditor.kt:263,278`. These are short or fixed; low priority.
- Keyed correctly: favorites, portrait grid, region rows, call-note transcript lines.
- **Code:** `ListsBackdrop.kt:56-68` compares every slot with every row while drawing, so cost
  grows with the square of the group size. `:53` also writes state during arrange. Fix before
  groups can be large (draw the backdrop per row, or index rows by slot).

Use `items(list, key = …)` with a per-item segment shape, as `segmentShape` in
`records/Common.kt` already allows. Use stable ids, not names, for real data.

## 6. Animations and timers while not visible

| Where | What continues | Basis |
|-------|----------------|-------|
| `AppearancePage.kt:151,291` | `LoadingShape()` sits in a scrolling column and stays composed when scrolled away, also as a second pane | Code |
| `PortraitEditor.kt:251` (scroll at `:108`) | Moving portrait keeps its frame loop after the preview scrolls off | Code |
| `InCallPages.kt:113` | Moving portrait redraws full screen for the whole call behind a 66–85% veil | Code; pause it or confirm the battery cost is acceptable |
| `ScreeningPage.kt:170,178,276` | Loading indicator in a scrolling column | Code |
| `sound/Common.kt:101-113` | Melody preview loops on `delay` until toggled or the page is removed; backgrounding does not remove it | Code that nothing stops it on `onStop`; confirm on device |
| `records/Common.kt:132-139`, `AssistantPages.kt:168-174`, `CallActivity.kt:175-181` | `delay` timers with no lifecycle gate | Same |

Frame-clock animations are expected to pause when the activity stops (Compose's lifecycle-aware
recomposer); verify rather than assume. Use `repeatOnLifecycle(STARTED)` for timers and a
visibility check for the portrait and indicators.

While a moving portrait draws, `PortraitArt.kt:57` allocates a gradient each frame (Aurora), and
`:290-318` draws rows × columns of text and may create up to about 33 cached typefaces (Flow).
**Suspected** cost; trace the portrait incoming screen on the slowest target device.

## 7. Memory risks

No leak was found. Nothing here is measured.

- Process singletons (`AppStorage`, `LiveCalls`) hold the application context or clear their
  references (`LiveCalls.clear`, called from `onUnbind`). Call callbacks are unregistered.
- `storage.whenReady` briefly holds a lambda that captures the activity; it is cleared on load.
- The `WeakHashMap` stores (`EverydayStore.kt`, `CallSession.kt`) do not reference their key.
- **Code:** `Vault.load` reads all blobs into memory at once, plus the state and a last-saved tree
  per part (`Keeper.kt` `Watched.last`), so call data is held about twice.
- **Suspected:** a very large row (around 2 MB, the usual cursor window) would make
  `rows.readAll()` throw outside the per-row `try`, so the whole store would fail to open. Test a
  long transcript; split lines into rows if needed.
- Future photo, GIF and video portraits need decoding at display size, a bounded cache and player
  release on stop. Set that rule before feature B5.

## 8. R8 and resource shrinking

- **Code:** `app/build.gradle.kts` has no `buildTypes` block, signing setup or keep-rule file. By
  default a release build is not minified or shrunk. Only a debug APK exists in `build/outputs`.

Starting point:

```kotlin
buildTypes {
    release {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        // For local measurement only; use the real key for distribution.
        signingConfig = signingConfigs.getByName("debug")
    }
}
```

Check after enabling: enum names are the saved format (`PrivateParts.kt` and `PlainSettings.kt`,
`choice<E>()` and `.name`), so run a save, upgrade and load test between debug and minified builds.
Keep `mapping.txt`. The INTERNET permission check already covers every variant.

## 9. Size and the icon library (Measured)

`app/build/outputs/apk/debug/app-debug.apk`, built 2026-12-01 03:56:

| Item | Value |
|------|-------|
| APK file | 67,777,469 bytes (64.6 MiB) |
| 15 dex files, stored uncompressed | 67,137,892 bytes (99.1%) |
| Same dex, compressed here with zlib level 9 (not a store download figure) | 17,550,630 bytes |
| `resources.arsc` / native libraries | 500,564 / 35,592 bytes |
| Classes in dex | 30,107 |
| Of those, under `androidx.compose.material.icons` | 11,398 (38%) |
| Method bytecode, all / icon classes | 22.1 MB / 12.4 MB (56%) |
| Method bytecode, `dev.smartdialer` | 0.82 MB |
| `classes.dex` (holds all icon classes and 6,051 others) | 42,553,004 bytes; 9,080,400 compressed |
| Distinct extended-style icon imports in app source | 154 |

Method bytecode excludes strings, references and debug data, so the icons' exact share of file
size is not isolated. `material-icons-extended` 1.7.8 is exposed to every module
(`core/ui/build.gradle.kts`, `api(libs.compose.icons)`).

R8 should remove most unused icons; the release size is unknown until built. Copying the used
icons into `core:ui` as vector drawables or `ImageVector`s also shrinks debug builds and drops a
large dependency. Do R8 first, then decide using the measured difference.

## 10. Baseline profiles

- **Measured:** the debug APK has the `profileinstaller` 1.4.0 marker and no
  `assets/dexopt/baseline.prof`. That is normal for debug and says nothing about release.
- **Code:** there is no benchmark or baseline profile module and no app profile.

Add a `com.android.test` module using Macrobenchmark and the `androidx.baselineprofile` plugin
(check version compatibility with AGP 9.5.3). Journeys: cold start to ready content, home scroll,
keypad typing, search, call notes scroll, and the incoming-call screen in a cold process. Confirm
the release APK contains `assets/dexopt/baseline.prof`, and compare compilation modes `None` and
`Partial`.

## 11. What to measure

Rules: release-like build (minified, not debuggable, `<profileable android:shell="true">`),
physical device (the slowest supported one and the Fold), fixed refresh rate, unplugged-level
thermals, at least 10 iterations, report median and P95. Debug and emulator numbers are for
finding problems only. Add a test-only data seed (about 1,000 contacts, 5,000 calls, 100
transcripts); the current sample data cannot show scaling.

### Target budgets (proposed; none measured)

| Metric | Median | P95 or limit |
|--------|--------|--------------|
| Cold start to first frame (TTID) | ≤ 500 ms | ≤ 800 ms |
| Cold start to saved content (TTFD) | ≤ 800 ms | ≤ 1,200 ms |
| Frame CPU time at 120 Hz | ≤ 5 ms | `frameOverrunMs` P95 ≤ 0; P99 ≤ 8 ms; frozen frames 0 |
| Incoming call, `onCallAdded` to first call frame, warm | ≤ 200 ms | ≤ 350 ms |
| Same, cold process | ≤ 500 ms | ≤ 900 ms |
| Longest main-thread task during ring or typing | — | ≤ 8 ms |
| PSS, home after start (seeded) | ≤ 150 MB | — |
| PSS, cold incoming call | ≤ 100 MB | — |
| PSS growth after 20 loops through all pages | ≤ 10 MB | no retained activities |
| Frames in 10 s idle on a static screen | 0 | ≤ 12 (call timer) |
| Release download size | ≤ 8 MB | ≤ 10 MB |

Revise after the first baseline.

### Tools and commands

Instrumentation to add first: `ReportDrawnWhen { storage.ready }`; `androidx.tracing` sections
around `restoreSettings`, `readPrivate`, `finish` and each save; an async section from
`onCallAdded` to the first drawn frame of `CallActivity`; StrictMode in debug.

```powershell
# Build (release variant must exist)
.\tools\gradle.ps1 :app:assembleRelease

# Cold start, repeated. Quick check only; use StartupTimingMetric for the record.
adb shell am force-stop dev.smartdialer
adb shell am start -W -n dev.smartdialer/.MainActivity

# Frames: reset, perform the journey (or wait 10 s idle), read
adb shell dumpsys gfxinfo dev.smartdialer reset
adb shell dumpsys gfxinfo dev.smartdialer framestats

# Open a given page
adb shell am start -n dev.smartdialer/.MainActivity --es page Search

# Incoming call on a virtual phone
adb shell cmd role add-role-holder android.app.role.DIALER dev.smartdialer
adb shell am kill dev.smartdialer        # cold case; confirm with: adb shell pidof dev.smartdialer
adb shell perfetto -o /data/misc/perfetto-traces/call.pftrace -t 20s -a dev.smartdialer sched freq am wm gfx view binder_driver dalvik
.\tools\fake-call.ps1                    # run in a second terminal while tracing; add -End to stop

# Memory
adb shell dumpsys meminfo dev.smartdialer

# Size
apkanalyzer apk file-size <apk>
apkanalyzer apk download-size <apk>
apkanalyzer dex packages <apk>
```

On a physical phone, ring it from a second line instead of `fake-call.ps1`.

- **Macrobenchmark:** `StartupTimingMetric`, `FrameTimingMetric`, `TraceSectionMetric` (call and
  storage sections), `MemoryUsageMetric`.
- **Compose:** Layout Inspector recomposition counts; `runtime-tracing` for composable names in
  Perfetto; compiler reports through
  `composeCompiler { reportsDestination = …; metricsDestination = … }` in each Compose module.
- **Memory:** Android Studio heap dump; LeakCanary in debug is optional.

### First checks to run

1. Release size with and without shrinking (§8, §9).
2. Cold start and cold incoming call, baseline, with 10 and 5,000 stored rows (§4).
3. Recomposition counts while the keyboard opens (§2.1).
4. Main-thread slices while typing a call note (§3.1).
5. Idle frame counts on Appearance, Portrait editor (scrolled down), In call with a moving
   portrait, and each timer screen after pressing Home (§6).
