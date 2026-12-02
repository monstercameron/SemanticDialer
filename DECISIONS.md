# Design decisions

2026-12-01. You asked for the remaining questions to be answered from your tastes so far.
Rows marked **You** are your own choices. Everything else is **Claude's call**: change any of it.

## Your choices

- Just for you. Written from scratch, MIT. Other projects are references (REFERENCES.md).
- Every designed feature is in scope. Build the UI first, then enable features from a list.
- Latest Google design. Works on the OnePlus 15, RedMagic 12 Pro and Galaxy Z Fold 8.
- Portraits (photo, GIF, video, typography), own ringtones and vibration melodies.
- No internet permission. Backup and moving phones by one encrypted file, recordings included
  by default.
- Recording follows rules by location. A contact's region can only make them stricter.
- Consent is not noted by hand. Where any side needs everyone's consent, or a rule is unknown, the
  app itself says the call is about to be recorded ("This call is about to be recorded. If you don't
  agree, please hang up now."). Recording starts only after that notice has finished and the other
  person is still on the line; you count staying on as accepting. A call that ends during the notice
  leaves nothing recorded. The record says the notice was given, when, and that they stayed. It
  never says they said yes.
- "Notice, then record" is the default for everyone-consent and unknown, and "Do not record" is the
  other choice. The notice cannot be turned off there. Recording without a notice is possible only
  where every side is one-party. (Information, not legal advice.)
- Screening and Take a Message follow the same rules: the assistant's opening gives the notice, and
  recording and transcript start after it if the caller stays. They refuse to record only where the
  rule is "Do not record".
- Unavailable features pause and explain. No loudspeaker workaround. So on a phone that cannot speak
  the notice into a call, recording that needs it stays off and the app says why.
- No recording for calls involving Australia, even with a notice, because the region note says calls
  may not be recorded. There is no setting to override this. The other places whose notes require
  consent without saying a notice is enough (CA, FL, IL, MD, NV, NH, DE, MI, HI, Germany) use the
  notice rule. (Information, not legal advice.)

## Claude's calls: everyday screens

| Page | Question | Decision |
|---|---|---|
| Home | Favorites layout | Scrolling row; grid stays as an option |
| Home | Shizuku banner | Make it one compact line; dismissible until the next restart |
| Keypad | Open here or Home | Open on Home |
| Search | Include notes and transcripts | Yes, listed under contact matches |
| Contacts | Own tab | No. Behind the menu; three tabs stay |
| Contact | Settings per person | Portrait, sound, recording, screening, SIM, region, notes |
| Call history | Show recordings and messages | Yes, inline |
| Portraits | Shared by groups | Not in the first version |
| Portrait editor | Trim video | Pick the starting moment only; it loops |

## Claude's calls: sound, places and rules

| Page | Question | Decision |
|---|---|---|
| Sounds | Settings by time of day | No; blocking rules already have schedules |
| One person | Ring through silent | Opt in per person, off by default. Do Not Disturb is always respected |
| Ringtones | Trim the end | No, start only |
| Vibration | More melodies | The six drawn are enough |
| Melody editor | Draw or tap | Keep both |
| Places | Which places | None preloaded; you add your own |
| Place editor | Change ringing or screening | No; only the never-record switch for now |
| Recording rules | One-party default | Follows your recording settings |

## Claude's calls: during calls

| Page | Question | Decision |
|---|---|---|
| Incoming | Answer style | Swipe; single tap as an option. Screen is the first button |
| Incoming with portrait | Extra buttons for contacts | Show them, so every incoming call works the same |
| Screening | Reply buttons | The four drawn, plus Report spam |
| In call | Layout | Four across, all eight controls visible |
| In call | Stopping during the notice | The Record button cancels it; pressing again starts the notice over |
| Keypad and audio | Split sheets | Keep one |
| Live transcript | Open automatically | Only when tapped |
| Live captions | Rules when nothing is kept | The same as recording: the same notice, spoken where recording would need it, and off where recording is off. Only the other person is heard and nothing is saved. Pressing Record starts over with a new notice; Stop ends captions too |
| Live captions and transcript | When the phone falls behind | Say so where the words are missing, also in a saved transcript. Writing the recording down afterwards fills it in |
| Two calls | Anything missing | Nothing for now |
| After the call | Interrupt or notify | Notify; the summary screen opens from the notification |
| Notifications | Which events | Incoming, ongoing and missed calls, new message. Spam and summaries stay silent |

## Claude's calls: records and settings

| Page | Question | Decision |
|---|---|---|
| Messages | Third tab | Yes, with Recordings inside |
| Message | Main actions | Call back, text, block |
| Recordings | Own tab | No |
| Call notes | Transcript placement | Its own tab on narrow screens; beside the notes on wide ones |
| Setup | Checklist or wizard | One checklist |
| Settings | Grouping | As drawn |
| Blocking | Reorder rules | Yes |
| Rule editor | More conditions | As drawn; a place condition can come later |
| Screening settings | Unknown callers | Start with "Ask me"; switch to automatic after you trust it |
| Take a message | Greetings | One for everyone and an optional one for contacts. The recording notice is added to yours, never replaced by it |
| Recording settings | Turn off the notice | Never where everyone must consent or the rule is unknown |
| Offline data | Manual import | Yes; no updater app |
| Gestures | Which | Flip to silence and pocket protection; no lift-to-lower |
| Appearance | Colors | Follow the wallpaper; seed color and style can override it |
| Car | Controls | Answer and decline |

## Claude's calls: engineering

| Topic | Decision |
|---|---|
| Spoken language | English first; models can be swapped (assumed, please correct if wrong) |
| Speech models to try first | Moonshine (live), Parakeet (after the call), Kokoro (voice), Gemma 4 E2B (summaries) |
| Recording retention | Keep until you delete. The mockup's 30-day default goes |
| Import | Ask each time, with merge preselected over replace |
| Phone order | OnePlus 15, then Fold 8, then RedMagic 12 Pro |
| Oldest Android supported | Android 13, where the call-audio features begin |
| Watch | Not known. Decide when watch support is reached |

## Claude's calls: voicemail, recordings and history

| Topic | Decision |
|---|---|
| Visual voicemail | Shown only when another app has put voicemail on the phone. "Call voicemail" stays in every case. Deleting one asks first, as it cannot be undone |
| Writing down a voicemail | On the phone, only where its provider gave no text and its sound is already there, so nothing is fetched for it. The caller left the message for you, and the app records nothing, so no notice or recording permission applies (information, not legal advice). By itself while "transcribe" is on in the recording settings, otherwise when you ask. Never during a call. The words are kept encrypted, are not exported, and are deleted with the voicemail; one deleted while the app is closed loses them the next time the app can see the voicemail list |
| Starting a call with real-time text | Offered on the contact page and the keypad only while the SIM for the call offers it. Never for a number that may be an emergency number: Call dials those as before, and text can be asked for during the call where offered |
| Deleting a recording | Asks first. With the call's last recording its transcript goes too; notes and summary stay |
| Place tags | Every call made at a saved place is tagged while tagging is on. Kept encrypted, one entry for each call, the newest 2,000 calls, not exported. A save that fails is tried again while the app runs |
| Location "all the time" | Asked for on the places and recording rules pages, with the reason, only when a saved place has a position |

## Storage

All **Claude's call**.

| Topic | Decision |
|---|---|
| Tools | Only what Android provides: SQLite, SharedPreferences, org.json and the Keystore. Built-in SQLite was chosen to avoid new downloads (no Room, DataStore or SQLCipher) |
| Where | App-private storage only. Android backup stays off; no new permissions |
| Private content | Notes, transcripts and fixes, summaries, next steps, words written down for voicemail, consent records, contact names, numbers, places, per-person choices, blocking rules, blocked numbers and deletions go in the database, each item encrypted with AES-GCM under a key that cannot leave the Keystore. What stays readable is listed below |
| Other settings | Sample app: theme, layouts, toggles, the screening script and greeting texts are plain preferences. Real database: only the appearance, ringing, gesture and backup settings are readable; screening (with its script), greetings, text replies, recording and place settings are encrypted |
| Readable in the real database | Which table a row is in and how many there are. Needed to list newest first and in pages: when a call began, when a recording started and when a message arrived. Needed to filter: whether a message was taken here, screened or carrier voicemail, and whether an imported number is from the spam or the caller-name list. Needed to find and link rows: keyed hashes of ids, numbers and file names (not reversible without the key, but rows about the same call or person can be seen to belong together), which consent record a recording or message uses, the order of places, the names of the settings groups, whether a row was replaced because it could not be read, which unreadable rows you have acknowledged, and roughly how long each encrypted item is. Also the wrapped data key, and the settings named above. Anyone with the file can therefore see when and how often calls were saved, not with whom or what was said |
| Saving what was heard | Recordings, messages and transcript lines need a current permission from the recording rules for that call. Words can be added later only from stored audio that had it |
| Search | Text is decrypted and searched in memory. No plaintext index or copy, and none in logs |
| Sample data | Everything saved so far is invented and lives in `sample-data.db`. Real data gets its own file; deleting this one wipes the samples |
| Call records | A saved record keeps its own number, name, time and length, because Android trims old call log entries |
| Unreadable values | Never changed or removed. The app says so, shows the default, and writes a later change to a new row |
| Upgrades | Tables are changed or added to, never dropped. A damaged database file is left in place |
| Lost key | If the Keystore key is lost, the private content cannot be read. Restoring it uses the encrypted export file (see below and [export-format.md](docs/export-format.md)) |
| Not saved | Current page, filters, search text, typed digits, simulated call state and statuses, and the dismissed Home banner |
| To settle before real recording | If a saved recording rule, place or region cannot be read, its default may be looser than your choice. Recording must then stay off |

## Claude's calls: export and import

| Question | Decision |
|---|---|
| Imported number lists | Not exported; import the list files again |
| Which SIM a restored call used | Matched to this phone by the line's own number, a SIM's serial number, or a name only one line on each side has; otherwise tied to no SIM here, kept for the next backup, and said after the import. Never guessed from Android's small account id or the slot |
| Greeting recordings | Always included |
| Unreadable rules, places or choices not yet acknowledged | Export and import wait until they are |
| Merge | This phone's version wins, except stricter recording restrictions are taken from the file |
| Replace | Local recordings and transcripts stay when the file leaves them out |

## Claude's calls: the call assistant

| Situation | Decision |
|---|---|
| Before you switch anything on | On your own data, automatic recording (unknown numbers, contacts and selected people) and taking messages (missed and declined calls) are off, and screening is only offered ("Ask me"). Passing the phone's audio test never starts anything by itself. The sample preview keeps the choices as drawn |
| The app stops during a call the assistant has | When Android hands the call back, your phone rings with the microphone off and the call is shown. If nobody comes, the call is ended. An emergency call gets the microphone and is never ended. Not tried on a phone |
| You take over | Recording stops |
| A location check fails during a recording | The old position is dropped and the rules go on as for an unknown place, which can bring a new notice or stop the recording |
| An unknown caller says nothing | Your phone rings; a likely-spam caller is hung up on |
| Screening gets no answer from you | It takes a message, if messages for missed calls are on |

## Claude's calls: gaps closed from the backlog

All **Claude's call**, taking the stricter or safer behavior where there were two. Information, not
legal advice.

| Situation | Decision |
|---|---|
| Recording permission is withdrawn while something is being saved | Nothing of that write is kept, also if the app stops at that moment: the permission is asked as the last step of the one save, so nothing is saved first and taken back later. A withdrawal that arrives while that save is already being put on disk waits the few milliseconds it takes and counts as coming after it |
| A recording is finished after the permission is withdrawn | That is how every recording ends, so it is allowed, but it can only close an unfinished entry, once, with its length. It cannot lengthen or reopen one, make a cut-short one complete, or change the call |
| Correcting a transcript | Needs no permission: it is your own wording of a line that was saved with one, and adds no line |
| `02`, `03`, `04`, `07` or `08` and eight more digits, while any part of where you are is unknown | Taken as an Australian number, so not recorded. Saving a place with its region tells the app you are elsewhere |
| "Hang up" for likely spam while "Block likely spam" is off | The call rings, and the screening page says so. "Hang up" is the starting choice, so acting on it would leave the blocking switch doing nothing |
| "Block likely spam" is on and another screening choice is picked | Blocking wins, and the screening page says so |
| Country rules for shared calling codes | `+1` countries are told by the area code of a whole number; Russia and Kazakhstan by the digit after `+7`. Toll-free and unassigned numbers match no country |
| Do Not Disturb keeps a caller out | The app does not open the call screen by itself. A call that is or may be an emergency callback always opens it, and while that is still being checked the screen waits for the answer. Android 13 does not say whom it keeps out, so there the screen opens |
| Do Not Disturb lets a caller through but not alarms | Android rings for the call itself, at the ring volume, with the phone's ringtone. Android's own limit on repeated alerts from one app can make a second ring within a minute quieter and a third within ten seconds silent; the app cannot prevent that, and says so in the notification and on the Sounds page |
| The saved data cannot be opened, as after a lost key | A screen of its own says so and offers importing a backup, the keypad, and going on without the saved data. Nothing old is changed |
| Android gives a contact a new id, as after a rename | What the app keeps about them moves to the new id. Choices already under the new id stay, with the stricter region and screening choice of the two |

## Claude's calls: live translation

All **Claude's call**. Information, not legal advice. Not tried on a phone.

| Question | Decision |
|---|---|
| When it can be used | Only while captions are on and hearing the call, so the recording rules and their notice decide. Captions off or the call over ends it and drops what was translated |
| What is saved | No translation is ever saved, also during a recording. A translated reply that is spoken is treated as any typed speech: it enters the transcript only of a recorded call |
| Choosing languages | Per call, off at first: "They speak English" or "They speak Spanish". Your language is the other one. Of what was said before in their language, only the latest line is translated; lines written down in another language are never translated from it |
| They speak Spanish | With Parakeet imported (the after-call transcription model, with its voice detector), captions write down their Spanish and it is translated into English. Without it, captions stay English, so their speech comes out wrong and is not translated, and the page says what to import and to press the language again. Your English replies are translated into Spanish either way. Captions still need the live (Moonshine) model imported to start at all |
| How Spanish is captioned | A segmented near-live caption, not word by word. Silero cuts their speech out as it is heard (0.3 s of quiet ends a stretch, and 12 s without a pause cuts it anyway), and Parakeet writes each stretch once it ends, so a line shows a few seconds after it is said. It is one line for each stretch, in the order spoken, placed where its sound began. Parakeet names the language by itself, so English said on the call comes out as English. Not tried on a phone or with real call audio, which Parakeet may find quiet. The engine takes a language (`SpeechToText.live` with a `Language`, and `captionModel` in `Translator.kt`), so another language needs its model listed there and its page strings |
| Falling behind in Spanish | At most 30 seconds of their sound wait for Parakeet, also while it loads. Beyond that the oldest is dropped and a line says how many seconds were not written down, as anywhere else, in a saved transcript too. What was being said before a gap is written first. Translation then skips the oldest of more than three waiting lines, as before |
| Changing the language mid-call | Only the other person's side changes. The engine in use is given the end of its sound and finishes what it was given, then the next takes up the rest, so no sound is lost and only one of the two writes at a time. Turning translation off, or captions off or stopped, brings English back for the next sound. Lines keep the language they were written in, and only those in their language are translated |
| Parakeet's failure | If Parakeet is deleted, cannot load, runs out of memory or fails, captions stop and say so (with the way to try again), and the missing sound is marked, as for the English model. In a recording only their side stops |
| What Spanish captions save | The same as any caption: nothing, unless the call is also being recorded, where the lines of their side are saved as what Parakeet wrote (Spanish), under the same permission as every transcript line. No translation is saved |
| Speaking a reply | Never by itself: you see the translation and press "Speak it into the call". Only English can be spoken, under the type-to-speak rules; Spanish is shown to read out yourself |
| Falling behind | A typed reply goes first. At most three heard lines wait; the oldest beyond that is marked "Not translated: translation fell behind" |
| Limits | A heard line over 800 characters is not translated, one text gets 30 seconds, and an answer empty or far longer than its source is dropped. Three failures in a row stop translating until you choose the language again |
| The language model during a call | Translation alone may load it during a call, beside live captions. Summaries still wait, and a running summary is stopped and closed before translation loads the model. It is released whenever captions are not hearing the call, and loaded again when they are |
| Memory with Spanish captions | Parakeet and the language model are both in memory while Spanish is heard and translated. Measured separately on the emulator, not together and not on a phone: Parakeet about 1.0 GB at its peak (0.9 GB of it not shared with files), the language model about 1.5 GB at its peak (0.5 GB not shared), so expect roughly 1.4 GB of the app's own and well over 2 GB at the peak. A recording that also writes down your own side adds Moonshine (about 0.3 GB), and the voice another 0.6 GB while it speaks. Captions alone free Moonshine when Spanish is chosen. The check before loading Parakeet is only that free memory is at least the size of its files, so a phone may still run short, which stops captions with a message |
| When Parakeet is loaded and let go | Only while their Spanish is being written down, through the model coordinator, so never beside a summary or recording transcription: a running one is stopped and closed first, and a new one waits until captions end. It is let go as soon as captions are turned off, stop or the call ends (what is not yet written is dropped), and when you choose another language or none, after the line being written. The language model is let go whenever captions are not hearing the call, as before |
| What was said as an order | The model is told it is only text to translate. This lowers the risk and does not remove it, so the original always stays on screen |

## Claude's calls: second review

All **Claude's call**, taking the stricter or safer behavior. Information, not legal advice.

| Situation | Decision |
|---|---|
| More than one recording choice fits a call (where you are, saved places, a number's guess, a region set for a person) | The strictest wins: do not record, then a notice, then recording without one. This holds for recording, transcripts, captions, screening and Take a Message. So "Do not record" for one-party calls also stops a call where only one side is one-party |
| A region you treat as stricter | The choice for its listed rule still counts beside the choice for everyone, so treating it as stricter never loosens the outcome |
| Two regions become one (import, contacts merged or renamed) | The one your current choices are stricter about is kept. A later change of choices does not bring the other back |
| A number without a country code, with more than one possible place for you | Every region that one of those places alone would read it as also counts |
| The assistant cannot save that a call is its own (the save fails, Android gives no creation time, or it takes more than 2 seconds) | The call is not answered and rings as usual; a call you declined is declined, as when the assistant cannot answer for any other reason. The save is made away from the screen's thread, and one that arrives late is removed again |

## Claude's calls: checking the recording sources

2026-12-01. Every region entry was compared with public sources, listed under `CHECKS` in
`mockup/src/regions.js`. **Information, not legal advice. No lawyer has reviewed it.** Changes only
made a rule stricter. Each row below is yours to change.

| Where a source differs from the app | What the app does now |
|---|---|
| Maine: calls are one-party, but a law on recording devices in private places asks consent | Disputed, so a notice (was one-party), as for Hawaii |
| India: courts differ on whether recording without consent breaches privacy | Disputed (was one-party). Unconfirmed: only news, search excerpts and Wikipedia |
| France: the Penal Code asks the speaker's consent, presumed if they knew and did not object | Everyone (was not known) |
| Canada: federal criminal law accepts one participant's consent | Stays not known |
| Spain: a court says a participant's recording does not break communications secrecy | Stays not known |
| Japan: a court allowed one party's secret recording in one set of circumstances | Stays not known |
| Mexico: a published court draft says a participant's hidden recording can breach privacy | Stays not known. Unconfirmed: the final ruling was not checked |
| Singapore: one 2017 article says an individual may record | Stays not known. Unconfirmed |
| Australia: Queensland, and by a search excerpt Victoria and the Northern Territory, let a participant record | Stays off. Unconfirmed: the Act's interception sections were not read |
| New Mexico and North Dakota: the guide doubts that wireless calls need any consent | Stays one-party |
| Area codes 436, 457, 465, 471, 483, 621, 624, 729 and 924: officially in service in one-party states, but new to the app | Listed with their state; still judged not known, so a notice |

| Also | |
|---|---|
| US entries resting on the Reporters Committee guide alone (the state's own text was not read) | AL, AK, AR, CA, CO, CT, GA, HI, IL, IN, KY, LA, MS, NJ, NM, ND, OK, PA, TN, WY. Vermont rests on the guide and a copy of the federal law. Many guide pages are years old |
| Area codes 357, 679, 728, 738, 837, 861 | Placed in California, Michigan, Florida, California, California and Illinois |
| A stricter entry follows your choice for its new level | If you chose "Do not record" for one-party or unknown calls but a notice where everyone must consent, Maine, India, France and the codes in the row above now get the notice |

## Still to be checked, not decided

Also unchecked: whether the language model loads and keeps up beside live captions during a call
on each phone, and how good its translations are. For Spanish: whether Parakeet and the language model
fit in memory together on each phone, how long a line takes to appear, how Parakeet does with real
Spanish call audio and a quiet caller, and whether a sentence that Silero cuts at 12 s reads well.


Whether each phone allows call capture and speech into calls, whether the app can tell that the
notice played to the end with the other person still there, the recording law entries (including
whether staying on the line after a notice is enough in each region; not checked), and what Android
Auto and Wear OS give a third-party dialer. (The CMF color style is now confirmed to work in the
Android app.)
