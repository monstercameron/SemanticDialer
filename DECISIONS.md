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
  Screening and Take a Message follow the same rules. No clear yes counts as no.
- Unavailable features pause and explain. No loudspeaker workaround.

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
| Recording rules | Default | Ask, record after a yes, for everyone-consent and unknown. One-party follows your recording settings |

## Claude's calls: during calls

| Page | Question | Decision |
|---|---|---|
| Incoming | Answer style | Swipe; single tap as an option. Screen is the first button |
| Incoming with portrait | Extra buttons for contacts | Show them, so every incoming call works the same |
| Screening | Reply buttons | The four drawn, plus Report spam |
| In call | Layout | Four across, all eight controls visible |
| Keypad and audio | Split sheets | Keep one |
| Live transcript | Open automatically | Only when tapped |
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
| Take a message | Greetings | One for everyone and an optional one for contacts |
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
| Consent notice | You say it yourself until speech into calls is proven |
| Recording retention | Keep until you delete. The mockup's 30-day default goes |
| Import | Ask each time, with merge preselected over replace |
| Phone order | OnePlus 15, then Fold 8, then RedMagic 12 Pro |
| Oldest Android supported | Android 13, where the call-audio features begin |
| Watch | Not known. Decide when watch support is reached |

## Still to be checked, not decided

Whether each phone allows call capture and speech into calls, the recording law entries, and what
Android Auto and Wear OS give a third-party dialer. (The CMF color style is now confirmed to work
in the Android app.)
