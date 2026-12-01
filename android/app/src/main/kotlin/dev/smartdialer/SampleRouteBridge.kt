package dev.smartdialer

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.nav.RouteBridge

// How data:sample names the things AppState knows by a plain key.
private const val MESSAGE_KEY = "message-"
private const val RULE_KEY = "rule-"

/**
 * Keeps routes and the old shared "which one" choices of [AppState] in step, while some screens
 * still read those. The ids are the ones the sample repositories give. AppState holds only sample
 * data, so routes of real data neither read nor write it. Delete this with AppState (wave 7).
 */
internal class SampleRouteBridge(state: () -> AppState) : RouteBridge {
    /** Asked for by the first sample route only: making it reads from disk. */
    private val app by lazy(state)

    override fun destination(page: Page, origin: DataOrigin): Destination {
        if (origin != DataOrigin.Sample) return Destination.of(page)
        return when (page) {
            Page.Keypad -> Destination.Keypad(app.dialRequest?.let(::PhoneNumber))

            Page.Contact -> Destination.Contact(person(app.person))

            Page.History -> Destination.History(person(app.person))

            Page.PortraitEditor -> Destination.PortraitEditor(person(app.person))

            Page.ContactSound -> Destination.ContactSound(person(app.person))

            Page.Ringtones -> Destination.Ringtones(app.soundTarget?.let(::person))

            Page.Vibration -> Destination.Vibration(app.soundTarget?.let(::person))

            Page.VibrationEditor -> Destination.VibrationEditor(app.patternId?.let(::patternId))

            Page.PlaceEditor -> Destination.PlaceEditor(app.placeId?.let { PlaceId(sample(it)) })

            Page.RecordingRules -> Destination.RecordingRules(person(app.person))

            Page.Rule -> Destination.Rule(app.settings.editingRuleId?.let { RuleId(sample("$RULE_KEY$it")) })

            // Only some people left a message; the screen picks one when this one did not.
            Page.Message -> Destination.Message(
                app.person.takeIf { name -> SampleData.messages.any { it.name == name } }
                    ?.let { MessageId(sample("$MESSAGE_KEY$it")) },
            )

            Page.CallNotes -> Destination.CallNotes(CallId(sample(app.callId)))

            Page.AfterCall -> Destination.AfterCall(app.endedCallId?.let { CallId(sample(it)) })

            Page.Incoming, Page.IncomingPortrait, Page.Screening, Page.InCall, Page.InCallKeypad,
            Page.LiveTranscript, Page.TwoCalls,
            -> Destination.DuringCall(page, person(app.person))

            else -> Destination.of(page)
        }
    }

    override fun apply(destination: Destination, origin: DataOrigin) {
        if (origin != DataOrigin.Sample) return
        // A null that only means "nothing chosen" leaves the old choice; one that means
        // "everyone" or "a new one" replaces it.
        when (destination) {
            is Destination.Plain -> Unit

            // A keypad without a number has taken it, so it is not given again.
            is Destination.Keypad -> app.dialRequest = destination.number?.raw

            is Destination.Contact -> choose(destination.person)

            is Destination.History -> choose(destination.person)

            is Destination.PortraitEditor -> choose(destination.person)

            is Destination.ContactSound -> choose(destination.person)

            is Destination.Ringtones -> app.soundTarget = destination.person?.let { key(it.value) }

            is Destination.Vibration -> app.soundTarget = destination.person?.let { key(it.value) }

            is Destination.VibrationEditor -> app.patternId = destination.pattern?.let { key(it.value) }

            is Destination.PlaceEditor -> app.placeId = destination.place?.let { key(it.value) }

            is Destination.RecordingRules -> choose(destination.person)

            is Destination.Rule -> app.settings.editingRuleId = destination.rule?.let(::ruleNumber)

            is Destination.Message -> destination.message?.let { id ->
                val name = key(id.value).removePrefix(MESSAGE_KEY)
                if (SampleData.messages.any { it.name == name }) app.person = name
            }

            is Destination.CallNotes -> destination.call?.let { app.callId = key(it.value) }

            is Destination.AfterCall -> destination.call?.let { app.endedCallId = key(it.value) }

            is Destination.DuringCall -> choose(destination.person)
        }
    }

    private fun choose(person: PersonId?) {
        if (person != null) app.person = key(person.value)
    }

    private fun ruleNumber(rule: RuleId): Int? = key(rule.value).removePrefix(RULE_KEY).toIntOrNull()

    private fun person(name: String) = PersonId(sample(name))

    // The built-in melodies are not sample data, so their ids have no prefix.
    private fun patternId(key: String) =
        PatternId(if (app.sounds.builtInPatterns.any { it.id == key }) key else sample(key))

    private fun sample(key: String) = SAMPLE_ID_PREFIX + key

    private fun key(id: String) = id.removePrefix(SAMPLE_ID_PREFIX)
}
