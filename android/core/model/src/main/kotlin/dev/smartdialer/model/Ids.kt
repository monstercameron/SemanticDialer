package dev.smartdialer.model

/** How every sample id starts. The real database rejects such ids. */
const val SAMPLE_ID_PREFIX = "sample:"

/** A person: a contact's lookup key, or the normalized number of someone who is not a contact. */
@JvmInline
value class PersonId(val value: String) {
    companion object {
        /** The id of someone known only by [number]. */
        fun ofNumber(number: PhoneNumber): PersonId = PersonId(number.normalized().raw)
    }
}

/** One call. Our own id, so that it survives Android trimming its call log. */
@JvmInline
value class CallId(val value: String)

/** A SIM or other account that calls can be placed with. */
@JvmInline
value class SimId(val value: String)

/** One output a call's sound can go to. */
@JvmInline
value class AudioRouteId(val value: String)

/** One recording of a call. */
@JvmInline
value class RecordingId(val value: String)

/** One line of a transcript. It stays the same when the line is corrected. */
@JvmInline
value class LineId(val value: String)

/** One next step in a call's notes. */
@JvmInline
value class StepId(val value: String)

/** One note tied to a moment in a call. */
@JvmInline
value class NoteId(val value: String)

/** One voice message. */
@JvmInline
value class MessageId(val value: String)

/** One blocking or screening rule. */
@JvmInline
value class RuleId(val value: String)

/** One saved place. */
@JvmInline
value class PlaceId(val value: String)

/** A state or country, written as in the recording rules table: `US-CA`, `DE`. */
@JvmInline
value class RegionCode(val value: String)

/** One ringtone. */
@JvmInline
value class ToneId(val value: String)

/** One vibration pattern. */
@JvmInline
value class PatternId(val value: String)

/** One speaking voice. */
@JvmInline
value class VoiceId(val value: String)

/** One imported model. */
@JvmInline
value class ModelId(val value: String)

/**
 * Names a file, such as a portrait photo or a recording. Only the data layer that issued it knows
 * what the text means.
 */
@JvmInline
value class FileRef(val value: String)
