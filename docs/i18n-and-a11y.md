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

### What stays in Kotlin

Invented sample data, review tools and animation labels. `RegionTable` summaries are legal content:
translating them needs review per language, so do not translate them as ordinary strings.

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

## 5. Still open (integrator)

- The app manifest does not set `android:supportsRtl="true"`, so layouts do not mirror yet.
- To test text expansion and mirroring, set `isPseudoLocalesEnabled = true` on the app's debug build
  type and choose a pseudolocale on the device.
- `ui:components/MediaMotion.kt` has its own copy of the reduced-motion check; replace it with
  `rememberAnimationsRemoved()`.
