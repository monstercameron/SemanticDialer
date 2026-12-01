package dev.smartdialer.model

import java.time.Duration
import java.time.YearMonth

/** Whose consent a region requires to record a call. [Mixed] means disputed. */
enum class ConsentRule { One, All, Mixed, Unknown }

/** What the app does about recording: no notice, a spoken notice first, or no recording. Strictest last. */
enum class ConsentAction { Quiet, Announce, Off }

/** One entry of the recording rules table. Information only, not legal advice. */
data class Region(
    val code: RegionCode,
    val name: String,
    val rule: ConsentRule,
    val note: String,
    val sourceUrl: String,
    /** How current the source says it is. */
    val sourceDate: YearMonth? = null,
)

/** How one region on a call was worked out. */
enum class ConsentBasis { YourPlace, TheirNumber, TheirSetRegion }

/** One region that was considered for a call. A null [region] means it was not known. */
data class ConsentSide(val basis: ConsentBasis, val region: RegionCode?, val rule: ConsentRule)

/** What the app was doing when it gave the notice. */
enum class NoticeOccasion { Recording, Screening, TakingMessage }

/** Why recording was allowed to start. It states what happened and never that anyone agreed. */
sealed interface ConsentRecord {
    /** When recording became allowed, measured from the start of the call. */
    val at: Duration

    /** The regions considered then. */
    val sides: List<ConsentSide>

    /**
     * The spoken notice finished and the other person was still on the line. Never made for a
     * notice that was cancelled or cut off.
     */
    data class NoticeGiven(
        override val at: Duration,
        val occasion: NoticeOccasion = NoticeOccasion.Recording,
        override val sides: List<ConsentSide> = emptyList(),
    ) : ConsentRecord

    /** Recording started without a notice because every side was listed as one-party. */
    data class NoNotice(override val at: Duration, override val sides: List<ConsentSide> = emptyList()) : ConsentRecord
}

/**
 * The user's recording choice for each outcome of the location rules. A notice cannot be turned off
 * where everyone must consent or a rule is unknown, so [ConsentAction.Quiet] is refused there.
 */
data class RecordingRuleSettings(
    /** Used when every side is one-party. */
    val oneParty: ConsentAction = ConsentAction.Quiet,
    /** Used when any side needs everyone's consent or is disputed. */
    val everyone: ConsentAction = ConsentAction.Announce,
    /** Used when a side's rule is not known. */
    val unknown: ConsentAction = ConsentAction.Announce,
    /** Regions the user wants treated as needing everyone's consent. */
    val stricterRegions: Set<RegionCode> = emptySet(),
) {
    init {
        require(everyone != ConsentAction.Quiet) { "Everyone-consent calls need a notice or no recording." }
        require(unknown != ConsentAction.Quiet) { "Calls with an unknown rule need a notice or no recording." }
    }
}
