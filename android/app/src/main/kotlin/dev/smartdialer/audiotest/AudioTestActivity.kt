// The screen of the call audio test (docs/planning/call-audio.md, Probe plan). The test, in
// platform:audio, is the only thing that can say this phone records calls or speaks into them; this
// screen only asks for its steps and shows what it found.

package dev.smartdialer.audiotest

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.smartdialer.R
import dev.smartdialer.SystemBarIcons
import dev.smartdialer.appGraph
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.isDark
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.probe.AbilityResult
import dev.smartdialer.platform.audio.probe.ProbeConfirmation
import dev.smartdialer.platform.audio.probe.ProbeState
import dev.smartdialer.platform.audio.probe.ProbeStep
import dev.smartdialer.platform.audio.probe.SetupReport
import dev.smartdialer.platform.audio.probe.SpeechAnswer
import dev.smartdialer.recording.RecordingHub
import dev.smartdialer.theme
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import kotlinx.coroutines.launch

/** Not exported: only the app's own Setup page opens it. */
class AudioTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = appGraph
        graph.recording.start()
        val appearance = graph.realData.repositories.settings.appearance.value
        setContent {
            val look by appearance.collectAsState()
            val theme = look.theme()
            SmartDialerTheme(theme) {
                SystemBarIcons(dark = theme.isDark())
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    AudioTestScreen(graph.recording, onClose = ::finish, Modifier.safeDrawingPadding())
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        appGraph.recording.system.shizuku.refresh()
    }
}

@Composable
private fun AudioTestScreen(hub: RecordingHub, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val probe = hub.system.probe
    val state by probe.state.collectAsState()
    val calls by hub.audioCalls.calls.collectAsState()
    val results by hub.system.capabilities.results.collectAsState()
    val shizuku by hub.system.shizuku.state.collectAsState()
    val scope = rememberCoroutineScope()
    var setup by remember { mutableStateOf<SetupReport?>(null) }
    var problem by remember { mutableStateOf<AudioFailure?>(null) }
    var agreed by rememberSaveable { mutableStateOf(false) }
    var ordinary by rememberSaveable { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        DialerTopBar(stringResource(R.string.audio_test_title), onBack = onClose)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Banner(stringResource(R.string.audio_test_what), Icons.Rounded.Info)
            Banner(stringResource(R.string.audio_test_safety), Icons.Rounded.Warning, kind = BannerKind.Warning)
            Text(stringResource(shizukuText(shizuku)))
            ActionButton(
                stringResource(R.string.audio_test_check_setup),
                { scope.launch { setup = probe.checkSetup() } },
                Modifier.fillMaxWidth(),
            )
            setup?.let { Text(setupText(it)) }
            when (val now = state) {
                ProbeState.Idle -> {
                    // One connected call that is not an emergency, and never a choice among several.
                    val call = calls.singleOrNull { it.connected && !it.held && !it.emergency }
                        ?.takeIf { calls.none { other -> other.emergency } }
                    SegmentedGroup {
                        SwitchRow(stringResource(R.string.audio_test_agreed), agreed, { agreed = it })
                        SwitchRow(stringResource(R.string.audio_test_not_emergency), ordinary, { ordinary = it })
                    }
                    if (call == null) Text(stringResource(R.string.audio_test_need_call))
                    ActionButton(
                        stringResource(R.string.audio_test_start),
                        {
                            if (call != null) {
                                problem = probe.begin(
                                    call.id,
                                    ProbeConfirmation(agreed, ordinary),
                                    hub.probeVoice,
                                )
                            }
                        },
                        Modifier.fillMaxWidth(),
                        size = ActionSize.Medium,
                        enabled = call != null && agreed && ordinary,
                    )
                    problem?.let { Text(stringResource(failureText(it))) }
                }

                is ProbeState.Waiting -> {
                    Heading(stringResource(stepTitle(now.step)))
                    Text(stringResource(stepText(now.step)))
                    ActionButton(
                        stringResource(R.string.audio_test_run_step),
                        hub::runTestStep,
                        Modifier.fillMaxWidth(),
                        size = ActionSize.Medium,
                    )
                }

                is ProbeState.Running -> {
                    Heading(stringResource(stepTitle(now.step)))
                    Text(stringResource(stepText(now.step)))
                    Text(stringResource(R.string.audio_test_running))
                }

                ProbeState.Asking -> Answer(probe::answer)

                is ProbeState.Interrupted -> {
                    Heading(stringResource(stepTitle(now.step)))
                    Text(stringResource(R.string.audio_test_interrupted))
                    Text(stringResource(failureText(now.failure)))
                    ActionButton(
                        stringResource(R.string.audio_test_again),
                        hub::runTestStep,
                        Modifier.fillMaxWidth(),
                        size = ActionSize.Medium,
                    )
                }

                is ProbeState.Finished -> Heading(stringResource(R.string.audio_test_finished))
            }
            if (state != ProbeState.Idle) {
                ActionButton(
                    stringResource(
                        if (state is ProbeState.Finished) R.string.audio_test_done else R.string.audio_test_stop,
                    ),
                    probe::stop,
                    Modifier.fillMaxWidth(),
                )
            }
            Results(results)
            ReportButton(probe::report)
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

/** What the user heard. The numbers are not shown: only the other person can know them. */
@Composable
private fun Answer(answer: (SpeechAnswer) -> Unit) {
    var numbers by rememberSaveable { mutableStateOf("") }
    var here by rememberSaveable { mutableStateOf(false) }
    Heading(stringResource(R.string.audio_test_step_speech))
    Text(stringResource(R.string.audio_test_ask))
    TextField(
        numbers,
        { numbers = it },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.audio_test_numbers)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
    SegmentedGroup {
        SwitchRow(stringResource(R.string.audio_test_heard_here), here, { here = it })
    }
    ActionButton(
        stringResource(R.string.audio_test_send_answer),
        {
            answer(SpeechAnswer(numbers, here))
            numbers = ""
            here = false
        },
        Modifier.fillMaxWidth(),
        size = ActionSize.Medium,
    )
}

/** What has been found on this build of the system, and before the last update. */
@Composable
private fun Results(results: List<AbilityResult>) {
    if (results.isEmpty()) {
        Text(stringResource(R.string.audio_test_nothing_yet))
        return
    }
    SegmentedGroup(title = stringResource(R.string.audio_test_results)) {
        results.sortedByDescending { it.testedAt }.forEach { result ->
            val outcome = when {
                result.build != android.os.Build.FINGERPRINT -> stringResource(R.string.audio_test_old_build)

                result.works -> stringResource(R.string.audio_test_works)

                else -> stringResource(
                    R.string.audio_test_does_not_work,
                    result.failure?.let { stringResource(failureText(it)) }.orEmpty(),
                )
            }
            ListRow(
                stringResource(
                    R.string.audio_test_result,
                    stringResource(abilityText(result.ability)),
                    stringResource(outputText(result.output)),
                ),
                supporting = outcome,
            )
        }
    }
}

@Composable
private fun ReportButton(report: () -> String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val label = stringResource(R.string.audio_test_title)
    ActionButton(
        stringResource(R.string.audio_test_copy_report),
        {
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText(label, report()))
        },
        Modifier.fillMaxWidth().padding(bottom = 16.dp),
    )
}

private fun stepTitle(step: ProbeStep): Int = when (step) {
    ProbeStep.TheySpeak -> R.string.audio_test_step_they
    ProbeStep.YouSpeak -> R.string.audio_test_step_you
    ProbeStep.Speech -> R.string.audio_test_step_speech
}

private fun stepText(step: ProbeStep): Int = when (step) {
    ProbeStep.TheySpeak -> R.string.audio_test_step_they_text
    ProbeStep.YouSpeak -> R.string.audio_test_step_you_text
    ProbeStep.Speech -> R.string.audio_test_step_speech_text
}
