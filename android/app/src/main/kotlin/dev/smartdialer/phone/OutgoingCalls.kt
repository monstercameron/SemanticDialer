package dev.smartdialer.phone

// What the app's calls to Android need to decide, as plain code. How a call is placed, including
// one to an emergency number, is decided only by core:domain's OutgoingCallRouter.

/** Why this app may not place calls itself. */
internal enum class CallBlocker { NotDefaultDialer, NoPhonePermission }

/** What holding the voicemail key should do. */
internal sealed interface VoicemailStep<out A> {
    data object Call : VoicemailStep<Nothing>

    /** There is no number to call, so its setting is opened, for [account] if only one is meant. */
    data class SetUp<A>(val account: A?) : VoicemailStep<A>
}

/**
 * [default] is the account Android would call voicemail with, or null when the user has to choose
 * among [accounts]. [numberOf] gives an account's voicemail number.
 */
internal fun <A : Any> voicemailStep(default: A?, accounts: List<A>, numberOf: (A) -> String?): VoicemailStep<A> =
    when {
        default != null ->
            if (numberOf(default).isNullOrBlank()) VoicemailStep.SetUp(default) else VoicemailStep.Call

        accounts.isNotEmpty() && accounts.all { numberOf(it).isNullOrBlank() } -> VoicemailStep.SetUp(null)

        else -> VoicemailStep.Call
    }
