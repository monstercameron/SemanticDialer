# Translation and accessibility

Rules for any agent moving a screen to translatable text or checking it for accessibility. Findings
per file are in `docs/planning/i18n-audit.md` and `a11y-audit.md`. `ui:` means
`android/core/ui/src/main/kotlin/dev/smartdialer/ui/`.

## 1. Shared helpers

| Need | Use |
|---|---|
| "Today", "Yesterday", dates, clock times | `rememberCallTimeFormat()`: `day`, `time`, `dayAndTime` |
| Call and recording lengths | `rememberDurationFormat()`: `clock` (timer), `short`, `spoken` |
| Phone numbers | `rememberPhoneNumberFormat().display(number)` |
| Shared counts | `countText(CountOf.Calls, n)` |
| A name or other outside text inside a sentence | `isolate(name)` |
| Feature paused or not enabled | `CapabilityNotice(feature, state, onFix, ordinaryAction = ...)` |
| Feature name | `featureNameRes(id)` |
| Reduced motion | `rememberAnimationsRemoved()` and `spec.orSnap(removed)` |
| One screen-reader item per row | `Modifier.mergedRow(state, actions)`, `Modifier.coveredByRow()` |
| Announcing a change | `Modifier.announceChanges()` or `Announcement(message)` |

Formatters are in `ui:format/`, accessibility helpers in `ui:a11y/`, the notice in
`ui:components/Capability.kt`. Outside Compose use `callTimeFormat(context)`,
`durationFormat(context)`, `phoneNumberFormat(context)` and `countText(context, ...)`.

- `now` comes from `TimeSource`. Keep it in screen state and renew it when the page is resumed and
  after midnight, or "Today" goes stale.
- Formatted text is for display only. Never dial, store, compare, copy or export it. A phone number
  carries invisible direction marks.
- Do not use `clock()` from `ui:data/Calls.kt` or `"%d".format(...)` in new work.

## 2. Moving a screen's text into resources

1. Put text in the module that shows it: `src/main/res/values/strings.xml`. Add
   `resourcePrefix = "<module>_"` to its `android { }` block. Modules are
   `everyday_`, `calls_`, `records_`, `portraits_`, `sound_`, `places_`, `settings_`; `core:ui` is
   `ui_`. Resource names are shared by the whole app, and a clash silently replaces text.
2. Name by place and purpose, not by wording: `<module>_<page>_<element>`, such as
   `records_notes_add_point`. End screen-reader-only text with `_description`, action labels with
   `_action`. Text used by two pages of a module drops the page. Reuse a `ui_` string only when the
   meaning is the same, not just the English words. Import another module's resources as
   `import dev.smartdialer.ui.R as UiR`.
3. Search for **every** literal, including positional arguments (`LinkRow(..., "Spam and blocking")`),
   which the audit did not count. Content descriptions, state descriptions, click labels, toasts,
   dialogs, notifications and copied or exported text all count.
4. In composables use `stringResource` and `pluralStringResource`. Elsewhere use `context.getString`.
5. A `ViewModel`, repository or model holds data, enums and resource ids, never resolved strings, so
   that a change of language takes effect.
6. Enum labels become `@param:StringRes val label: Int`. This includes `Page` titles. Components
   that take a `String` keep taking one; resolve it at the call.

### No concatenation

- Never join translated words with `+`, templates, or by choosing a fragment with `if`. Write one
  resource with numbered placeholders: `"%1$s · %2$s"`, `"Guess: %1$s"`.
- When a branch changes a sentence, write one whole resource per branch.
- Do not split a sentence across resources, or lowercase, uppercase or trim a translated word.
- Add a comment above each resource with placeholders saying what they are, with an example.
- Prefer forms that need no grammatical agreement with an inserted name ("Paused: %1$s").
- Write `’` for apostrophes, `%%` for a percent sign. Mark names that must not be translated
  `translatable="false"`.

### Plurals

- Every count next to a word uses `<plurals>`, including "all done" style cases: choose the zero
  text with `if (n == 0)`, then plurals for the rest (English has no `zero` form).
- Always give `one` and `other`, put the number in **both** (some languages use `one` for 21), and
  pass the count twice: `pluralStringResource(id, n, n)`.
- A sentence with two counts uses one plural for each, placed into a third resource.
- Units and numbers come from the locale (`android.icu.text.MeasureFormat`, `NumberFormat`), not
  from `"$radius m"`.

### No display text in logic

- Never compare, parse, search for, or key storage on text a user sees (`name == "Likely spam"`,
  `note == "Recorded"`, `who.endsWith("set by you")`, regex over a consent sentence). Add an enum, a
  flag or an id to the data, and word it in the UI.
- People are identified by id, never by display name.
- Do not move text that is currently used as logic until the logic uses a typed value.

### Languages and checks

The app has English and Spanish (`values-es`, neutral Spanish). `checkTranslations`, which every
`check`, `assemble` and `bundle` runs, fails on:

- a translatable string, plural or list without Spanish, or Spanish without English;
- different placeholders, an empty Spanish text, a plural without `one` and `other`, or a list of
  another length;
- a literal written straight into a call or property that shows text (`Text("...")`,
  `contentDescription = "..."`, notification and toast setters) or into a layout or manifest.

The code part is a search, not a compiler: text that reaches a screen through a variable is not
seen, so section 4 still applies. A line, or the line above, containing `i18n-ok` says that its
text is deliberately untranslated; give the reason. The rules are in
`android/gradle/translation-rules.gradle.kts`.

### Region rules

`core:domain`'s region table (generated from `mockup/src/regions.js`) keeps the sourced English.
Screens show `core:ui`'s `strings_regions.xml` through `ui:format/RegionText.kt`. These are legal
summaries: a translation must never say less or allow more than the English, and the page says it
is a translation. Each Spanish summary has its English in a comment above it; `RegionTextTest`
fails when the table, the English resource or that comment differ, so a changed summary is
translated again. The Spanish has not been reviewed by a lawyer. A new language needs the same
review.

### What stays in Kotlin or in English

- Invented sample data (names, notes, transcripts, place names) and animation labels.
- **Known limit: what is spoken into a call is English**, in an English voice: the recording notice,
  the assistant's opening, prompts and replies, and the audio test's sentence. The app shows these
  words exactly as spoken. Translating them would need a voice for the language and a decision on
  what the notice must say there; consent behaviour does not depend on the app's language.
- Third-party notices: the license texts, `assets/notices/about.txt` and the models' license and
  credit lines.
- Names of models and voices, and the technical codes in the copied call audio report.
- Words the user typed or imported, and text that Android or another app supplies.

### Right to left

- `start` and `end`, never `left` and `right`. Directional icons use `Icons.AutoMirrored`
  (`ChevronRight`, `ArrowBack`, `Backspace`).
- Custom drawing and drag gestures read `LocalLayoutDirection`.
- Phone numbers and timers stay left to right: use the formatters.

## 3. Accessibility checklist

Each screen passes all of these. Say which were checked only by reading the code.

**Size and text**

- [ ] Everything pressable is at least 48 x 48 dp.
- [ ] Containers of text use `heightIn(min = ...)`, never a fixed `height`.
- [ ] At 200% font scale and on a narrow window nothing is cut off or overlaps, and the page
      scrolls to everything.
- [ ] No `maxLines = 1` on instructions, warnings, reasons or button labels. Check long translations.

**Screen readers**

- [ ] Icon-only controls have a translated `contentDescription`; decorative icons have `null`.
- [ ] Every clickable has a role, and an `onClickLabel` when "double tap to activate" is unclear.
- [ ] Toggles and choices expose their state (`toggleable`, `selectable`).
- [ ] Section titles and the page title are headings.
- [ ] A row is one item (section 1). State shown by color, icon or position is also in words.
- [ ] Every swipe, drag or long press has a custom action or button that does the same.
- [ ] Lengths spoken alone use `spoken`, not the timer. A `contentDescription` on a merged row
      replaces all its text, so it must then say everything.
- [ ] Changes the user did not cause (recording started or stopped, consent, an error, a paused
      feature) are announced politely. Timers and progress are never live regions.
- [ ] Reading and focus order match the visual order; dialogs and sheets can be left.

**Color and motion**

- [ ] Colors come from the theme; fixed overlay colors on photos are commented.
- [ ] Contrast is at least 4.5:1 for text and 3:1 for large text and control outlines, in light and
      dark.
- [ ] With "remove animations" on, shape and position animations snap and looping artwork holds
      still. Compose's `animate*AsState` already scales with the system setting; the helper is
      required for hand-run frame loops and `delay` sequences, and makes the intent explicit.

## 4. Finishing a screen

- Search the changed files for `"` and justify each literal left.
- Run `tools\gradle.ps1 assembleDebug testDebugUnitTest checkModuleDependencies ktlintCheck --offline`.
- With a device: try TalkBack, 200% font and a right-to-left language. Without one, say it was not
  done.

## 5. Call pages

- Changes are said by `CallAnnouncements` (state and name of the front call, recording, real-time
  text). It is composed once for all pages of a real call. Do not add live regions to cards that move
  between pages, and never to a timer.
- Each side of a call page is a traversal group, so a screen reader reads the caller through before
  the controls.
- Text on a picture sits on a ground of `PICTURE_SCRIM_ALPHA`, which keeps it readable on white.
- `ContrastTest` checks every generated color scheme. `MotionUseTest` fails when a shape, size or
  position animation lacks `orSnap`. `CallAccessibilityTest` (device) checks targets, contrast,
  announcements, large text and the text page.

## 6. TTY and real-time text

References are to the Android SDK, platform 37.1.

**TTY.** An ordinary default phone app can only report support and open the system's settings.

| Need | API | What the app does |
|---|---|---|
| Is TTY supported | `TelecomManager.isTtySupported()` (API 28, `READ_PHONE_STATE`) | Shown on Settings |
| Current mode | `TelephonyManager.getCurrentTtyMode()` (API 37) needs `READ_PRIVILEGED_PHONE_STATE`, which only system apps get; `TelecomManager` has no public equivalent | Says that Android does not give it |
| Change the mode | No public API | Opens `TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS`, else `ACTION_SHOW_CALL_SETTINGS` |

**Real-time text** uses the public in-call API (API 26 and later): `Call.sendRttRequest`,
`respondToRttRequest`, `stopRtt`, `getRttCall`, `Call.RttCall.read` and `write`, and
`Call.Callback.onRttRequest`, `onRttStatusChanged` and `onRttInitiationFailure`.

- It is offered only on an active call whose account has `PhoneAccount.CAPABILITY_RTT` and whose
  `Call.Details` has `CAPABILITY_REMOTE_PARTY_SUPPORTS_RTT` (API 33). With the first and not the
  second the call page says so.
- Turning it off is offered only with `PhoneAccount.CAPABILITY_CHANGE_RTT_CALL_TO_AUDIO_CALL`
  (API 37). Otherwise the page says it stays on until the call ends.
- One thread per channel reads and one writes. Characters follow ITU-T T.140: backspace erases, a
  newline ends a line. The text is kept in memory for the call only; it is not saved or logged.
- Not built: starting an outgoing call with text (`EXTRA_START_CALL_WITH_RTT`; switch text on after
  the call connects), choosing the audio mode (`RttCall.setRttMode`), and RTT while the assistant
  has the call.

### Needs a carrier or a real device

None of this has run against a real channel. The virtual phone offers no real-time text.

- Whether each SIM and carrier sets the two capability flags, and on which of Wi-Fi, 4G and 5G.
- That Android hands the `RttCall` to this app as the default phone app, including after the call
  service is bound again in the middle of a call.
- A request in each direction, accepted, declined and unanswered; text both ways, with corrections
  and emoji, against another maker's phone; ending the call with text on; a held second call.
- `getPhoneAccount` giving the SIM accounts to the default phone app without further permission.
- TTY: the support report, and which system screen opens on each target phone. A TTY device on a
  headset socket.
- Never test with an emergency number.
- TalkBack: reading order, the announcements over a ringing sound and on the lock screen, how the
  keyboard behaves on the text page; 200% font on each target phone; wallpaper colors' contrast.

## 7. Still open

- With a device: choose a pseudolocale (the debug build enables them) to test expansion and
  mirroring.
