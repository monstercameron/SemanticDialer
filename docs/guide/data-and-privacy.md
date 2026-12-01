# Data and privacy

What the code stores, what is encrypted and what can leave the phone. This describes the code; it is
not a security audit.

## No network

The app has no internet permission. The build fails if a merged manifest asks for it, or if listed
libraries (Google Play services, Firebase and others) appear
([build.gradle.kts](../../android/build.gradle.kts)).

Other apps are outside that check: Shizuku, and the phone's own text-to-speech engine, which is the
fallback voice (the app picks only voices that report they work offline).

## Stays in Android

Contacts and the call history stay in Android's own stores. The app reads them. It writes when you
star a contact, delete calls or deal with missed calls.

## What the app stores

All of it is in the app's private storage.

| Where | Holds | Encrypted |
|---|---|---|
| Database `real-data.db` | Settings, call notes, transcripts, consent records, recording and message entries, per-person choices, portrait choices, places, blocking rules, tones and melodies | Yes, except the parts listed below |
| Database `number-lists.db` | Imported spam and caller-name lists | Names and labels sealed; numbers kept as keyed hashes |
| Database `sample-data.db` | The sample preview, including anything you type there | Values sealed |
| `files/call-audio/` | Recordings and voice messages | Yes |
| `files/portraits/`, `files/media/`, `files/sounds/` | Portrait pictures and video, greeting recordings, ringtones | **No** |
| Preferences `settings` | Sample preview appearance and similar choices | No |
| Preferences `platform_telecom` | What screening did to recent calls (without numbers), emergency call timing | No |
| Preferences `phone_setup` | Which setup questions were asked | No |
| `files/call-audio-test.txt` | Results of the audio test | No |
| `no_backup/after-call-work.txt` | Ids and progress of transcripts and summaries still to do | No |
| `no_backup/models/` | Imported models | No |
| Cache and `no_backup/kokoro/` | Working files of the speech and summary engines | No |

Unencrypted files rely on Android's own protection of app storage.

## How encryption works

- **Database**: each sensitive value is sealed with AES-256-GCM. The data key is itself sealed by a
  key that stays in the Android Keystore. Ids and numbers used for lookup are keyed hashes
  ([Keys.kt](../../android/core/storage/src/main/kotlin/dev/smartdialer/storage/db/Keys.kt),
  [AndroidStorage.kt](../../android/core/storage/src/main/kotlin/dev/smartdialer/storage/db/AndroidStorage.kt)).
- **Readable by anyone who gets the database file**: the appearance, ring, gesture and backup
  settings; which table a row is in; row counts; times; some type and order columns; the names of
  settings groups; and which rows belong together
  ([Schema.kt](../../android/core/storage/src/main/kotlin/dev/smartdialer/storage/db/Schema.kt)).
- **Audio**: each file is encrypted, with a second Keystore key
  ([EncryptedMediaStore.kt](../../android/platform/audio/src/main/kotlin/dev/smartdialer/platform/audio/store/EncryptedMediaStore.kt)).
- **Search** over notes and transcripts opens them in memory a few at a time and keeps only the
  results. No index or readable copy is kept or written.

## When saved data cannot be read

If the database is damaged or its key is gone, nothing in it is changed. The app shows a screen that
says so and offers importing a backup into a new database, the keypad, and going on without the saved
data; contacts and call history still work, and nothing is recorded. A single row that cannot be read
is kept in the file, and where its choice protects someone, the app does not fall back to a looser
default.

## Backup and deletion

- Android cloud backup and phone-to-phone transfer are switched off for everything the app stores
  ([manifest](../../android/app/src/main/AndroidManifest.xml),
  [rules](../../android/core/storage/src/main/res/xml/storage_data_extraction_rules.xml)).
- Because the keys cannot leave the phone, uninstalling the app or losing the phone loses the data
  unless you have exported it.
- Recordings are kept until you delete them, unless you choose a retention period. Old ones are
  removed while the app's process is running.

## Export

You can export by hand to one file protected by a passphrase, and import it again. The full format
is in [export-format.md](../export-format.md).

| Included | Left out |
|---|---|
| Settings, per-person choices, places, blocking rules, portraits, ringtones, melodies, greetings, call notes, consent records, voice messages | Contacts, call history, imported number lists, models, the phone's keys, sample data |
| Recordings and transcripts, unless you untick them | |

- The file is encrypted with AES-256-GCM under a key derived from your passphrase (PBKDF2, 600,000
  rounds). A short passphrase can be guessed by someone who has the file. A forgotten one cannot be
  recovered.
- Moving to a second phone has not been tried on real devices.

## What leaves the phone only when you ask

- The export file, saved where you choose.
- Copying or sharing a call's notes and transcript: this is **plain text**, handed to the clipboard
  or the app you pick.
- Opening a text message or a calendar entry in another app.
- Whatever is spoken into a call: the notice, the assistant's words and typed speech.

## Permissions

The main ones are in the
[app manifest](../../android/app/src/main/AndroidManifest.xml); each module adds its own, for
example [data:android](../../android/data/android/src/main/AndroidManifest.xml) for contacts, call
log, location and voicemail. `RECORD_AUDIO` is for recording your own greeting; call audio goes
through Shizuku.
