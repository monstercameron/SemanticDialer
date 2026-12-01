# The export file, version 1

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
| Per-person choices | Note, SIM, region and sound |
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

Not carried:

- Contacts and the call log. They stay in Android's own stores.
- Imported spam and caller-name lists. Import them again from their own files.
- Anything of the sample data. Only the real storage can make an export, and anything carrying a
  `sample:` id is left out when writing and refused when reading.
- Models, and the keys the phone uses for its own database.

Saved items that cannot be read are left out and counted, as are audio and pictures whose file is
gone. A recording or ringtone without its file is left out; so is a portrait that shows the file.
A message goes without its audio and a greeting without its recording. Words of a call without a
readable consent record are left out. A settings group that was saved but cannot be read is written
as the app is using it. While blocking rules, places, per-person choices or recording choices are
unreadable and not acknowledged, there is no export and no import.

People are named as the app names them: by the contact's lookup key, or by the number. Whether a
lookup key is the same on a second phone depends on how contacts reach it. This has not been
checked on devices.

## Layout

All numbers are big-endian.

### Header, 116 bytes, not encrypted

| Offset | Bytes | Content |
|---|---|---|
| 0 | 8 | ASCII `SDEXPORT` |
| 8 | 2 | Format version: 1 |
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
| 6 | End | fields `files` (count), `records` (count for each type) | One, last |

All files come before all records. `kind` is `Portrait`, `Ringtone`, `Greeting`, `Recording` or
`Message`. Where a record names a file, it holds the `id` of a file frame. Every file is named by
some record, with the matching kind. A recording, message or ringtone has a file of its own.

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
| `person` | `person`, `note`, `sim`, `region`, `mode`, `tone`, `pattern`, `ringThroughSilent` |
| `portrait` | `person`, `type`, `layout`, `seedColor`, `preset`, `media` {`file` (file id), `framing` [{`shape`, `zoom`, `x`, `y`}], `videoStart`, `useVideoSound`}, `letterStyle`, `nameAtBottom`, `matchColors`, `keepDuringCall`, `fullScreen` |
| `place` | `id`, `name`, `kind`, `region`, `center` [latitude, longitude], `radius`, `neverRecord`, `tag` |
| `blocking` | `rules` [{`id`, `match` {`type`, ...}, `action`, `schedule` {`type`, ...}}], `blockedNumbers`, `blockHidden`, `warnSpam`, `blockSpam` |
| `tone` | `id`, `name`, `file` (file id), `startAt` |
| `pattern` | `id`, `name`, `step`, `steps` |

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
   are held in memory.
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

## Merge

This phone's version wins and the file fills what is missing. Where they differ, the exceptions only
add a restriction.

| Item | Same item when | If it is on both |
|---|---|---|
| Settings group | Same name | This phone's stays. A group never saved here is taken from the file |
| Recording rules | | The stricter choice for each outcome, and every stricter region of either |
| Person's choices | Same person | Each choice set here stays; unset ones are taken. "Ring through silent" stays |
| Place | Same id | This phone's stays; "never record" is on if either has it. New places go after this phone's |
| Blocking rules | | This phone's rules first, then the file's rules with a new id that are not already here in other words. Blocked numbers are joined. Switches stay |
| Portrait, ringtone, melody | Same person or id | This phone's stays |
| Call notes | Same call | This phone's stay, whole |
| Transcript | Same call | This phone's stays, whole. Lines are never mixed |
| Recording | Same id | This phone's stays |
| Voice message | Same id | This phone's stays, and gains audio or words it lacks if call and origin agree |
| Consent record | Same call and content | Kept once. Different ones are all kept |

Merging the same file twice changes nothing the second time. Something deleted on this phone after
the export comes back.

## Replace

What the file carries takes the place of what is on this phone.

- Everything in the table of carried items is removed and the file's is saved. A settings group the
  file does not have returns to its default.
- A file made without recordings leaves this phone's recordings. One made without transcripts leaves
  this phone's transcripts. In either case voice messages are merged, not replaced.
- Consent records stay while something kept needs them.
- Imported number lists, contacts and the call log are not touched.
- Rows that cannot be read are never deleted; they are only taken out of use.

## Changing the format

A reader takes only versions it knows. Raise `ExportFormat.VERSION` for any change an older app
could misread or silently drop, including a new field, record type or choice, and keep reading the
older versions: new fields need a default. Two tests guard this: one lists the fields of every
record, and one opens a stored version 1 file.

## For the screens and the app

- `RealStorage.dataTransfer(media, time)` gives a `DataTransfer`. Export takes an `OutputStream`,
  reading takes an `InputStream`; neither is closed. Delete the output after a failed or cancelled
  export.
- The app provides `ExportMedia`. Its files must be removable through the storage's `MediaFiles`,
  which must answer "gone" for a file that was never written.
- Reading returns a `PendingImport`. Show its contents, ask merge or replace, then `apply` or
  `discard`.
- Deriving the key takes a moment. How long on a phone has not been measured.
