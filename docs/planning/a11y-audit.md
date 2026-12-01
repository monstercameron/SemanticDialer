# Accessibility audit (static), Android Compose app

Scope: `android/**/*.kt`, read by grep plus targeted reads of the files cited below. Static review only: nothing was run on a device, no TalkBack pass, no font-scale screenshots. Paths are relative to `android/`.

Ranked by severity (High, Medium, Low).

## Status, 2026-12-01 (finding C-034)

The findings below describe the code when the audit was made. Read again today:

| Finding | Now |
|---|---|
| 1, 2 keypad height | Closed: the cited clamp and fixed height are gone |
| 3 shape animations | Closed: each uses `orSnap`; `MotionUseTest` keeps it so |
| 4 banner text | Closed: two lines |
| 5 row role | Closed |
| 6 colors on pictures | Commented; call portrait and gallery grounds darkened and tested on white |
| 7 recording announced | Closed: said once on start and stop |

Found and closed with C-034: recording changes were silent where their card moved or was hidden;
a swap between two calls in the same state and a second call arriving were not said; the preview's
exit and "All pages" buttons were under 48dp; text under a covered or portrait ringing call lay
straight on the picture; call page columns had no reading order of their own.

Still not checked: anything with TalkBack on a device (see section 6 of
[i18n-and-a11y.md](../i18n-and-a11y.md)).

## High

1. **Keypad keys can be 36 dp tall, under the 48 dp target.** `feature/everyday/src/main/kotlin/dev/smartdialer/feature/everyday/Keypad.kt:74` clamps key height with `coerceIn(36.dp, 48.dp)`. Fix: change the lower bound to 48.dp, or drop the fixed height for `heightIn(min = 48.dp)`.
2. **Dial key height is fixed, so large font scale overflows it.** `Keypad.kt:225` uses `.height(height)` and the digit and letters at `Keypad.kt:239-256` use `titleLarge`/`labelSmall` (sp). Fix: use `heightIn(min = height)` so the key grows with text.

## Medium

3. **Shape-morph animations ignore the system remove-animations setting.** `Keypad.kt:214-218` uses `animateDpAsState` with `motionScheme` and no check. The same pattern is in `core/ui/.../components/Controls.kt:145-162`, `feature/calls/.../IncomingPages.kt:352-356`, `feature/places/.../PlaceEditor.kt:207-209`, `feature/portraits/.../Choices.kt:140-142`, `feature/portraits/.../PortraitGallery.kt:113-115`, `feature/sound/.../Editor.kt:400-404,454-456`, and `feature/records/.../CallNotesSections.kt:502-504`. The existing helper `rememberMediaAnimationsRemoved()` (`core/ui/.../components/MediaMotion.kt:21`) is used only in `Media.kt`. Fix: gate these specs on that helper, or set duration to 0 when it is true.
4. **Assistant banner text truncates at large font.** `feature/everyday/.../Home.kt:209` sets `maxLines = 1` with ellipsis on the only instruction, "Tap to fix." Fix: allow two lines, or drop the width-based wording at line 193.

## Low

5. **Clickable row has no role.** `feature/records/.../CallNotesSections.kt:567` uses `clickable(onClickLabel = "Play from $time", onClick = play)` with no `role`. Its sibling at line 403 sets `role = Role.Button`. Fix: add `role = Role.Button`.
6. **Hardcoded colors.** `feature/portraits/.../Choices.kt:106` uses `Color.White` on the selected swatch. `feature/portraits/.../PortraitGallery.kt:131,138,143` uses `Color.Black` and `Color.White` on the photo overlay. `feature/portraits/.../PortraitEditor.kt:283,292` uses `Color.White` and a `Color.Black` shadow. Fix: use `onPrimary` or a named overlay token from the scheme, or keep and comment as photo-overlay constants.
7. **Recording state change is not announced.** `feature/settings/.../AssistantPages.kt:164-185` and the `supporting` text at lines 228-284 update every second, and the file has no `liveRegion`. The per-second timer should stay silent, but the start and stop of recording should be announced. Fix: add `liveRegion = LiveRegionMode.Polite` to the state text, or announce start and stop only.

## Checked and compliant (no finding)

- Swipe-to-answer (`feature/calls/.../IncomingPages.kt:331-410`) has a `semantics` click action "Answer" and a custom action "Decline".
- Reorder drag handle (`feature/settings/.../BlockingPages.kt:170-198`) has "Move up" and "Move down" custom actions.
- Keypad long-press on 0 (`Keypad.kt:232-233`) has `onLongClickLabel`.
- Step grid drag (`feature/sound/.../Editor.kt:339-367`) is a drag-paint gesture. The per-cell `StepCell` (`Editor.kt:388-425`) cycles on key activation, so a non-drag path exists.
- Switch rows (`core/ui/.../Lists.kt:152-179`, `Controls.kt:169-175`) set `Role.Switch` and `toggleableState`.
- Icon-only buttons in the sampled files carry `contentDescription`. Icons inside labelled controls use `null`, which is appropriate.
- Headings: `semantics { heading() }` appears in many section titles and top bars.
- Live text: call notes, consent card, after-call and sound footnotes use `liveRegion`.
- Reduced motion: `Media.kt:76,203,318` checks the setting.

## Not verified

- Full sweep of the 51 Kotlin files. Grep covered the patterns above, and the reads cover the cited lines only.
- `feature/places/.../RecordingRules.kt:181` (24 dp box) and `feature/settings/.../AppearancePage.kt:183` (28 dp circle) were not confirmed as clickable, so they are not reported.
- Behavior at runtime: announcement order, focus order, and rendering at 200 percent font scale.
