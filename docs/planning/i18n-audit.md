# Translation readiness audit: Smart Dialer (Android)

Date: 2026-12-01. Source: `android/` working tree. All counts come from pattern searches over `android/*/src/main/**/*.kt` and `res/values/strings.xml`. No code was changed.

## 1. Method and limits

- **Files:** 86 Kotlin files (app, core/*, feature/*). Four are flagged in section 8 as sample, reference or review-harness files and are excluded from the module totals.
- **UI literals:** a string literal passed to `Text`, `contentDescription`, `stateDescription`, `title`, `label`, `text`, `placeholder`, `supportingText`, `headline`, `message`, `hint`, `subtitle`, or `Toast.makeText`. Excluded: lowercase animation tags (for example `label = "key corner"`) and storage keys passed to `text("sound.tone", ...)`.
- **Enum and data labels:** a constructor or enum entry at the start of a line whose first string argument has letters, for example `Page.Home("Home", Area.Everyday)`. Storage keys in `PlainSettings.kt` (2 lines) are excluded.
- **Not counted:** string literals passed positionally, for example `Control(icon, "Keypad")` or `LinkRow(navigator, Page.Blocking, "Spam and blocking", ...)`. The UI-literal count is therefore a lower bound.
- **Resources:** `res/values/strings.xml` has 2 entries (`app_name`, `preview_no_calls`). There is no `values-*` folder, so the app has no translations yet. No Compose code calls `stringResource` or `pluralStringResource`. Resource lookups appear in `MainActivity.kt` (`R.string.preview_no_calls`) and `core/storage/.../Android.kt`.

## 2. Sample data versus real interface text

**Invented sample data** (shipped strings, but not interface chrome):

- `core/ui/.../ui/data/Contacts.kt`: 18 entries with invented people, numbers and call and voicemail text (for example `Contact("Ada Okafor", "(415) 555-0112", true)` and `RecentCall(... "Likely spam" ...)`).
- `core/ui/.../ui/data/Calls.kt`: 29 lines of sample transcripts and summaries (quoted text with spaces, excluding one code comment).
- Single sample values: `Places.kt:59` ("Seattle trip"), `AppState.kt:39` ("Ada Okafor"), `Settings.kt:144` ("Ada Okafor", "Hana Sato"), `History.kt:99` (sample "Earlier" row with "Missed · Nov 24"), `Messages.kt:62, 68` ("Clinic Front Desk").
- Demo call-state timers in `InCallPages.kt:153, 269, 395, 396, 418` and `LiveTranscriptPage.kt:104` ("02:41 · SIM 1", "Recording · 03:20").

**Review harness** (in `src/main`, so it ships unless excluded): `app/.../ReviewTools.kt:46` ("Sample data") and `:76` ("All pages").

**Reference content** (real product text, not sample): `core/ui/.../ui/data/RegionTable.kt` has 63 entries with region names, consent summaries, source URLs and English dates ("October 2025", "page read December 2026"). These need legal-content review per language, not only translation.

**Real interface text:** everything else counted in sections 8 and 9.

## 3. Strings built by concatenation or template (25 sites, 26 lines)

Each site joins translatable words with variables, a ternary, or a second literal. Word order changes by language, so these need placeholder-based resources.

1. `app/.../phone/CallActivity.kt:109` `if (others == 1) "1 other call" else "$others other calls"` (also a plural site)
2. `feature/calls/.../AfterCallPage.kt:98` `"$name · ${clock(record.seconds)}"`
3. `AfterCallPage.kt:215` `"Next steps · ${if (left > 0) "$left to do" else "all done"}"` (plural)
4. `feature/everyday/.../Contact.kt:62` `"Guess: " + (Regions.byCode(guess)?.name ?: "unknown")`
5. `History.kt:84` `"Message · ${message.length}"` and `"Message · ${message.time}"`
6. `History.kt:110` `"${type.name} · $time" + if (count > 1) " · $count calls" else ""` (plural)
7. `Home.kt:128` `"${call.name} (${call.count})"`
8. `Search.kt:82` `if (found.size == 1) "1 contact" else "${found.size} contacts"` (plural)
9. `feature/places/.../PlaceEditor.kt:126, 131` `"$radius metres"`, `"$radius m"`
10. `PlacesList.kt:88` sentence split across `+`: `"Your location is also used for recording rules, even with tagging off. " +`
11. `feature/portraits/.../PortraitGallery.kt:80` `"$withPicture of ${contacts.size} people have a picture. Everyone else gets typography."` (plural)
12. `feature/records/.../CallNotes.kt:338` `"$inTranscript in the transcript · ${call.matchesInNotes(find)} in notes"`
13. `CallNotesModel.kt:131` `Regions.name(guess) + if (guess != null) " (guess from number)" else ""`
14. `CallNotesModel.kt:150, 153, 155` copy and export text: `"## Next steps\n" + ...`, `"## Timed notes\n" + ...`, `"## Transcript\n" + ...`
15. `CallNotesSections.kt:242` `SectionTitle("Next steps · " + if (left > 0) "$left to do" else "all done")` (plural)
16. `Messages.kt:68` `"${message.time}, 3:05 PM"`
17. `feature/settings/.../AssistantPages.kt:306` `Text("$title text")`
18. `AssistantPages.kt:334` `if (active) "Stop · ${clock(seconds)}" else label`
19. `AssistantPages.kt:363` `"${state.recordSelected.size} chosen"` (plural)
20. `feature/settings/.../SetupPages.kt:110` `"Unknown callers: " + when (state.unknownCallers) { ... }`
21. `SetupPages.kt:135` `"${state.ruleCount} rules"` (plural)
22. `feature/sound/.../Editor.kt:175` `"${source.name} copy"`
23. `Editor.kt:430` `"Step ${index + 1}, strength $level of 3" + if (now) ", playing" else ""`

**Sentence branches** (whole English sentences chosen by a ternary or `when`; 11 lines): `ScreeningPage.kt:69, 84, 192, 232`; `ConsentCard.kt:43`; `InCallPages.kt:405, 411`; `IncomingPages.kt:323`; `LiveTranscriptPage.kt:104`; `DataPages.kt:106`; `Contact.kt:115`. These need whole-sentence resources, not fragments.

## 4. Places needing plurals (8 sites)

No plural resources exist (`pluralStringResource` count: 0). Each site below hard-codes "1 noun" versus "N nouns" with an `if` or a fixed plural noun:

- `CallActivity.kt:109` ("1 other call" / "N other calls")
- `Search.kt:82` ("1 contact" / "N contacts")
- `History.kt:110` (" · N calls")
- `AfterCallPage.kt:215` and `CallNotesSections.kt:242` ("N to do" / "all done")
- `PortraitGallery.kt:80` ("N people have a picture")
- `AssistantPages.kt:363` ("N chosen")
- `SetupPages.kt:135` ("N rules")

`Home.kt:128` shows a count in parentheses with no noun, so it is not a plural problem.

## 5. Hardcoded date, time, number and phone formats (15 sites, plus 63 reference dates)

- **Time formatting:** `Calls.kt:61` `"%d:%02d".format(...)` (`clock()`, used for call timers); `History.kt:58` `"%d min %02d s".format(...)`.
- **Hardcoded clock text:** `Settings.kt:18, 19` ("10 PM to 7 AM", "9 AM to 5 PM"); `Messages.kt:68` ("3:05 PM"); demo timers listed in section 2.
- **Dates:** no `DateFormat`, `DateTimeFormatter` or `java.time` use was found. Dates are literal text: `History.kt:99` ("Nov 24") and 63 `RegionTable.kt` entries ("October 2025"). Group labels "Today", "Yesterday", "Older" and "Earlier" are literals in `Contacts.kt` and `History.kt`.
- **Numbers and units:** no `NumberFormat` use was found. `CallNotesModel.kt:44` builds the speed label with `toString()` plus "×" and a literal "1.5". `PlaceEditor.kt:126, 131` hardcode the units "metres" and "m".
- **Phone numbers:** no `PhoneNumberUtils` or libphonenumber use was found. Numbers are shown as stored. `Matching.kt:37` (`removePrefix("+").removePrefix("1")`) and `Places.kt:47` (`digits.length == 11 && startsWith("1")`) hardcode North American (+1) numbering.

## 6. Layout that assumes left to right

- **Non-mirrored directional icons (5 sites):** `Icons.Rounded.ChevronRight` at `InCallPages.kt:220`, `Contact.kt:64`, `History.kt:175`, `Search.kt:105` and `feature/settings/.../Common.kt:101`. Use `Icons.AutoMirrored.Rounded.ChevronRight`.
- **Already mirrored:** `ArrowBack` (`Bars.kt:65`, `Search.kt:75`, `LiveTranscriptPage.kt:87`) and `Backspace` (`Keypad.kt:192`) use `Icons.AutoMirrored`.
- **Review:** `CallNotes.kt:278, 281` use `Replay10` and `Forward10`. Check whether seek direction should flip in RTL.
- **Physical paddings:** none found (`padding(left=` and `padding(right=` count: 0). `start`/`end` padding and `Alignment.CenterStart/End` are direction-aware in Compose.
- **Explicit RTL handling already present:** `AppShell.kt:124`, `Media.kt:160`, `IncomingPages.kt:339`, `sound/Common.kt:179`, `Editor.kt:335-345`.
- **Review:** `core/ui/.../PortraitArt.kt:276` rotates vertical name text by -90 degrees. Check it for RTL scripts.

## 7. User-visible text used as program logic (14 sites)

- `core/ui/.../components/Media.kt:263`: `val spam = name == "Likely spam"`. This drives spam colours in `Avatar`.
- `feature/everyday/.../EverydayStore.kt:71`: `if (name != SpamName) ...`, where `SpamName = "Likely spam"` (line 19).
- `feature/everyday/.../History.kt:63, 65`: `call.note == "Recorded"`. `History.kt:114`: `note == "Left a message"`. The note is displayed text.
- `feature/records/.../Messages.kt:62`: `"Clinic Front Desk" -> 1`, and `:68`: `message.name == "Clinic Front Desk"`. Behaviour is keyed to a display name.
- `feature/places/.../RecordingRules.kt:129, 143`: `side.who == "You"`. `:144`: `side.who.endsWith("set by you")`. These compare labels created at `Places.kt:85-86` ("Them, set by you").
- `feature/records/.../CallNotesModel.kt:123`: a regex `^(.*) at (\d+:\d{2})$` parses consent text written by `CallSession.kt:155` as `"$outcome at ${clock(...)}"`. Translating that text breaks the parse.
- `core/ui/.../data/Settings.kt:49`: `subject.removePrefix("calls from ")` strips English wording from a generated phrase.
- `core/ui/.../data/Portraits.kt:45`: `hash("$name color")` seeds artwork from an English suffix. Low risk.
- `feature/calls/.../CallSession.kt:86`: `startsWith("$name|")` builds a key from a contact name. Low risk.

## 8. Per-file counts (all 86 Kotlin files)

Columns: module, file, UI literals (section 1 pattern), enum and data labels, flag, and up to three examples with line numbers. Line numbers are relative to each file. Flagged files are excluded from the module totals in section 9.

| Module | File | UI literals | Enum/data labels | Flag | Examples |
|---|---|---|---|---|---|
| app | `AppShell.kt` | 0 | 0 | - | - |
| app | `MainActivity.kt` | 0 | 0 | - | - |
| app | `NavigationChrome.kt` | 0 | 0 | - | - |
| app | `PageHost.kt` | 0 | 0 | - | - |
| app | `ReviewTools.kt` | 2 | 0 | review harness | `L46: text = "Sample data",`; `L76: Text("All pages", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colo` |
| app | `ShellLayout.kt` | 0 | 0 | - | - |
| app | `CallActivity.kt` | 0 | 0 | - | - |
| app | `DialerInCallService.kt` | 0 | 0 | - | - |
| app | `LiveCalls.kt` | 0 | 0 | - | - |
| core/designsystem | `GeneratedColors.kt` | 0 | 0 | - | - |
| core/designsystem | `Schemes.kt` | 0 | 0 | - | - |
| core/designsystem | `Theme.kt` | 0 | 0 | - | - |
| core/designsystem | `ThemeSettings.kt` | 0 | 10 | - | `L11: Blue("Blue", 0xFF4285F4),`; `L12: Green("Green", 0xFF34A853),`; `L13: Violet("Violet", 0xFF8E5BD9),` |
| core/storage | `Android.kt` | 0 | 0 | - | - |
| core/storage | `AppStorage.kt` | 0 | 0 | - | - |
| core/storage | `Keeper.kt` | 0 | 0 | - | - |
| core/storage | `PlainSettings.kt` | 0 | 0 | - | - |
| core/storage | `PrivateParts.kt` | 0 | 0 | - | - |
| core/storage | `Vault.kt` | 0 | 0 | - | - |
| core/ui | `Bars.kt` | 2 | 0 | - | `L65: Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")`; `L135: Icon(Icons.Rounded.Close, contentDescription = "Clear")` |
| core/ui | `Controls.kt` | 0 | 0 | - | - |
| core/ui | `ControlsWindow.kt` | 0 | 0 | - | - |
| core/ui | `Lists.kt` | 0 | 0 | - | - |
| core/ui | `ListsBackdrop.kt` | 0 | 0 | - | - |
| core/ui | `Media.kt` | 1 | 0 | - | `L138: contentDescription = "Position in the recording"` |
| core/ui | `MediaMotion.kt` | 0 | 0 | - | - |
| core/ui | `PortraitArt.kt` | 0 | 0 | - | - |
| core/ui | `AppState.kt` | 0 | 0 | - | - |
| core/ui | `Calls.kt` | 0 | 0 | sample | - |
| core/ui | `Contacts.kt` | 0 | 18 | sample | `L27: Contact("Ada Okafor", "(415) 555-0112", true),`; `L28: Contact("Ben Alvarez", "(415) 555-0134", true),`; `L29: Contact("Clinic Front Desk", "(628) 555-0150", false),` |
| core/ui | `People.kt` | 0 | 0 | - | - |
| core/ui | `Places.kt` | 0 | 9 | - | `L18: Quiet("Record without a notice"),`; `L19: Announce("Give a notice, then record"),`; `L20: Off("Do not record"),` |
| core/ui | `Portraits.kt` | 0 | 5 | - | `L10: Dusk("Dusk", listOf(0xFF1E4F8F, 0xFF6C2E7D, 0xFFD0705A)),`; `L11: Lagoon("Lagoon", listOf(0xFF12343B, 0xFF2D6A62, 0xFF0D1D21)),`; `L12: Plum("Plum", listOf(0xFF7B1E3A, 0xFF2B1055)),` |
| core/ui | `RegionTable.kt` | 0 | 63 | reference | `L7: Region("US-AL", "Alabama", ConsentRule.One, "The guide says one participant’s consent is `; `L8: Region("US-AK", "Alaska", ConsentRule.One, "The guide says one participant’s consent is e`; `L9: Region("US-AZ", "Arizona", ConsentRule.One, "The guide says one participant’s consent is ` |
| core/ui | `Settings.kt` | 0 | 17 | - | `L10: Prefix("Number starts with"),`; `L11: Country("Country"),`; `L12: NotInContacts("Not in contacts"),` |
| core/ui | `Sound.kt` | 0 | 0 | - | - |
| core/ui | `Layout.kt` | 0 | 0 | - | - |
| core/ui | `Navigator.kt` | 0 | 0 | - | - |
| core/ui | `Page.kt` | 0 | 38 | - | `L8: Home("Home", Area.Everyday),`; `L9: Keypad("Keypad", Area.Everyday),`; `L10: Search("Search", Area.Everyday),` |
| feature/calls | `AfterCallPage.kt` | 8 | 0 | - | `L123: SegmentedGroup(title = "Your notes") {`; `L135: SegmentedGroup(title = "What was said") {`; `L139: SegmentedGroup(title = "Your notes") {` |
| feature/calls | `CallLayout.kt` | 0 | 0 | - | - |
| feature/calls | `CallSession.kt` | 0 | 3 | - | - |
| feature/calls | `CallsPages.kt` | 0 | 0 | - | - |
| feature/calls | `ConsentCard.kt` | 1 | 0 | - | `L117: IconButton(onClick) { Icon(Icons.Rounded.Info, contentDescription = "Why? Open recording ` |
| feature/calls | `InCallPages.kt` | 2 | 2 | - | `L343: Modifier.fillMaxWidth().semantics { contentDescription = "Call note" },`; `L344: placeholder = { Text("Type a note about this call") },` |
| feature/calls | `IncomingPages.kt` | 2 | 4 | - | `L440: contentDescription = "Swipe right to answer, left to decline"`; `L442: onClick(label = "Answer") { answer(); true }`; `L407: SwipeHint("Decline", Icons.Rounded.CallEnd, colors.error, iconFirst = true)` |
| feature/calls | `LiveTranscriptPage.kt` | 5 | 1 | - | `L88: Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to call")`; `L125: ) { Icon(Icons.Rounded.CallEnd, contentDescription = "End call") }`; `L171: Modifier.weight(1f).semantics { contentDescription = "Type to speak" },` |
| feature/calls | `ScreeningPage.kt` | 1 | 3 | - | `L194: AssistChip(onClick = { navigator.open(Page.Blocking) }, label = { Text("Report spam") })`; `L166: Listening("Listening")`; `L179: Banner("${recording.decision.why}. $outcome", Icons.Rounded.MicOff, kind = BannerKind.War` |
| feature/everyday | `Common.kt` | 2 | 0 | - | `L141: Icon(Icons.Rounded.LocationOn, contentDescription = "Place", Modifier.size(12.dp))`; `L253: confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },` |
| feature/everyday | `Contact.kt` | 10 | 0 | - | `L75: Icon(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, contentDescription = `; `L79: IconButton(onClick = notYet) { Icon(Icons.Rounded.Edit, contentDescription = "Edit") }`; `L112: SegmentedGroup(title = "For this contact") {` |
| feature/everyday | `Contacts.kt` | 5 | 0 | - | `L29: title = "Contacts",`; `L35: Icon(Icons.Rounded.PhotoLibrary, contentDescription = "Portraits")`; `L38: Icon(Icons.Rounded.Search, contentDescription = "Search")` |
| feature/everyday | `EverydayPages.kt` | 0 | 0 | - | - |
| feature/everyday | `EverydayStore.kt` | 0 | 0 | - | - |
| feature/everyday | `History.kt` | 5 | 2 | - | `L128: title = "Call history",`; `L133: IconButton(onClick = notYet) { Icon(Icons.Rounded.MoreVert, contentDescription = "More") `; `L199: title = { Text("Delete history?") },` |
| feature/everyday | `Home.kt` | 3 | 1 | - | `L158: Icon(Icons.Rounded.Menu, contentDescription = "Contacts and settings")`; `L175: Icon(Icons.Rounded.Settings, contentDescription = "Settings")`; `L212: Icon(Icons.Rounded.Close, contentDescription = "Dismiss until the next restart")` |
| feature/everyday | `Keypad.kt` | 3 | 0 | - | `L109: text = "Call",`; `L167: title = "Add to contacts",`; `L192: Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Delete digit")` |
| feature/everyday | `Matching.kt` | 0 | 0 | - | - |
| feature/everyday | `Search.kt` | 3 | 0 | - | `L75: Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")`; `L94: if (found.isEmpty()) ListRow(title = "No contacts found", icon = Icons.Rounded.SearchOff)`; `L99: SegmentedGroup(title = "In notes and transcripts") {` |
| feature/places | `PlaceEditor.kt` | 6 | 5 | - | `L125: contentDescription = "Radius in metres"`; `L136: title = "Never record calls here",`; `L145: text = "Save place",` |
| feature/places | `PlacesList.kt` | 3 | 3 | - | `L50: title = "Tag calls with the place",`; `L66: SegmentedGroup(title = "Saved places") {`; `L80: text = "Add a place",` |
| feature/places | `PlacesPages.kt` | 0 | 0 | - | - |
| feature/places | `PlacesParts.kt` | 0 | 8 | - | `L38: Home("home", "Home", Icons.Outlined.Home),`; `L39: Work("work", "Work", Icons.Outlined.Work),`; `L40: Gym("gym", "Gym", Icons.Outlined.FitnessCenter),` |
| feature/places | `RecordingRules.kt` | 6 | 6 | - | `L87: SegmentedGroup(title = "What to do when") {`; `L93: SegmentedGroup(title = "The notice") {`; `L100: title = "Preview a phone that cannot speak it",` |
| feature/portraits | `Choices.kt` | 0 | 0 | - | - |
| feature/portraits | `PortraitEditor.kt` | 8 | 6 | - | `L123: text = "Choose photo, GIF or video",`; `L164: SegmentedGroup(Modifier.fillMaxWidth().padding(top = 20.dp), title = "When they call") {`; `L166: title = "Full screen while using the phone",` |
| feature/portraits | `PortraitGallery.kt` | 1 | 0 | - | `L66: title = "Portraits",` |
| feature/portraits | `PortraitsPages.kt` | 0 | 0 | - | - |
| feature/records | `CallNotes.kt` | 7 | 3 | - | `L105: if (ui.editing) Icon(Icons.Rounded.Check, contentDescription = "Finish editing")`; `L106: else Icon(Icons.Rounded.Edit, contentDescription = "Edit")`; `L116: ) { Icon(Icons.Rounded.IosShare, contentDescription = "Copy notes and transcript") }` |
| feature/records | `CallNotesModel.kt` | 0 | 0 | - | - |
| feature/records | `CallNotesSections.kt` | 10 | 7 | - | `L209: label = { Text("Add point") },`; `L278: Icon(Icons.Rounded.Close, contentDescription = "Remove step")`; `L293: Icon(Icons.Rounded.Event, contentDescription = "Add to calendar")` |
| feature/records | `Common.kt` | 2 | 0 | - | `L120: text = { Text("Messages") },`; `L125: text = { Text("Recordings") },` |
| feature/records | `Messages.kt` | 4 | 3 | - | `L91: Icon(Icons.Rounded.Settings, contentDescription = "Greetings")`; `L110: SegmentedGroup(title = "Carrier voicemail") {`; `L151: .semantics { contentDescription = "Unread" },` |
| feature/records | `Recordings.kt` | 1 | 1 | - | `L68: Icon(Icons.Rounded.Settings, contentDescription = "Recording settings")`; `L66: DialerTopBar("Recordings", large = true) {` |
| feature/records | `RecordsPages.kt` | 0 | 0 | - | - |
| feature/settings | `AppearancePage.kt` | 0 | 30 | - | `L72: SettingsScaffold("Appearance", navigator, modifier) {`; `L73: Labeled("Theme") {`; `L81: Labeled("Color source") {` |
| feature/settings | `AssistantPages.kt` | 9 | 14 | - | `L93: SegmentedGroup(title = "Assistant") {`; `L111: SegmentedGroup(title = "Transcripts") {`; `L141: OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), label = { Text("Opening` |
| feature/settings | `BlockingPages.kt` | 2 | 9 | - | `L79: SegmentedGroup(title = "Rules, checked top to bottom") {`; `L83: SegmentedGroup(title = "Blocked numbers") {`; `L73: SettingsScaffold("Spam and blocking", navigator, modifier) {` |
| feature/settings | `Common.kt` | 0 | 0 | - | - |
| feature/settings | `DataPages.kt` | 5 | 8 | - | `L52: SegmentedGroup(title = "Speech and summaries") {`; `L65: SegmentedGroup(title = "Number lists") {`; `L81: SegmentedGroup(title = "Backup") {` |
| feature/settings | `SettingsPages.kt` | 0 | 0 | - | - |
| feature/settings | `SettingsState.kt` | 0 | 0 | - | - |
| feature/settings | `SetupPages.kt` | 7 | 7 | - | `L46: Icon(Icons.Rounded.CheckCircle, contentDescription = "Ready", tint = MaterialTheme.colorSc`; `L54: SegmentedGroup(title = "Needed to make calls") {`; `L59: SegmentedGroup(title = "Needed for the assistant") {` |
| feature/sound | `Common.kt` | 0 | 0 | - | - |
| feature/sound | `Editor.kt` | 7 | 5 | - | `L225: label = { Text("Melody name") },`; `L267: text = "Follow ringtone",`; `L275: text = "Clear",` |
| feature/sound | `Pickers.kt` | 7 | 1 | - | `L41: PickRow(selected = own == null, title = "Same as everyone", onPick = { state.pickTone(null`; `L44: SegmentedGroup(groupSpacing, title = "Your sounds") {`; `L52: SegmentedGroup(groupSpacing, title = "Built in") {` |
| feature/sound | `SoundPages.kt` | 4 | 5 | - | `L86: SegmentedGroup(groupSpacing, title = "For everyone") {`; `L168: SegmentedGroup(groupSpacing, title = "When they call") {`; `L171: title = "Same as everyone",` |

## 9. Module totals (final table)

Counts exclude flagged files (sample, reference, review harness) and storage keys. "Composed", "Plurals", "Formats", "Non-mirrored icons" and "Text as logic" count sites from sections 3 to 7.

| Module | Files | UI literals | Enum/data labels | Composed | Plurals | Formats | Non-mirrored icons | Text as logic |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| app | 8 | 0 | 0 | 1 | 1 | 0 | 0 | 0 |
| core/designsystem | 4 | 0 | 10 | 0 | 0 | 0 | 0 | 0 |
| core/storage | 6 | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| core/ui | 17 | 3 | 68 | 0 | 0 | 3 | 0 | 3 |
| feature/calls | 9 | 21 | 13 | 2 | 1 | 6 | 1 | 1 |
| feature/everyday | 10 | 31 | 3 | 5 | 2 | 2 | 3 | 4 |
| feature/places | 5 | 13 | 22 | 2 | 0 | 2 | 0 | 3 |
| feature/portraits | 4 | 9 | 6 | 1 | 1 | 0 | 0 | 0 |
| feature/records | 7 | 24 | 14 | 7 | 1 | 2 | 0 | 3 |
| feature/settings | 8 | 23 | 68 | 5 | 2 | 0 | 1 | 0 |
| feature/sound | 4 | 18 | 11 | 2 | 0 | 0 | 0 | 0 |
| **Total** | **82** | **142** | **215** | **25** | **8** | **15** | **5** | **14** |

Notes:

- `core/ui` enum and data labels are 38 `Page` titles (`nav/Page.kt`), 17 `Settings.kt` labels, 8 `Places.kt` labels and 5 `Portraits.kt` labels.
- `feature/settings` labels include 30 from `AppearancePage.kt`.
- `core/designsystem` labels are theme and colour names (`ThemeSettings.kt`).
- Formats in `core/ui` are `clock()` plus two hardcoded time ranges. `RegionTable.kt` dates are excluded.
- A zero means no pattern matched. It does not prove that a file contains no user-visible text, because positional string arguments are not counted (section 1).
