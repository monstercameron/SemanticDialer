# Visual voicemail (B22: F090, F091)

2026-12-01. The data layer, the message pages and writing voicemail down on the phone are built and
tested on the computer against a pretend phone and a pretend speech engine. Nothing has run on a
virtual or real phone, and no real voicemail has been seen or decoded.

## The network question

**This app needs no network, and it cannot fetch voicemail.** Carrier voicemail lives on the
carrier's server. Visual voicemail works only when some other app on the phone downloads it into
Android's voicemail store (`VoicemailContract`). As the default phone app we can read that store.
If no app fills it, the list stays empty and calling voicemail is the only way.

So B22 is worth enabling only on a phone and SIM where such an app turns out to work. This cannot
be known from documentation.

## How far to trust each line

The tags are those of [planning/telecom.md](planning/telecom.md): **[doc]** read on
developer.android.com or source.android.com; **[AOSP]** read in Android source through the
LineageOS mirror (`lineage-22.2`, Android 15 era, except where noted); **[infer]** a conclusion;
**[open]** not confirmed. Pages were read through a tool that summarizes, some only in part.
Android 16 and 17 may differ.

## Who fetches the voicemail

- A "source" app inserts voicemails, syncs them with the carrier's server, and downloads the sound
  [doc, S1].
- For carrier visual voicemail of the OMTP family, Android's Telephony service looks for a
  `VisualVoicemailService` in this order: the default phone app, the carrier's app named in the
  carrier settings, the system's voicemail client, the preloaded phone app [AOSP, S6].
- We declare none, on purpose: declaring it would make this app the one that must sync with the
  server, which needs the network [AOSP and infer]. The developer reference says Telephony binds
  only to the default phone app [doc, S4]; the source shows the fallbacks above.
- Android's own OMTP client is described as part of the AOSP phone app. It signs in by text
  message, syncs a mailbox on the carrier's server, downloads sound when asked or in advance, and
  fetches transcripts where the carrier sends them. A carrier app turns it off by default
  [doc, S5]. Some carriers require mobile data [doc, S3 and S5].
- **[open]** Whether the preloaded phone app's client keeps working once ours is the default;
  whether the OnePlus, Fold or RedMagic ships one at all; whether it must first be switched on in
  that app; whether each carrier's own app writes to Android's store or keeps voicemail to itself;
  Google Fi. An older AOSP client (`lineage-17.1`) showed no default-phone-app check [AOSP, S11],
  which proves nothing about these phones.

## Permissions and role

- The voicemail store declares no permission of its own. It lets the default or preloaded phone
  app read and change every voicemail; otherwise reading and changing others' voicemail needs
  `READ_VOICEMAIL` and `WRITE_VOICEMAIL`, which are for system apps. An app with only
  `ADD_VOICEMAIL` sees its own rows [AOSP, S7].
- The phone role grants `ADD_VOICEMAIL`, `READ_VOICEMAIL` and `WRITE_VOICEMAIL` [AOSP, S8]. All
  three are declared in `android/data/android`.
- Listing which package handles visual voicemail now needs `READ_PHONE_STATE` [doc, S9].
- No internet permission, and none is added.

## What works

"Works" means: implemented to the documented contract, **when a source has put voicemail on the
phone**.

| Action | How | Limit |
|---|---|---|
| List | Rows of `VoicemailContract.Voicemails`, newest first, as voice messages marked carrier voicemail, with contact names | At most 1,000 rows |
| Hide stale rows | Deleted rows are left out; OMTP rows are shown only from the package Android now uses [doc, S2] | If Android will not name it, nothing is hidden and nothing is called working |
| Play | `audio(id)` gives a reference once `HAS_CONTENT` is 1; `voicemailAudioUri` gives the address a player opens | The screen's player cannot open it yet (see Wiring). Unusual sound formats may not decode [open] |
| Fetch sound | `ACTION_FETCH_VOICEMAIL` sent to the row's source package [doc, S1; AOSP phone app does the same, S10] | We wait 30 seconds, then say it was not downloaded |
| Mark read | Sets `IS_READ`; Android flags the row for the source to sync [doc, S2] | Reaching the server is up to the source |
| Delete | Android flags the row as deleted and the source removes it later [AOSP, S7]. Treat it as final; the local sound file may go at once [AOSP] | Same |
| Transcript | Shows `TRANSCRIPTION` when the source filled it [doc, S2]. Otherwise the phone writes it down (F091, below) | Many carriers send none, or only on a paid plan [infer] |
| Live updates | Watches the voicemail store and the contacts | Call `refresh()` after the app becomes the phone app |
| Ask to sync | `ACTION_SYNC_VOICEMAIL` to the known sources [doc, S1] | Best effort; no answer comes back |

## Saying it is unavailable

The app never reports working voicemail unless a source's own status says it is set up
(`VoicemailContract.Status` [doc, S3]). A status can be out of date, for example after its app is
disabled.

| State | Meaning | Suggested words |
|---|---|---|
| `Blocked` | Not the default phone app, permission refused, Android did not answer, or the feature is switched off | Say which, offer to set the role |
| `NoSource` | No status and no voicemail | "Visual voicemail is not available here. Call voicemail instead." |
| `NotWorking` | A source exists but is being set up, can be set up, failed, is off, or says nothing clear | Say which; open its settings if it gives an address |
| `Unconfirmed` | Voicemails listed, no status | "New messages may not appear." |
| `Ready` | A source says it is set up; may report no connection, mobile data needed, server or sign-in errors, messages waiting, full mailbox | Show the list and the problem |

`VoicemailInbox.callVoicemailInstead` says when to put "Call voicemail" forward. Keep the button
in every state: on two SIMs, a SIM with no visual voicemail reports nothing.

## Depends on the carrier and the phone

Whether any voicemail appears; how soon; whether sound downloads (and over Wi-Fi or only mobile
data); transcripts and their language; whether reading and deleting reach the server; mailbox
size and expiry; cost (some plans charge).

## What cannot be done

- Fetch, sync or sign in to a voicemail server, or be the OMTP client, without the network.
- Make visual voicemail appear where the carrier or phone provides no source, or tell that case
  apart from "never set up".
- Show voicemail that stays inside a carrier's or internet calling app.
- Greetings, mailbox PIN and other server settings (F092): use the carrier's menu by phone.
- Undo a delete.
- Anything before the first unlock after a restart [infer].

## Not built

- A link to a source's own settings page, though a status may give its address.
- Notifications for new voicemail. As phone app this may become our job [open]; test it. Voicemail
  is therefore written down when the app is open or its process is alive, with no foreground
  service of its own.
- Pausing playback during a call.
- Voicemail in the export file. It is not the app's data.

## Writing it down on the phone (F091)

- Only a voicemail with no text from its source whose sound is already on the phone. The app never
  asks for the sound for this, so nothing goes to the network.
- The sound is decoded in memory with Android's own decoders and given to the offline model that
  writes down recordings (B13). No plain copy is made. Up to 15 million samples (about half an hour
  at telephone quality).
- One at a time, newest first, off the main thread, never during a call. A call, or live speech
  work, stops it and it starts again afterwards.
- By itself while "transcribe" is on in the recording settings; otherwise the message page offers
  "Write it down". The page shows waiting, progress, no speech heard, or why it failed, with "Try
  again". Three runs that never end are given up.
- The words are kept encrypted in the app's database (a table of their own), never exported, and
  removed when the voicemail is deleted here or is gone from the list Android shows.
- DECISIONS.md gives the consent reasoning.

## Wiring

- The app keeps one `AndroidVoicemailRepository` and refreshes it when permissions or the phone
  app role may have changed.
- `FeatureId.VisualVoicemail` is the one boundary. It is on, and available while the app is the
  phone app. `GatedVoicemail` lists and changes nothing otherwise, and everything else sees the
  phone's voicemail through it.
- `TranscribedVoicemail` adds the words written here, and deletes them with their voicemail.
- Real pages see `CombinedMessages(storedMessages, voicemail)`. Export reads the stored messages
  alone.
- The Messages page shows the inbox's state under "Call voicemail", which stays in every state. A
  voicemail's sound is asked for with `audio(id)` before playing, it is marked read when playing
  starts, and deleting it is confirmed first.
- The records player reads the sound through `voicemailAudioUri` without copying it.

## Tests

On the computer: state rules, the capability boundary, the combined list, mapping, filtering,
blocked and failing cases, live updates, read, delete and fetching; writing down with a pretend
engine, its failures and deletion; the encrypted store. `VoicemailDeviceTest` checks the refusal to
an app without the role, and `VoicemailPagesDeviceTest` the installed pages: refused access, and
(only with `-e voicemailPath true`, as it takes the phone app role) listing, playing and confirmed
deletion. Both are compiled and have not been run. Decoding real voicemail sound is not tested.

On a real phone, per SIM (this decides B22):

1. With the stock app as default, does visual voicemail work there at all?
2. Make ours default, leave a voicemail from another phone. Does it appear, and how soon?
3. Play it, with Wi-Fi only and with mobile data only.
4. Mark read and delete; then check by calling voicemail.
5. Restart, change nothing, and repeat step 2 a day later.
6. Note the state shown, the source package, the sound format and whether a transcript came.
7. With no transcript from the carrier, check the words written on the phone, and that a call made
   meanwhile delays them.

## Sources

`DA/` is `https://developer.android.com/`, `LOS/` is
`https://raw.githubusercontent.com/LineageOS/`.

- S1 DA/reference/android/provider/VoicemailContract
- S2 DA/reference/android/provider/VoicemailContract.Voicemails
- S3 DA/reference/android/provider/VoicemailContract.Status
- S4 DA/reference/android/telephony/VisualVoicemailService
- S5 https://source.android.com/docs/core/permissions/voicemail and
  https://source.android.com/docs/core/config/voicemail
- S6 LOS/android_packages_services_Telephony/lineage-22.2/src/com/android/phone/vvm/RemoteVvmTaskManager.java
- S7 LOS/android_packages_providers_ContactsProvider/lineage-22.2/src/com/android/providers/contacts/
  (`VoicemailPermissions`, `VoicemailContentProvider`, `VoicemailContentTable`,
  `DbModifierWithNotification`)
- S8 https://android.googlesource.com/platform/packages/modules/Permission/+/refs/heads/main/PermissionController/res/xml/roles.xml
- S9 DA/reference/android/telephony/TelephonyManager
- S10 LOS/android_packages_apps_Dialer/lineage-17.1/java/com/android/dialer/app/voicemail/VoicemailPlaybackPresenter.java
- S11 LOS/android_packages_apps_Dialer/lineage-17.1/java/com/android/voicemail/impl/OmtpService.java
