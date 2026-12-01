package dev.smartdialer.domain.capability

/** Every feature that has its own switch: BUILD-LIST.md steps B1 to B23, in that order. */
enum class FeatureId {
    /** B1: real calls as the phone app. */
    Calls,

    /** B2: the tests of what a phone allows with call audio. */
    CallAudio,

    /** B3: recents, contacts, name search, favorites, SIM choice and speed dial. */
    Recents,

    /** B4: gestures and appearance. */
    Gestures,

    /** B5: portraits and typography. */
    Portraits,

    /** B6: ringtones and per-person ringing. */
    Ringtones,

    /** B7: vibration melodies. */
    Vibration,

    /** B8: blocking and rules. */
    Blocking,

    /** B9: spam lists and caller verification. */
    SpamLists,

    /** B10: places and call tags. */
    Places,

    /** B11: the export and import file. */
    Backup,

    /** B12: recording with location rules. */
    Recording,

    /** B13: transcripts. */
    Transcripts,

    /** B14: summaries and call notes. */
    Summaries,

    /** B15: Take a Message. */
    TakeMessage,

    /** B16: screening a call by hand. */
    ManualScreening,

    /** B17: automatic screening. */
    AutoScreening,

    /** B18: type-to-speak. */
    TypeToSpeak,

    /** B19: the backup check with recordings. */
    RecordingBackup,

    /** B20: watch and car. */
    WatchAndCar,

    /** B21: caller names from an imported list. */
    CallerNames,

    /** B22: visual voicemail. */
    VisualVoicemail,

    /** B23: translation. */
    Translation,
}
