// The voicemail provider's columns and what its rows mean.

package dev.smartdialer.androiddata.voicemail

import android.provider.VoicemailContract.Status
import android.provider.VoicemailContract.Voicemails
import dev.smartdialer.androiddata.provider.Row
import dev.smartdialer.androiddata.sims.simIdOf
import dev.smartdialer.domain.voicemail.VoicemailProblem
import dev.smartdialer.domain.voicemail.VoicemailSetup
import dev.smartdialer.domain.voicemail.VoicemailSource
import dev.smartdialer.domain.voicemail.voicemailId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.VoiceMessage
import java.time.Duration
import java.time.Instant

/** The most provider rows held at once while looking for the requested messages. */
internal const val VOICEMAIL_PAGE_ROWS = 100

/** The most source reports read. */
internal const val MAX_STATUSES = 50

/** How the status type of a source that speaks the carrier standard (OMTP) starts. */
private const val OMTP_TYPE_PREFIX = "vvm_type_"

internal val VOICEMAIL_COLUMNS = arrayOf(
    Voicemails._ID,
    Voicemails.NUMBER,
    Voicemails.DATE,
    Voicemails.DURATION,
    Voicemails.IS_READ,
    Voicemails.HAS_CONTENT,
    Voicemails.MIME_TYPE,
    Voicemails.TRANSCRIPTION,
    Voicemails.SOURCE_PACKAGE,
    Voicemails.IS_OMTP_VOICEMAIL,
    Voicemails.DELETED,
)

internal val STATUS_COLUMNS = arrayOf(
    Status.SOURCE_PACKAGE,
    Status.SOURCE_TYPE,
    Status.PHONE_ACCOUNT_COMPONENT_NAME,
    Status.PHONE_ACCOUNT_ID,
    Status.CONFIGURATION_STATE,
    Status.DATA_CHANNEL_STATE,
    Status.NOTIFICATION_CHANNEL_STATE,
    Status.QUOTA_OCCUPIED,
    Status.QUOTA_TOTAL,
    Status.SETTINGS_URI,
)

private const val REFERENCE_PREFIX = "voicemail:"

/** Names the sound of voicemail [rowId] in a message. */
internal fun audioRef(rowId: Long): FileRef = FileRef("$REFERENCE_PREFIX$rowId")

/** The voicemail whose sound [audio] names, or null when it names something else. */
internal fun rowOf(audio: FileRef): Long? =
    audio.value.takeIf { it.startsWith(REFERENCE_PREFIX) }?.removePrefix(REFERENCE_PREFIX)?.toLongOrNull()

internal data class VoicemailPosition(val date: Long?, val rowId: Long) : Comparable<VoicemailPosition> {
    override fun compareTo(other: VoicemailPosition): Int = compareValuesBy(this, other, { it.date }, { it.rowId })
}

internal data class VoicemailRow(
    val rowId: Long,
    val number: String,
    val date: Long?,
    val seconds: Long,
    val isRead: Boolean,
    val hasContent: Boolean,
    val mimeType: String?,
    val transcript: String?,
    val source: String?,
    val isOmtp: Boolean,
    val isDeleted: Boolean,
) {
    val position get() = VoicemailPosition(date, rowId)
}

internal fun voicemailRow(row: Row): VoicemailRow? {
    return VoicemailRow(
        rowId = row.number(Voicemails._ID) ?: return null,
        number = row.text(Voicemails.NUMBER).orEmpty(),
        date = row.number(Voicemails.DATE),
        seconds = row.number(Voicemails.DURATION) ?: 0L,
        isRead = row.number(Voicemails.IS_READ) == 1L,
        hasContent = row.number(Voicemails.HAS_CONTENT) == 1L,
        mimeType = row.text(Voicemails.MIME_TYPE),
        transcript = row.text(Voicemails.TRANSCRIPTION)?.takeIf { it.isNotBlank() },
        source = row.text(Voicemails.SOURCE_PACKAGE)?.takeIf { it.isNotEmpty() },
        isOmtp = row.number(Voicemails.IS_OMTP_VOICEMAIL) == 1L,
        isDeleted = row.number(Voicemails.DELETED) == 1L,
    )
}

/**
 * Whether to list this voicemail: not one deleted and waiting for its source to remove it, and,
 * as Android asks, a carrier standard one only from a package that handles it now. [current] is
 * those packages, or null when they are not known, which hides nothing.
 */
internal fun VoicemailRow.isShown(current: Set<String>?): Boolean =
    !isDeleted && (!isOmtp || current == null || source in current)

internal fun VoicemailRow.message(personFor: (PhoneNumber) -> PersonId?): VoiceMessage {
    // Some sources write these in place of a withheld number.
    val shown = PhoneNumber(number).takeUnless { number.isBlank() || number in setOf("-1", "-2", "-3") }
    return VoiceMessage(
        id = voicemailId(rowId),
        party = shown?.let { Party.Known(it, personFor(it)) } ?: Party.Hidden,
        receivedAt = Instant.ofEpochMilli(date ?: 0L),
        duration = Duration.ofSeconds(seconds.coerceAtLeast(0)),
        origin = MessageOrigin.CarrierVoicemail,
        unread = !isRead,
        transcript = transcript,
        audio = audioRef(rowId).takeIf { hasContent },
    )
}

internal data class StatusRow(
    val source: String,
    val type: String?,
    val accountComponent: String?,
    val accountId: String?,
    val configuration: Int?,
    val data: Int?,
    val notifications: Int?,
    val quotaUsed: Long?,
    val quotaTotal: Long?,
    val settings: String?,
)

internal fun statusRow(row: Row): StatusRow? = StatusRow(
    source = row.text(Status.SOURCE_PACKAGE)?.takeIf { it.isNotEmpty() } ?: return null,
    type = row.text(Status.SOURCE_TYPE),
    accountComponent = row.text(Status.PHONE_ACCOUNT_COMPONENT_NAME),
    accountId = row.text(Status.PHONE_ACCOUNT_ID),
    configuration = row.number(Status.CONFIGURATION_STATE)?.toInt(),
    data = row.number(Status.DATA_CHANNEL_STATE)?.toInt(),
    notifications = row.number(Status.NOTIFICATION_CHANNEL_STATE)?.toInt(),
    quotaUsed = row.number(Status.QUOTA_OCCUPIED),
    quotaTotal = row.number(Status.QUOTA_TOTAL),
    settings = row.text(Status.SETTINGS_URI)?.takeIf { it.isNotBlank() },
)

/**
 * What this report amounts to, or null for one left by a carrier standard source that no longer
 * handles voicemail. When the [current] packages are not known, such a source's setup is not
 * known either.
 */
internal fun StatusRow.report(current: Set<String>?): VoicemailSource? {
    val omtp = type?.startsWith(OMTP_TYPE_PREFIX) == true
    if (omtp && current != null && source !in current) return null
    return VoicemailSource(
        provider = source,
        sim = simIdOf(accountComponent, accountId),
        setup = if (omtp && current == null) VoicemailSetup.Unknown else setupOf(configuration),
        problems = problems(),
        settings = settings,
    )
}

private fun setupOf(configuration: Int?): VoicemailSetup = when (configuration) {
    Status.CONFIGURATION_STATE_OK -> VoicemailSetup.Ready

    Status.CONFIGURATION_STATE_NOT_CONFIGURED -> VoicemailSetup.NotSetUp

    Status.CONFIGURATION_STATE_CAN_BE_CONFIGURED -> VoicemailSetup.CanBeSetUp

    Status.CONFIGURATION_STATE_CONFIGURING -> VoicemailSetup.SettingUp

    Status.CONFIGURATION_STATE_FAILED -> VoicemailSetup.Failed

    Status.CONFIGURATION_STATE_DISABLED -> VoicemailSetup.TurnedOff

    // Nothing, or a state of the source's own.
    else -> VoicemailSetup.Unknown
}

private fun StatusRow.problems(): Set<VoicemailProblem> {
    val dataProblem = when (data) {
        Status.DATA_CHANNEL_STATE_NO_CONNECTION -> VoicemailProblem.NoConnection

        Status.DATA_CHANNEL_STATE_NO_CONNECTION_CELLULAR_REQUIRED -> VoicemailProblem.MobileDataNeeded

        Status.DATA_CHANNEL_STATE_BAD_CONFIGURATION -> VoicemailProblem.BadSettings

        Status.DATA_CHANNEL_STATE_COMMUNICATION_ERROR,
        Status.DATA_CHANNEL_STATE_SERVER_ERROR,
        Status.DATA_CHANNEL_STATE_SERVER_CONNECTION_ERROR,
        -> VoicemailProblem.ServerError

        else -> null
    }
    val notificationProblem = when (notifications) {
        Status.NOTIFICATION_CHANNEL_STATE_NO_CONNECTION -> VoicemailProblem.NotificationsDown
        Status.NOTIFICATION_CHANNEL_STATE_MESSAGE_WAITING -> VoicemailProblem.MessagesWaiting
        else -> null
    }
    // A total of -1 means unlimited or not told.
    val full = quotaTotal != null && quotaUsed != null && quotaTotal > 0 && quotaUsed >= quotaTotal
    return setOfNotNull(dataProblem, notificationProblem, VoicemailProblem.MailboxFull.takeIf { full })
}
