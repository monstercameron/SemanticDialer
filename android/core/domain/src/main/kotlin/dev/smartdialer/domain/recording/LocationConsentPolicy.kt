package dev.smartdialer.domain.recording

import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentBasis
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.ConsentSide
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode

/**
 * The rules by location: the strictest of where the user is, the guess from each number, and any
 * region the user set for a person.
 *
 * Recording is off, in this order, for an emergency call, anything unreadable, a never-record place,
 * and any side in [RECORDING_OFF_COUNTRIES]. Otherwise every side brings the user's choice for its
 * rule, and the strictest of those choices applies: not recording, then a notice, then recording
 * without one. Only calls with every side one-party may go without a notice, and a notice that cannot
 * be spoken means no recording.
 *
 * Adding a side, or treating a region as stricter, never loosens the outcome.
 */
class LocationConsentPolicy : ConsentPolicy {
    override fun evaluate(input: ConsentInput): ConsentDecision {
        val settings = (input.settings as? Reading.Value)?.value
        val whereabouts = (input.whereabouts as? Reading.Value)?.value
        // Without settings the regions to treat as stricter are not known, but then nothing is recorded.
        val stricter = settings?.stricterRegions.orEmpty()
        fun side(basis: ConsentBasis, region: RegionCode?) = ConsentSide(basis, region, ruleOf(region, stricter))

        val sides = buildList {
            val yours = whereabouts?.let { here -> here.places.map { it.region } + listOfNotNull(here.region) }
                .orEmpty()
                .ifEmpty { listOf(null) }
            yours.distinct().forEach { add(side(ConsentBasis.YourPlace, it)) }
            if (input.others.isEmpty()) add(side(ConsentBasis.TheirNumber, null))
            for (other in input.others) {
                val number = (other.party as? Party.Known)?.number
                val guess = number?.let { RecordingRegions.guessFromNumber(it.raw, yours) }
                add(side(ConsentBasis.TheirNumber, guess))
                // A number without a country code is read by where the user is. One more place the
                // user may be must not take away what another of them says about it by itself.
                if (number != null) {
                    yours.filterNotNull()
                        .mapNotNull { RecordingRegions.guessFromNumber(number.raw, listOf(it)) }
                        .filter { it != guess }
                        .distinct()
                        .forEach { add(side(ConsentBasis.TheirNumber, it)) }
                }
                val set = (other.setRegion as? Reading.Value)?.value
                if (set != null) add(side(ConsentBasis.TheirSetRegion, set))
            }
        }
        val level = when {
            sides.any { it.rule == ConsentRule.All || it.rule == ConsentRule.Mixed } -> ConsentRule.All
            sides.any { it.rule == ConsentRule.Unknown } -> ConsentRule.Unknown
            else -> ConsentRule.One
        }
        fun off(reason: ConsentReason) = ConsentDecision(level, sides, ConsentAction.Off, reason)

        if (input.emergency) return off(ConsentReason.EmergencyCall)
        if (settings == null || whereabouts == null || input.others.any { it.setRegion is Reading.Unreadable }) {
            return off(ConsentReason.Unreadable)
        }
        whereabouts.places.firstOrNull { it.neverRecord }?.let { return off(ConsentReason.NeverRecordPlace(it)) }
        sides.mapNotNull { it.region }.firstOrNull(::isRecordingOff)
            ?.let { return off(ConsentReason.RecordingOffRegion(it)) }

        val applying = sides.flatMap { settings.rulesFitting(it.region) }.toSet()
        val strictest = applying.maxOf(settings::choiceFor)
        // The assistant's opening gives the notice, and silence is only for calls that are one-party.
        val needsNotice = level != ConsentRule.One || input.occasion != NoticeOccasion.Recording
        val action = if (strictest == ConsentAction.Quiet && needsNotice) ConsentAction.Announce else strictest
        if (action == ConsentAction.Announce && !input.canSpeakNotice) return off(ConsentReason.CannotSpeakNotice)

        // Where the choice is not to record, the reason names a rule that this was chosen for.
        val deciding = if (action == ConsentAction.Off) {
            REASON_ORDER.first { it in applying && settings.choiceFor(it) == ConsentAction.Off }
        } else {
            level
        }
        val reason = when {
            deciding == ConsentRule.All -> ConsentReason.SomeoneNeedsEveryone
            deciding == ConsentRule.Unknown -> ConsentReason.SomeoneUnknown
            level == ConsentRule.One -> ConsentReason.EveryoneOneParty
            else -> ConsentReason.SomeoneOneParty
        }
        return ConsentDecision(level, sides, action, reason)
    }

    private fun ruleOf(code: RegionCode?, stricter: Set<RegionCode>): ConsentRule {
        val region = RecordingRegions.byCode(code) ?: return ConsentRule.Unknown
        return if (region.code in stricter) ConsentRule.All else region.rule
    }

    private fun isRecordingOff(region: RegionCode): Boolean =
        RecordingRegions.countryOf(region) in RECORDING_OFF_COUNTRIES

    private companion object {
        /** Which rule is named when "do not record" was chosen for more than one that applies. */
        val REASON_ORDER = listOf(ConsentRule.All, ConsentRule.Unknown, ConsentRule.One)
    }
}

/**
 * The rules whose choices fit a side in [region]: its listed one and, where the user treats it as
 * stricter, everyone's as well. Disputed counts as everyone.
 */
internal fun RecordingRuleSettings.rulesFitting(region: RegionCode?): List<ConsentRule> {
    val listed = RecordingRegions.byCode(region)?.rule ?: ConsentRule.Unknown
    val group = if (listed == ConsentRule.Mixed) ConsentRule.All else listed
    val stricter = RecordingRegions.byCode(region)?.code in stricterRegions
    return if (stricter) listOf(group, ConsentRule.All) else listOf(group)
}

/** The user's choice for [rule]. */
internal fun RecordingRuleSettings.choiceFor(rule: ConsentRule): ConsentAction = when (rule) {
    ConsentRule.One -> oneParty
    ConsentRule.Unknown -> unknown
    ConsentRule.All, ConsentRule.Mixed -> everyone
}
