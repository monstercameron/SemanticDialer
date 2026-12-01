// Where a page is, what it is about and whose data it shows (ARCHITECTURE.md sections 4 and 7).

package dev.smartdialer.ui.nav

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RuleId

/** The pages shown while a call lasts. */
private val duringCallPages = setOf(
    Page.Incoming,
    Page.IncomingPortrait,
    Page.Screening,
    Page.InCall,
    Page.InCallKeypad,
    Page.LiveTranscript,
    Page.TwoCalls,
)

/**
 * A page and its typed arguments. A page that takes arguments has its own class; every other page
 * is [Plain]. A null argument means what its class says, usually that nothing was chosen, as when
 * a detail pane opens beside its list. [of] gives any page without arguments.
 */
@Immutable
sealed interface Destination {
    /** The page this leads to. */
    val page: Page

    /** A page that takes no arguments. */
    data class Plain(override val page: Page) : Destination {
        init {
            require(takesNoArguments(page)) { "$page takes arguments: use its own destination." }
        }
    }

    /**
     * The keypad, with a [number] another app asked to dial. It is to be taken once: after reading
     * it, call `navigator.replace(Destination.Keypad())`.
     */
    data class Keypad(val number: PhoneNumber? = null) : Destination {
        override val page get() = Page.Keypad
    }

    /** The page of one person. */
    data class Contact(val person: PersonId? = null) : Destination {
        override val page get() = Page.Contact
    }

    /** The call history with one person. */
    data class History(val person: PersonId? = null) : Destination {
        override val page get() = Page.History
    }

    /** The editor of the portrait of [person]. */
    data class PortraitEditor(val person: PersonId? = null) : Destination {
        override val page get() = Page.PortraitEditor
    }

    /** The ringtone and vibration of [person]. */
    data class ContactSound(val person: PersonId? = null) : Destination {
        override val page get() = Page.ContactSound
    }

    /** The ringtone picker for [person], or for everyone when null. */
    data class Ringtones(val person: PersonId? = null) : Destination {
        override val page get() = Page.Ringtones
    }

    /** The vibration melodies for [person], or for everyone when null. */
    data class Vibration(val person: PersonId? = null) : Destination {
        override val page get() = Page.Vibration
    }

    /** The editor of one melody, or of a new one when [pattern] is null. */
    data class VibrationEditor(val pattern: PatternId? = null) : Destination {
        override val page get() = Page.VibrationEditor
    }

    /** The editor of one place, or of a new one when [place] is null. */
    data class PlaceEditor(val place: PlaceId? = null) : Destination {
        override val page get() = Page.PlaceEditor
    }

    /** The recording rules, with the call with [person] worked through. */
    data class RecordingRules(val person: PersonId? = null) : Destination {
        override val page get() = Page.RecordingRules
    }

    /** The editor of one blocking rule, or of a new one when [rule] is null. */
    data class Rule(val rule: RuleId? = null) : Destination {
        override val page get() = Page.Rule
    }

    /** One voice message. */
    data class Message(val message: MessageId? = null) : Destination {
        override val page get() = Page.Message
    }

    /** The notes, transcript and recording of one call. */
    data class CallNotes(val call: CallId? = null) : Destination {
        override val page get() = Page.CallNotes
    }

    /** What is left after [call]. */
    data class AfterCall(val call: CallId? = null) : Destination {
        override val page get() = Page.AfterCall
    }

    /**
     * A page shown while a call lasts. [call] names a call of the page's telecom gateway; [person]
     * says who a preview is about when there is no such call.
     */
    data class DuringCall(override val page: Page, val person: PersonId? = null, val call: CallId? = null) :
        Destination {
        init {
            require(page in duringCallPages) { "$page is not shown during a call." }
        }
    }

    companion object {
        /** [page] with no arguments. */
        fun of(page: Page): Destination = when (page) {
            Page.Keypad -> Keypad()

            Page.Contact -> Contact()

            Page.History -> History()

            Page.PortraitEditor -> PortraitEditor()

            Page.ContactSound -> ContactSound()

            Page.Ringtones -> Ringtones()

            Page.Vibration -> Vibration()

            Page.VibrationEditor -> VibrationEditor()

            Page.PlaceEditor -> PlaceEditor()

            Page.RecordingRules -> RecordingRules()

            Page.Rule -> Rule()

            Page.Message -> Message()

            Page.CallNotes -> CallNotes()

            Page.AfterCall -> AfterCall()

            Page.Incoming, Page.IncomingPortrait, Page.Screening, Page.InCall, Page.InCallKeypad,
            Page.LiveTranscript, Page.TwoCalls,
            -> DuringCall(page)

            Page.Home, Page.Search, Page.Contacts, Page.Portraits, Page.Sounds, Page.Places, Page.Messages,
            Page.Recordings, Page.Setup, Page.Settings, Page.Blocking, Page.ScreeningSettings, Page.TakeMessage,
            Page.RecordingSettings, Page.OfflineData, Page.Gestures, Page.Appearance,
            -> Plain(page)
        }

        private fun takesNoArguments(page: Page): Boolean = when (page) {
            Page.Home, Page.Search, Page.Contacts, Page.Portraits, Page.Sounds, Page.Places, Page.Messages,
            Page.Recordings, Page.Setup, Page.Settings, Page.Blocking, Page.ScreeningSettings, Page.TakeMessage,
            Page.RecordingSettings, Page.OfflineData, Page.Gestures, Page.Appearance,
            -> true

            else -> false
        }
    }
}

/** One entry of the back stack: a [destination] and whose data it shows. */
@Immutable
data class Route(val destination: Destination, val origin: DataOrigin) {
    /** The page of [destination]. */
    val page: Page get() = destination.page

    /**
     * Tells this route from every other, for keying a `ViewModel` or saved state, so that one
     * person's page, or a sample preview, never reuses another's. It can hold a name or a number,
     * so do not log or store it.
     */
    val key: String get() = "$origin/$destination"
}
