package dev.smartdialer.feature.records.notes

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Speaker
import dev.smartdialer.ui.format.CallTimeFormat
import dev.smartdialer.ui.format.DurationFormat
import dev.smartdialer.ui.format.PhoneNumberFormat
import dev.smartdialer.ui.format.rememberCallTimeFormat
import dev.smartdialer.ui.format.rememberDurationFormat
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Navigator

/** The locale's formats, made once for the whole page rather than for each row. */
@Immutable
internal class Formats(val times: CallTimeFormat, val lengths: DurationFormat, val numbers: PhoneNumberFormat)

@Composable
internal fun rememberFormats(): Formats {
    val times = rememberCallTimeFormat()
    val lengths = rememberDurationFormat()
    val numbers = rememberPhoneNumberFormat()
    return remember(times, lengths, numbers) { Formats(times, lengths, numbers) }
}

/** What every part of one call's notes is given. */
@Immutable
internal class NotesPage(
    val shown: NotesShown.Call,
    val view: CallNotesViewState,
    val model: CallNotesViewModel,
    val navigator: Navigator,
    val options: PageOptions,
    val capability: NotesCapability,
    val formats: Formats,
    /** The words to know the other person by. */
    val name: String,
    /** System animations are removed. */
    val still: Boolean,
) {
    val call get() = shown.id
    val editor get() = model.editor
}

/** Who said a line: you, the assistant, or the other person by first name when one is known. */
@Composable
internal fun speakerName(speaker: Speaker, shown: NotesShown.Call): String = when (speaker) {
    Speaker.Me -> stringResource(R.string.records_transcript_you)

    Speaker.Assistant -> stringResource(R.string.records_transcript_assistant)

    Speaker.Them -> shown.who.name?.substringBefore(' ')
        ?: stringResource(R.string.records_transcript_caller)
}

/** What the app did before it recorded. */
@StringRes
internal fun consentText(record: ConsentRecord): Int = when (record) {
    is ConsentRecord.NoNotice -> R.string.records_consent_no_notice

    is ConsentRecord.NoticeGiven -> when (record.occasion) {
        NoticeOccasion.Recording -> R.string.records_consent_notice
        NoticeOccasion.TakingMessage -> R.string.records_consent_notice_message
        NoticeOccasion.Screening -> R.string.records_consent_notice_screening
    }
}
