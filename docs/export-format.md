# The export file, version 5

One file, encrypted under a passphrase, used to back the app up or to move it to another phone
(PLAN.md, DECISIONS.md). It is written and read by hand.

| Code | Where |
|---|---|
| Contract the screens use, encrypted stream, merge rules | `android/core/domain/src/main/kotlin/dev/smartdialer/domain/export/` |
| Content, export and import | `android/core/storage/src/main/kotlin/dev/smartdialer/storage/export/` |

## What the file carries

| Carried | Notes |
|---|---|
| Settings | Every group that was ever saved, greeting texts and the screening script included |
| Per-person choices | Note, SIM, region, sound, screening and speed dial keys |
| Portraits | With their photo, GIF or video |
| Ringtones and vibration melodies | The user's own; built-in ones are part of the app |
| Places | In the order they were added |
| Blocking rules and blocked numbers | |
| Call notes | Summaries, next steps, notes, highlights, tags |
| Consent records | Of every call whose notes, words, recordings or messages are carried |
| Recordings | Included unless the box is unticked |
| Transcripts | Included unless the box is unticked |
| Voice messages | Their audio follows the recordings box, their words the transcripts box. The message itself is always carried |
| Greeting recordings | Always: they are the user's own greeting, not a recording of a call |
| Call history | Android's call log without voicemail rows: number, how it was presented, kind, start and length. Since version 2. The SIM or calling account of each call since version 3 |
| Who people are | For each contact the file names, the name and numbers, to find the same person on another phone. No contact is created or changed from them. Since version 2 |

Not carried:

- Contacts. They stay in Android's own store.
- Of the call history: the carrier's verification result, and the names and places Android caches.
  A kind of call this app does not know is carried as an incoming call.
- Imported spam and caller-name lists. Import them again from their own files.
- Anything of the sample data. Only the real storage can make an export, and anything carrying a
  `sample:` id is left out when writing and refused when reading.
- Models, and the keys the phone uses for its own database.

Saved items that cannot be read are left out and counted, as are audio and pictures whose file is
gone or cannot be read. Every such file is read through before anything is written, so one that fails
is left out rather than ending the export. A recording or ringtone without its file is left out; so
is a portrait that shows the file. A message goes without its audio and a greeting without its
recording. Words of a call without a readable consent record are left out. A settings group that was
saved but cannot be read is written as the app is using it. While blocking rules, places, per-person
choices or recording choices are unreadable and not acknowledged, there is no export and no import.

An export with anything missing is not reported as a plain success. The app keeps the file, says
"Backup finished with items missing" in a dialog, and lists: files by what they were for, how many
were gone or unreadable, unreadable saved items, a call history that could not be read to its end
or contacts that could not be read, and people with choices who are no longer contacts. Version 4
stores this report in the authenticated end frame, after all media and history have been read.

The call history is read and written at most 500 calls at a time, newest first, after everything
else, so a long one is never all in memory. If reading stops part way, the calls already written
stay in the file and the history is reported as incomplete. Of entries with the same start and
number, one is written.

## Layout

All numbers are big-endian.

### Header, 116 bytes, not encrypted

| Offset | Bytes | Content |
|---|---|---|
| 0 | 8 | ASCII `SDEXPORT` |
| 8 | 2 | Format version: 5. Versions 1 through 4 are still read |
| 10 | 1 | Key derivation: 1 = PBKDF2 with HMAC-SHA-512 |
| 11 | 4 | PBKDF2 rounds. Written: 600,000. Accepted: 1,000 to 10,000,000 |
| 15 | 32 | Salt, random for each file |
| 47 | 1 | Cipher: 1 = AES-256-GCM in chunks |
| 48 | 4 | Chunk size in bytes. Written: 65,536. Accepted: 64 to 1,048,576 |
| 52 | 32 | Key check |
| 84 | 32 | SHA-256 of bytes 0 to 83 |

The checksum is not a protection against tampering. It tells an accidentally damaged header apart
from a wrong passphrase.

### Keys

1. The passphrase is put in Unicode form NFC and encoded as UTF-8.
2. `master` = PBKDF2-HMAC-SHA512(passphrase, salt, rounds), 64 bytes.
3. `parameters` = header bytes 0 to 51.
4. Stream key = HMAC-SHA256(`master`, ASCII `SDEXPORT stream` followed by `parameters`).
5. Key check = HMAC-SHA256(`master`, ASCII `SDEXPORT check` followed by `parameters`).

PBKDF2 is what Android offers through its own interfaces; Argon2 and scrypt would need a library.
It slows guessing but is not memory-hard, so a short passphrase can be guessed by someone who has
the file. The data layer only refuses an empty one. A forgotten passphrase cannot be recovered.

### Chunks

After the header come one or more chunks:

| Bytes | Content |
|---|---|
| 4 | Length of what follows. The top bit is set on the last chunk only |
| length | AES-256-GCM ciphertext, then its 16-byte tag |

- Every chunk but the last holds exactly the chunk size of plain bytes. The last holds from zero
  up to the chunk size.
- Nonce, 12 bytes: three zero bytes, the chunk's number from 0 as 8 bytes, then 1 for the last
  chunk or 0.
- No additional authenticated data. The key already depends on every header parameter.
- Nothing may follow the last chunk.

So a changed, dropped, repeated, reordered or borrowed chunk fails to open, and a shortened file
has no last chunk.

### Content

The plain bytes of all chunks, joined, are a series of frames:

| Bytes | Content |
|---|---|
| 1 | Type |
| 4 | Length. At most 65,536 for file data and 16 MiB otherwise |
| length | Body |

| Type | Frame | Body | How many |
|---|---|---|---|
| 1 | Manifest | fields `createdAt` [seconds, nanoseconds], `recordings`, `transcripts` (the two boxes), `fileBytes` (estimate, for progress) | One, first |
| 2 | File begins | fields `id`, `kind` | For each file |
| 3 | File data | raw bytes | Any number after type 2 |
| 4 | File ends | field `length` | One for each type 2 |
| 5 | Record | fields `type`, `data` | For each item |
| 6 | End | fields `files` (count), `records` (count for each type), `omissions` (since version 4) | One, last |

All files come before all records. `kind` is `Portrait`, `Ringtone`, `Greeting`, `Recording` or
`Message`. Where a record names a file, it holds the `id` of a file frame. Every file is named by
some record, with the matching kind. A recording, message or ringtone has a file of its own.
Every media file contains at least one byte.

The `omissions` map contains counts for `unreadable` items, `missingFiles`, `unreadableFiles` and
`peopleNotInContacts`. The `lostFiles` map breaks down the file counts by media kind.
`contactsUnread` and `callHistoryUnread` are boolean flags. The manifest records intentional
audio and transcript exclusions.

### Fields

Bodies other than file data are encoded like the database's items (`Codec.kt`): one version byte
(1), then a value. A value is a tag byte and its content:

| Tag | Value | Content |
|---|---|---|
| 0 | null | none |
| 1, 2 | false, true | none |
| 3 | integer | 8 bytes, signed |
| 4 | decimal | 8 bytes, IEEE 754 |
| 5 | text | 4-byte length, UTF-8 |
| 6 | list | 4-byte count, values |
| 7 | map | 4-byte count, then for each: 4-byte length, UTF-8 name, value |

The body of a frame is always a map.

### Records

The `data` of each record, as laid out in `Documents.kt` and `Settings.kt`. Times are
[seconds, nanoseconds]. Choices are their names in the code.

| `type` | Fields |
|---|---|
| `setting` | `name`, `value`, see below |
| `consent` | `id`, `call`, `record` {`notice`, `at`, `sides` [{`basis`, `region`, `rule`}]} |
| `notes` | `id`, `call` (saved call), `summary`, `originalSummary`, `nextSteps` [{`id`, `text`, `done`}], `note`, `timedNotes` [{`id`, `at`, `text`}], `highlights`, `tags` |
| `line` | `call`, `id`, `at`, `speaker`, `text`, `correction` |
| `recording` | `id`, `call`, `startedAt`, `duration`, `audio` (file id), `complete`, `consent` (consent id), `saved` (saved call) |
| `message` | `id`, `party`, `receivedAt`, `duration`, `origin`, `unread`, `transcript`, `audio` (file id), `call`, `consent` (consent id) |
| `person` | `person`, `note`, `sim`, `region`, `mode`, `tone`, `pattern`, `ringThroughSilent`, `screening` (`Automatic`, `Ring`, `Never` or null), `speedDial` [{`key` (2 to 9), `number` (as saved)}]. The last two since version 2 |
| `portrait` | `person`, `type`, `layout`, `seedColor`, `preset`, `media` {`file` (file id), `framing` [{`shape`, `zoom`, `x`, `y`}], `videoStart`, `useVideoSound`, `showAll`, `fileName` (or null)}, `letterStyle`, `nameAtBottom`, `matchColors`, `keepDuringCall`, `fullScreen`. `showAll` and `fileName` since version 3 |
| `place` | `id`, `name`, `kind`, `region`, `center` [latitude, longitude], `radius`, `neverRecord`, `tag` |
| `blocking` | `rules` [{`id`, `match` {`type`, ...}, `action`, `schedule` {`type`, ...}}], `blockedNumbers`, `blockHidden`, `warnSpam`, `blockSpam` |
| `tone` | `id`, `name`, `file` (file id), `startAt` |
| `pattern` | `id`, `name`, `step`, `steps` |
| `contact` | `person`, `name`, `numbers` (without formatting). Since version 2 |
| `call` | `number`, `presentation`, `kind`, `startedAt` (milliseconds), `seconds`. Since version 2. `line` {`component`, `account`, `number`, `label`, `slot`} or null, since version 3; a file without it says nothing about lines |

A line is the SIM or calling account of a call. `component` and `account` are Android's names for it
on the phone that made the call, `number` and `label` its own number and name (empty when Android did
not tell them) and `slot` the SIM slot or null.

A saved call is {`party`, `startedAt`, `duration`, `name`, `place` {`id`, `name`}}. A party is
{`number`, `person`}, or null for a hidden number.

| Setting `name` | Fields of `value` |
|---|---|
| `appearance` | `themeMode`, `colorSource`, `seed`, `secondSeed`, `colorStyle`, `answerStyle`, `favoritesLayout`, `inCallLayout` |
| `ring` | `mode`, `tone`, `pattern`, `startQuiet` |
| `gestures` | `flipToSilence`, `pocketProtection` |
| `screening` | `unknownCallers`, `spamCallers`, `voice`, `script`, `liveTranscript`, `saveAudio` |
| `takeMessage` | `onMissed`, `onDeclined`, `greeting`, `contactsGreetingOn`, `contactsGreeting`; a greeting is {`kind`, `recording` (file id), `length` (nanoseconds), `text`} |
| `replies` | `messages` |
| `recording` | `unknownNumbers`, `allContacts`, `selectedPeople`, `transcribe`, `summarize`, `retention` |
| `recordingRules` | `oneParty`, `everyone`, `unknown`, `stricterRegions` |
| `places` | `tagging`, `chosenPlace` |
| `backup` | `includeRecordings` |

## Reading

The whole file is read and checked before anything saved changes.

1. The header is checked. Not `SDEXPORT`: not an export file. A higher version: written by a newer
   app, and nothing else is assumed about it. A bad checksum or parameter: damaged. A key check
   that does not match: wrong passphrase.
2. Chunks are opened one at a time. Files are copied into new files that nothing refers to. Records
   are held in memory, except those of the call history, which are written to one more new,
   encrypted file that waits for the choice and is removed with the import.
3. After the end frame there must be nothing, and the counts must match.
4. The records must hold together: no id twice, no sample id, every recording and every message
   with audio or words from this app has its consent record of the same call (a notice, for a
   message), every transcript line belongs to a call with a consent record, files match, and
   nothing is present that an unticked box excludes. An unknown frame, record type, settings group
   or choice, or a missing field, counts as damage.
5. The user then chooses merge or replace. Merge is preselected.

Each new file is marked in the database for removal before it is filled, and the mark is taken off
only in the transaction that gives the file an owner. A failed, cancelled or discarded import
removes its files; after the app is stopped, they are removed at the next start. The phone needs
free space for a second copy of the audio while importing.

Saving happens in one database transaction: all of it or none. It cannot be cancelled once begun.
Files that replacing leaves without an owner are removed afterwards.

## People on another phone

A contact is named by its lookup key, which another phone may give differently. When an import is
applied, each person the file names is looked up in this phone's contacts:

| The file's id | Here | Result |
|---|---|---|
| Lookup key | The same key, with the same name or a shared number | That contact |
| Lookup key | Exactly one contact with the name and one of the numbers | That contact |
| Lookup key of someone without numbers | Exactly one contact with the name | That contact |
| Lookup key | Several that fit, one of the numbers under another name, or the same key for someone with neither the name nor a number | Ambiguous |
| Lookup key | Nobody with one of the numbers, or no `contact` record and no such key | Not found |
| Number (not a contact there) | Exactly one contact with the number | That contact |
| Number | Several contacts with it | Ambiguous |
| Number | No contact with it | The number, as before |

Numbers are compared without formatting, and a North American number with and without `+1` is one
number. Other national and international spellings of a number are not matched. Names ignore case
and extra spaces.

- Matched: choices (screening and speed dial keys included), portrait, selection for recording and
  call records move to the contact. Two entries that arrive at one contact are combined as in a
  merge. A speed dial key keeps the number it calls; the number is not rewritten.
- Not found or ambiguous: choices and portrait stay under the file's id. Where a contact here has
  that id and is not matched, they are not saved under it, so they are never given to that contact;
  the file still has them. Call records keep their number and no longer name the id. Each such
  person with choices is listed to the user.
- Where no contact here has one of their numbers, their choices are also saved under that number, so
  they hold for calls with it. A speed dial key has one holder: a key that calls such a number is
  saved under the number only. A key that calls a number some contact here has stays with the
  file's id, and is not saved where the choices are withheld from that id.
- Ambiguous: only the recording region, which can only restrict, is also given to every contact it
  could be. The screening choice and speed dial keys are not.
- Contacts that cannot be read: nobody is matched, the user is told, and regions are also saved
  under the numbers.
- Importing the file again after the contacts have been added or synced matches them, and joins
  records that so far knew only the number.

## Merge

This phone's version wins and the file fills what is missing. Where they differ, the exceptions only
add a restriction.

| Item | Same item when | If it is on both |
|---|---|---|
| Settings group | Same name | This phone's stays. A group never saved here is taken from the file |
| Recording rules | | The stricter choice for each outcome, and every stricter region of either |
| Person's choices | Same person, as matched above | Each choice set here stays; unset ones are taken, the screening choice included. The stricter of two regions stays. "Ring through silent" stays |
| Speed dial key | Same key, whoever holds it | The person who has it on this phone keeps it, with its number. A key free here is taken from the file |
| Place | Same id | This phone's stays; "never record" is on if either has it, and the stricter region stays. New places go after this phone's |
| Blocking rules | | This phone's rules first, then the file's rules with a new id that are not already here in other words. Blocked numbers are joined. Switches stay |
| Portrait, ringtone, melody | Same person or id | This phone's stays |
| Call notes | Same call | This phone's stay, whole |
| Transcript | Same call | This phone's stays, whole. Lines are never mixed |
| Recording | Same id | This phone's stays |
| Voice message | Same id | This phone's stays, and gains audio or words it lacks if call and origin agree |
| Consent record | Same call and content | Kept once. Different ones are all kept |
| Call history entry | Same start, to the millisecond, and number | This phone's stays |

Regions are ranked as the rules judge a call: recording off (Australia and its territories), then
everyone's consent (disputed, and any region marked stricter), then not known, then one party. A
person with no region set takes the other's. A place with no region counts as not known, as it does
during a call, so merging it with a one-party place leaves no region. Between equals this phone's
stays, unless only the file's would still rank higher without the stricter marks.

Merging the same file twice changes nothing the second time. Something deleted on this phone after
the export comes back.

## Replace

What the file carries takes the place of what is on this phone.

- A complete backup replaces the carried items in the app's storage. A settings group the file
  does not have returns to its default.
- When the exporter excluded audio or transcripts, call notes, transcripts, recordings and
  messages are merged as a group so their links and highlights stay intact.
- A backup with reported omissions uses Merge. The same applies to versions 1 through 3, whose
  completeness is unknown, and when contact choices cannot be placed on this phone. The import
  report gives the reason for using Merge and lists any omissions reported in the file.
- Consent records stay while something kept needs them.
- Imported number lists and contacts are not touched.
- Rows that cannot be read are never deleted; they are only taken out of use.

## Call history

Import only adds calls, in both modes: it never removes or changes one. The app's data is saved
first, all or nothing; then the missing calls are written to Android's call log, marked as already
seen. Android keeps this log, not the app, and writing it needs the call log permission that the
phone app has. If the log cannot be read (so duplicates could not be avoided) or Android refuses
rows, the rest of the import stands and the user is told how many calls were not added. Android may
trim old entries from its log, restored ones included; how many it keeps has not been checked on the
target phones. Restoring the log has not been tried on a device.

Calls are added at most 500 at a time, and only the rows that began at the same moments are read to
find which are already there.

### Lines

Android's name for an account holds only on the phone that gave it: the same small number can mean a
different SIM elsewhere. Each line of the file is looked up among this phone's calling accounts, and
the first of these that gives exactly one account wins:

1. The account with the line's own number. Of several, the one run by the same part of Android.
2. The account with the same id, where the id is a SIM's serial number (starting `89`).
3. The account with the same name, run by the same part of Android, where the file has no second
   line of that name.

Two numbers that are both known and differ never match, and a SIM slot decides nothing. A matched
call is written with this phone's account. An unmatched one is added with the old component and an
account id starting `dev.smartdialer.line:`, which no real account has: the app shows it as another
SIM or account, a later export carries the line on unchanged, and the user is told how many calls
this was. A call already in the history keeps what it has, so importing again after putting a SIM in
does not tie earlier restored calls to it. Whether each target phone tells an account's number and
name, and keeps these rows, has not been checked on a device.

## When the saved data cannot be opened

A lost Keystore key or a damaged database leaves nothing to export, but a backup can still be
imported. The app makes a new database (`real-data-2.db`, with its own key) beside the old one and
imports into it. Only if the whole import succeeds is a small file, `real-data.current`, written to
say that the app opens the new one from its next start; otherwise the new database is removed. The
old database, its key and its audio files are never changed, renamed or removed. The app has to be
force stopped and opened again to use the restored data.

## Changing the format

A reader takes only versions it knows. Raise `ExportFormat.VERSION` for any change an older app
could misread or silently drop, including a new field, record type or choice, and keep reading the
older versions: new fields need a default. Two tests guard this: one lists the fields of every
record, and one opens a stored version 1 file. Version 2 added the `contact` and `call` records, and
`screening` and `speedDial` to `person`. Version 3 added `line` to `call`, and `showAll` and `fileName` to
a portrait's `media`. Version 4 added the `omissions` map to the end frame. Version 5 added
`length` and `sourceRecording` to `line`.

## For the screens and the app

- `RealStorage.dataTransfer(media, time, phone)` gives a `DataTransfer`; `phone` reaches Android's
  contacts and call log. Export takes an `OutputStream`,
  reading takes an `InputStream`; neither is closed. Delete the output after a failed or cancelled
  export.
- The app provides `ExportMedia`. Its files must be removable through the storage's `MediaFiles`,
  which must answer "gone" for a file that was never written.
- Reading returns a `PendingImport`. Show its contents, ask merge or replace, then `apply` or
  `discard`.
- Deriving the key takes a moment. How long on a phone has not been measured.
