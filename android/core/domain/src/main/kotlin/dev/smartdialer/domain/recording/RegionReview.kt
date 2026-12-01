// What each entry of the rules table was compared with. This records what was read and when. It is
// information, not legal advice, and no lawyer has reviewed it.
package dev.smartdialer.domain.recording

import java.time.LocalDate

/** What kind of page a check rests on, and how directly it was read. */
enum class SourceKind {
    /** A statute, ruling or regulator's page, read on its publisher's own site. */
    Official,

    /** The text of a law or ruling, read on another host. */
    Copy,

    /** The Reporters Committee for Freedom of the Press recording guide. */
    Guide,

    /** An article or encyclopedia. */
    Secondary,

    /** Only excerpts in search results were seen. */
    SearchExcerpt,
}

/** How the sources that were read compare with the rule the table lists. */
enum class ReviewStatus {
    /** A source that was read supports the listed rule. */
    Confirmed,

    /** A source that was read is looser than the listed rule, which stays until the owner says otherwise. */
    HeldStricter,

    /** Nothing solid enough was read. Such an entry is never one-party. */
    Unconfirmed,
}

/** One source, the day it was read, and what it says in the app's own words. */
data class SourceCheck(
    val kind: SourceKind,
    val read: LocalDate,
    val citation: String,
    val url: String,
    val note: String,
)

data class RegionReview(val status: ReviewStatus, val checks: List<SourceCheck>)
