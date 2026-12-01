package dev.smartdialer.feature.records.messages

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Who
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.VoiceMessage

/** A message with who left it. */
@Immutable
internal data class MessageItem(val message: VoiceMessage, val who: Who)

/** The choices of the filter chips, in the order shown. An empty [origins] means every origin. */
internal enum class MessageChoice(@param:StringRes val label: Int, val origins: Set<MessageOrigin>) {
    All(R.string.records_messages_filter_all, emptySet()),
    TakenHere(R.string.records_messages_filter_taken, setOf(MessageOrigin.TakenHere)),
    Screened(R.string.records_messages_filter_screened, setOf(MessageOrigin.Screened)),
    Voicemail(R.string.records_messages_filter_voicemail, setOf(MessageOrigin.CarrierVoicemail)),
}

/** When a message arrived, [time], and how it got here. */
@StringRes
internal fun originLine(origin: MessageOrigin): Int = when (origin) {
    MessageOrigin.TakenHere -> R.string.records_message_origin_taken
    MessageOrigin.Screened -> R.string.records_message_origin_screened
    MessageOrigin.CarrierVoicemail -> R.string.records_message_origin_voicemail
}
