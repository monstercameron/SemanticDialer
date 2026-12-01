// What the message page says about writing a voicemail down on the phone.

package dev.smartdialer.feature.records.messages

import dev.smartdialer.domain.voicemail.VoicemailTextProblem
import dev.smartdialer.domain.voicemail.VoicemailTranscription
import dev.smartdialer.feature.records.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VoicemailWritingTest {
    @Test
    fun onlyAFailureOrWritingDownSwitchedOffOffersAnAction() {
        assertEquals(
            R.string.records_voicemail_text_write,
            voicemailTextAction(VoicemailTranscription.Offered),
        )
        VoicemailTextProblem.entries.forEach {
            assertEquals(
                R.string.records_retry_action,
                voicemailTextAction(VoicemailTranscription.Failed(it)),
            )
        }
        listOf(
            VoicemailTranscription.Queued,
            VoicemailTranscription.Working(0.5f),
            VoicemailTranscription.Written,
            VoicemailTranscription.NoSpeech,
            VoicemailTranscription.NoSound,
        ).forEach { assertNull(voicemailTextAction(it)) }
    }
}
