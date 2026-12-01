package dev.smartdialer.feature.records

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import org.junit.Rule
import java.time.Duration

/** Draws records screens over invented data kept in memory. Nothing of the app's is touched. */
abstract class RecordsScreenTestBase {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val time = TestTimeSource()

    protected val data = FakeRepositories(DataOrigin.Real)

    protected fun navigator(vararg pages: Page) = Navigator(pages.toList(), homeOrigin = DataOrigin.Real)

    protected fun show(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalTimeSource provides time) {
                SmartDialerTheme(content = content)
            }
        }
    }

    protected fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = TIMEOUT) {
            compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    protected fun waitForDescription(text: String) {
        compose.waitUntil(timeoutMillis = TIMEOUT) {
            compose.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** Google's accessibility checks (labels, contrast, touch targets) on what is shown. */
    protected fun checkAccessibility() {
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    protected fun addMessage(id: String, text: String) {
        data.messages.put(
            VoiceMessage(
                id = MessageId(id),
                party = Party.Known(PhoneNumber("+15550100")),
                receivedAt = time.now(),
                duration = Duration.ofSeconds(38),
                origin = MessageOrigin.TakenHere,
                transcript = text,
                audio = FileRef("audio/$id"),
            ),
        )
    }

    /** A recorded call with notes and a transcript of [lines] lines. */
    protected suspend fun addCall(lines: Int = 2): CallId {
        val call = CallId("call")
        val saved = SavedCall(
            party = Party.Known(PhoneNumber("+15550101")),
            startedAt = time.now(),
            duration = Duration.ofSeconds(lines * 4L + 60),
            name = "Ada Example",
        )
        val consent = ConsentRecord.NoticeGiven(Duration.ofSeconds(6))
        data.notes.put(
            CallNotes(
                id = call,
                call = saved,
                summary = listOf("The meeting moved"),
                nextSteps = listOf(NextStep(StepId("step"), "Bring printouts")),
                consent = listOf(consent),
            ),
        )
        val recording = Recording(
            RecordingId("recording"),
            call,
            saved.startedAt,
            saved.duration,
            FileRef("audio/call"),
            consent,
        )
        data.recordings.put(recording)
        repeat(lines) {
            val line = TranscriptLine(
                LineId("line-$it"),
                Duration.ofSeconds(it * 4L + 2),
                if (it % 2 == 0) Speaker.Them else Speaker.Me,
                "Spoken line number $it",
            )
            data.transcripts.append(call, line, TranscriptProof.StoredRecording(recording.id))
        }
        return call
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
