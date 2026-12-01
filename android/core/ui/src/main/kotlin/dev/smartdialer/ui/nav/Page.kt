package dev.smartdialer.ui.nav

import androidx.annotation.StringRes
import dev.smartdialer.ui.R

/** Which feature module draws a page. */
enum class Area { Everyday, Portraits, Sound, Places, Calls, Records, Settings }

/**
 * Every designed page. The mockup (mockup/src/pages.js) is the design reference.
 *
 * Show [titleRes], which follows the phone's language. [title] is the English name, kept for the
 * review tools; do not show it to users, compare it or store it.
 */
enum class Page(val title: String, val area: Area, @param:StringRes val titleRes: Int) {
    Home("Home", Area.Everyday, R.string.ui_page_home_title),
    Keypad("Keypad", Area.Everyday, R.string.ui_page_keypad_title),
    Search("Search", Area.Everyday, R.string.ui_page_search_title),
    Contacts("Contacts", Area.Everyday, R.string.ui_page_contacts_title),
    Contact("Contact", Area.Everyday, R.string.ui_page_contact_title),
    History("Call history", Area.Everyday, R.string.ui_page_history_title),
    Portraits("Portraits", Area.Portraits, R.string.ui_page_portraits_title),
    PortraitEditor("Portrait editor", Area.Portraits, R.string.ui_page_portrait_editor_title),
    Sounds("Sounds and vibration", Area.Sound, R.string.ui_page_sounds_title),
    ContactSound("Sound for one person", Area.Sound, R.string.ui_page_contact_sound_title),
    Ringtones("Ringtone picker", Area.Sound, R.string.ui_page_ringtones_title),
    Vibration("Vibration melodies", Area.Sound, R.string.ui_page_vibration_title),
    VibrationEditor("Melody editor", Area.Sound, R.string.ui_page_vibration_editor_title),
    Places("Places and tags", Area.Places, R.string.ui_page_places_title),
    PlaceEditor("Place editor", Area.Places, R.string.ui_page_place_editor_title),
    RecordingRules("Recording rules", Area.Places, R.string.ui_page_recording_rules_title),
    Incoming("Incoming call", Area.Calls, R.string.ui_page_incoming_title),
    IncomingPortrait("Incoming with portrait", Area.Calls, R.string.ui_page_incoming_portrait_title),
    Screening("Screening", Area.Calls, R.string.ui_page_screening_title),
    InCall("In call", Area.Calls, R.string.ui_page_in_call_title),
    InCallKeypad("In-call keypad and audio", Area.Calls, R.string.ui_page_in_call_keypad_title),
    LiveTranscript("Live transcript", Area.Calls, R.string.ui_page_live_transcript_title),
    TwoCalls("Two calls", Area.Calls, R.string.ui_page_two_calls_title),
    AfterCall("After the call", Area.Calls, R.string.ui_page_after_call_title),
    Messages("Messages", Area.Records, R.string.ui_page_messages_title),
    Message("Message", Area.Records, R.string.ui_page_message_title),
    Recordings("Recordings", Area.Records, R.string.ui_page_recordings_title),
    CallNotes("Call notes", Area.Records, R.string.ui_page_call_notes_title),
    Setup("Setup", Area.Settings, R.string.ui_page_setup_title),
    Settings("Settings", Area.Settings, R.string.ui_page_settings_title),
    Blocking("Spam and blocking", Area.Settings, R.string.ui_page_blocking_title),
    Rule("Rule editor", Area.Settings, R.string.ui_page_rule_title),
    ScreeningSettings("Call screening", Area.Settings, R.string.ui_page_screening_settings_title),
    TakeMessage("Take a message", Area.Settings, R.string.ui_page_take_message_title),
    RecordingSettings("Call recording", Area.Settings, R.string.ui_page_recording_settings_title),
    OfflineData("Offline data", Area.Settings, R.string.ui_page_offline_data_title),
    Gestures("Gestures", Area.Settings, R.string.ui_page_gestures_title),
    Appearance("Appearance", Area.Settings, R.string.ui_page_appearance_title),
}
