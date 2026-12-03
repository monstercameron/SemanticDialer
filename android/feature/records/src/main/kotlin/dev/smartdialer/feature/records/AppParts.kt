// What the app adds to these pages, because this module may not depend on what provides it.

package dev.smartdialer.feature.records

import android.media.MediaDataSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.domain.labels.SummaryLabels
import dev.smartdialer.domain.voicemail.VoicemailRepository
import dev.smartdialer.domain.voicemail.VoicemailSummaries
import dev.smartdialer.domain.voicemail.VoicemailTranscripts
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import java.io.File

/** Sound only the app can open: its encrypted files and the phone's voicemail. */
interface SealedAudio {
    /** The stored file of [audio], or null when it is not one the app keeps encrypted. */
    fun find(audio: FileRef): File?

    /** The plain sound of a file that [find] gave, or null for any other or one that cannot be read. */
    fun open(file: File): MediaDataSource?
}

/** Provided by the app for real pages. Without it, only plain files of the app can be played. */
val LocalSealedAudio = staticCompositionLocalOf<SealedAudio?> { null }

/**
 * The phone's voicemail, provided by the app for real pages. Its messages are among the page's
 * messages; this is for what only voicemail needs.
 */
val LocalVoicemail = staticCompositionLocalOf<VoicemailRepository?> { null }

/** The writing down of voicemail that came without words, provided by the app for real pages. */
val LocalVoicemailTranscripts = staticCompositionLocalOf<VoicemailTranscripts?> { null }

/** What the app says on a call's notes about work still to be done on its recording, if anything. */
val LocalCallWork = staticCompositionLocalOf<(@Composable (CallId) -> Unit)?> { null }

/** Shared FIFO on-device voicemail summaries (deferred until plugged in, persisted on disk). */
val LocalVoicemailSummaries = staticCompositionLocalOf<VoicemailSummaries?> { null }

/** Independent Jev-Style-2B triage labels for summarized calls and voicemails. */
val LocalSummaryLabels = staticCompositionLocalOf<SummaryLabels?> { null }
