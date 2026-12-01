// Whether the phone's own visual voicemail can be relied on. The app never fetches voicemail: a
// carrier or system app (a "source") puts it on the phone, and may not do so at all
// (docs/voicemail.md). Nothing here says it works unless a source says so itself.

package dev.smartdialer.domain.voicemail

import dev.smartdialer.model.SimId

/** How far a source has got in setting up voicemail. In order, the most hopeful first. */
enum class VoicemailSetup { Ready, SettingUp, CanBeSetUp, NotSetUp, Failed, TurnedOff, Unknown }

/** Something a source reports as wrong. */
enum class VoicemailProblem(
    /** Whether the list may be missing messages because of it. */
    val mayHideMessages: Boolean,
) {
    NoConnection(true),

    /** The carrier only delivers voicemail over mobile data, which is not available. */
    MobileDataNeeded(true),

    /** The carrier's server cannot be reached or answers with an error. */
    ServerError(true),

    /** The source has wrong settings or sign-in details. */
    BadSettings(true),

    /** The source may not hear of new messages. */
    NotificationsDown(true),

    /** Messages are waiting that are not in the list. */
    MessagesWaiting(true),

    MailboxFull(false),
}

/** What one source says about itself, for one SIM. */
data class VoicemailSource(
    /** The package name of the app that provides the voicemail. */
    val provider: String,
    val sim: SimId?,
    val setup: VoicemailSetup,
    val problems: Set<VoicemailProblem> = emptySet(),
    /** The address of the source's own settings page, if it gives one. */
    val settings: String? = null,
)

/** Why the phone's voicemail cannot be read or changed. */
sealed interface VoicemailBlock {
    /** Android shows voicemail to the default phone app. */
    data object NotDefaultPhoneApp : VoicemailBlock

    /** [permission], by its manifest name, was refused. */
    data class PermissionMissing(val permission: String) : VoicemailBlock

    /** Android did not answer, for example before the first unlock. */
    data object SystemError : VoicemailBlock

    /** Visual voicemail is switched off in the app. */
    data object NotEnabled : VoicemailBlock
}

/** What can be said about voicemail in the app. */
sealed interface VoicemailState {
    data class Blocked(val block: VoicemailBlock) : VoicemailState

    /**
     * Nothing on this phone has offered visual voicemail. The carrier may have none, or its app
     * may be missing or never set up. Which of these is not known.
     */
    data object NoSource : VoicemailState

    /** Sources are there, but none says it is working. Any messages listed may be old. */
    data class NotWorking(val setup: VoicemailSetup, val settings: String? = null) : VoicemailState

    /** A source says it is set up. [problems] are those the working sources report. */
    data class Ready(val problems: Set<VoicemailProblem> = emptySet()) : VoicemailState

    /** Messages are on the phone, but nothing says whether new ones will still arrive. */
    data object Unconfirmed : VoicemailState
}

/** The state that [sources] amount to. [hasMessages] is whether any voicemail is on the phone. */
fun voicemailState(sources: List<VoicemailSource>, hasMessages: Boolean): VoicemailState {
    val working = sources.filter { it.setup == VoicemailSetup.Ready }
    if (working.isNotEmpty()) return VoicemailState.Ready(working.flatMapTo(mutableSetOf()) { it.problems })
    val nearest = sources.minByOrNull { it.setup }
    return when {
        nearest != null -> VoicemailState.NotWorking(nearest.setup, nearest.settings)
        hasMessages -> VoicemailState.Unconfirmed
        else -> VoicemailState.NoSource
    }
}

/** Whether new messages may be reachable only by calling voicemail. */
val VoicemailState.mayMissMessages: Boolean
    get() = when (this) {
        is VoicemailState.Ready -> problems.any { it.mayHideMessages }

        is VoicemailState.Blocked,
        VoicemailState.NoSource,
        is VoicemailState.NotWorking,
        VoicemailState.Unconfirmed,
        -> true
    }
