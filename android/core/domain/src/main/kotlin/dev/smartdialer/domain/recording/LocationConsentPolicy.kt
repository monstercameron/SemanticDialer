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
 * and any side in [RECORDING_OFF_COUNTRIES]. Otherwise the user's choice for the strictest rule
 * applies, except that only calls with every side one-party may go without a notice, and a notice
 * that cannot be spoken means no recording.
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

        val action = actionFor(level, settings, input.occasion)
        if (action == ConsentAction.Announce && !input.canSpeakNotice) return off(ConsentReason.CannotSpeakNotice)
        val reason = when (level) {
            ConsentRule.One -> ConsentReason.EveryoneOneParty
            ConsentRule.Unknown -> ConsentReason.SomeoneUnknown
            else -> ConsentReason.SomeoneNeedsEveryone
        }
        return ConsentDecision(level, sides, action, reason)
    }

    private fun actionFor(
        level: ConsentRule,
        settings: RecordingRuleSettings,
        occasion: NoticeOccasion,
    ): ConsentAction {
        val chosen = when (level) {
            ConsentRule.One -> settings.oneParty
            ConsentRule.Unknown -> settings.unknown
            else -> settings.everyone
        }
        // The assistant's opening gives the notice, and silence is only for calls that are one-party.
        val needsNotice = level != ConsentRule.One || occasion != NoticeOccasion.Recording
        return if (chosen == ConsentAction.Quiet && needsNotice) ConsentAction.Announce else chosen
    }

    private fun ruleOf(code: RegionCode?, stricter: Set<RegionCode>): ConsentRule {
        val region = RecordingRegions.byCode(code) ?: return ConsentRule.Unknown
        return if (region.code in stricter) ConsentRule.All else region.rule
    }

    private fun isRecordingOff(region: RegionCode): Boolean =
        RecordingRegions.countryOf(region) in RECORDING_OFF_COUNTRIES
}
