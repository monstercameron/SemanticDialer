import { Contact, Contacts, History, Home, Keypad, Search } from './screens/main.jsx'
import { CallCard, Portraits } from './screens/portraits.jsx'
import { ContactSound, Ringtones, Sounds, Vibration, VibrationEditor } from './screens/sound.jsx'
import { Ended, InCall, InCallKeypad, Incoming, IncomingCard, Multi, Notifications, Screening, Transcript } from './screens/calls.jsx'
import { Inbox, Message, Recordings } from './screens/records.jsx'
import { CallNotes } from './screens/notes.jsx'
import { Compliance, PlaceEditor, Places } from './screens/places.jsx'
import { Appearance, Blocking, Car, Gestures, Greetings, Offline, RecordingSettings, Rule, ScreeningSettings, Settings, Setup, Watch } from './screens/settings.jsx'

// The list of pages. Add, remove or reorder pages here.
const page = (id, title, Screen, phase, features, purpose, question) =>
  ({ id, title, Screen, phase, features, purpose, question })

export const groups = [
  {
    name: 'Everyday',
    pages: [
      page('home', 'Home', Home, '1', 'F001 F002 F005', 'Favorites and recent calls in one place.', 'Favorites as a scrolling row or a grid? Is the Shizuku banner too loud here?'),
      page('keypad', 'Keypad', Keypad, '1', 'F003 F004', 'Dial a number; matching contacts appear as you type.', 'Should the app open here or on Home?'),
      page('search', 'Search', Search, '1', 'F004', 'Find a contact by name.', 'Should search also cover transcripts and notes?'),
      page('contacts', 'Contacts', Contacts, '1', 'F007', 'All contacts, A to Z.', 'Own contacts tab in the bottom bar, or stay behind the menu button?'),
      page('contact', 'Contact', Contact, '1', 'F007 F010 F018 F030', 'One person, with their call, record and screening choices.', 'Which per-contact settings do you need?'),
      page('history', 'Call history', History, '1', 'F001 F002', 'Every call with one number.', 'Should recordings and messages show inline here?'),
      page('portraits', 'Portraits', Portraits, '1', 'F030 F031', 'Everyone’s portraits in one place.', 'Should groups, such as family, be able to share one?'),
      page('callcard', 'Portrait editor', CallCard, '1', 'F030 F031', 'Give a person a photo, GIF or video, and frame it.', 'Do you want to trim videos here, or pick the starting moment?'),
    ],
  },
  {
    name: 'Sound and vibration',
    pages: [
      page('sounds', 'Sounds and vibration', Sounds, '1', 'F120 F121', 'Ring mode, shared ringtone and vibration, and who differs.', 'Do you need different settings by time of day?'),
      page('contact-sound', 'Sound for one person', ContactSound, '1', 'F121', 'Ring, vibrate or stay silent for one person.', 'Should some people break through silent mode?'),
      page('ringtones', 'Ringtone picker', Ringtones, '1', 'F120', 'Built-in tones or your own audio.', 'Do you want to trim the end as well as pick the start?'),
      page('vibration', 'Vibration melodies', Vibration, '1', 'F122', 'Pick, copy and manage melodies.', 'Which ready-made melodies would you add?'),
      page('vibration-editor', 'Melody editor', VibrationEditor, '1', 'F122', 'Draw a rhythm, tap it, or follow the ringtone.', 'Is drawing or tapping more natural for you?'),
    ],
  },
  {
    name: 'Places and recording rules',
    pages: [
      page('places', 'Places and tags', Places, '1', 'F123', 'Saved places that tag your calls.', 'Which places and tags do you want?'),
      page('place', 'Place editor', PlaceEditor, '1', 'F123 F124', 'Name, region, tag, size and a never-record switch.', 'Should a place also change ringing or screening?'),
      page('compliance', 'Recording rules', Compliance, '3', 'F124', 'What recording is allowed to do, by where each end of the call is.', 'Is “ask, record after a yes” the right default?'),
    ],
  },
  {
    name: 'During a call',
    pages: [
      page('incoming', 'Incoming call', Incoming, '1', 'F032 F033 F054 F071', 'Ringing: answer, decline, screen, take a message.', 'Swipe or single tap by default? Is “Screen” prominent enough?'),
      page('incoming-card', 'Incoming with portrait', IncomingCard, '1', 'F030', 'Ringing from a person with a portrait.', 'Should the three extra buttons show for contacts?'),
      page('screening', 'Screening', Screening, '4', 'F070 F071 F072', 'The assistant talks to the caller while you read along.', 'Which reply buttons do you want?'),
      page('incall', 'In call', InCall, '1', 'F011 F013 F018 F079', 'Main controls during a call.', 'Four small buttons across, or large pills? Which controls can move into a menu?'),
      page('incall-keypad', 'In-call keypad and audio', InCallKeypad, '1', 'F013', 'Send tones and pick the audio output.', 'Split these into two separate sheets?'),
      page('transcript', 'Live transcript', Transcript, '3', 'F081 F086', 'Read the call as text; type to speak.', 'Show this automatically, or only when tapped?'),
      page('multi', 'Two calls', Multi, '1', 'F011 F012', 'Hold, swap and merge.', 'Anything missing for conference calls?'),
      page('ended', 'After the call', Ended, '3', 'F018 F083', 'Summary, next steps and a note.', 'Show after every recorded call, or just notify?'),
      page('notifications', 'Notifications', Notifications, '1', 'F001 F070 F073', 'Incoming call banner and assistant alerts. Android draws the real frame.', 'Which events deserve a notification?'),
    ],
  },
  {
    name: 'Messages and recordings',
    pages: [
      page('inbox', 'Messages', Inbox, '4', 'F072 F073 F090 F091', 'Messages taken on the phone, screened calls and voicemail.', 'Is this the right third tab, with Recordings inside it?'),
      page('message', 'Message detail', Message, '4', 'F073', 'Play and read one message.', 'Which actions matter most?'),
      page('recordings', 'Recordings', Recordings, '3', 'F079 F082', 'All recordings, searchable.', 'Give recordings their own tab?'),
      page('recording', 'Call notes', CallNotes, '3', 'F018 F082 F083', 'Audio, summary, next steps, your notes and a searchable transcript.', 'What is missing, and what would you remove?'),
    ],
  },
  {
    name: 'Settings and setup',
    pages: [
      page('setup', 'Setup', Setup, '0', 'F102', 'Permissions, Shizuku and models. Calls work without the assistant.', 'One checklist, or a step-by-step wizard?'),
      page('settings', 'Settings', Settings, '1', 'F102', 'Entry point for all settings.', 'Is this grouping right?'),
      page('blocking', 'Spam and blocking', Blocking, '2', 'F053 F060 F061 F062', 'Spam handling and the ordered rule list.', 'Should rules be reorderable?'),
      page('rule', 'Rule editor', Rule, '2', 'F063 F065', 'Condition, time and action.', 'Any condition or action missing?'),
      page('screening-settings', 'Screening settings', ScreeningSettings, '4', 'F070 F072', 'When and how the assistant answers.', 'What should happen to unknown callers by default?'),
      page('greetings', 'Take a message', Greetings, '4', 'F073 F074', 'When to answer and what to say.', 'How many greetings do you want?'),
      page('recording-settings', 'Recording settings', RecordingSettings, '3', 'F080 F082 F083', 'Automatic rules, caller notice and cleanup.', 'Should the caller notice be impossible to turn off?'),
      page('offline', 'Offline data', Offline, '2', 'F057 F102', 'Import models and number lists.', 'Is manual import acceptable, or do you want a separate updater app?'),
      page('gestures', 'Gestures', Gestures, '1', 'F033 F034', 'Motion and answer style.', 'Which gestures besides flip to silence?'),
      page('appearance', 'Appearance', Appearance, '1', 'F110 F111', 'Theme, color and layout choices.', 'Follow the system wallpaper colors?'),
    ],
  },
  {
    name: 'Watch and car',
    pages: [
      page('watch', 'Watch', Watch, '5', 'F113', 'Concept for call controls on a watch.', 'Which watch do you use?'),
      page('car', 'Car', Car, '5', 'F114', 'Concept for the car display.', 'Do you need more than answer and decline?'),
    ],
  },
]

export const pages = groups.flatMap((g) => g.pages)
