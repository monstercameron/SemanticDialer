package dev.smartdialer.feature.settings.assistant

import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Quickreply
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AssistChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.util.Locale
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.speech.VoiceSex
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Chevron
import dev.smartdialer.feature.settings.common.Labeled
import dev.smartdialer.feature.settings.common.RadioOptions
import dev.smartdialer.feature.settings.common.SettingsDialog
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.label
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.feature.settings.ports.AssistantVoice
import dev.smartdialer.feature.settings.ports.LocalSettingsPorts
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VoiceId
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.catch

private enum class ScreeningDialog { Voice, TestVoice, Script, Replies }

@Composable
internal fun ScreeningSettingsPage(navigator: Navigator, modifier: Modifier) {
    val store = LocalRepositories.current.settings.screening
    val voiceList = LocalSettingsPorts.current.voices(LocalRoute.current.origin)
    val model = pageViewModel { ScreeningViewModel(store, voiceList) }
    val settings by model.settings.collectAsState()
    val voices by model.voices.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()
    var dialog by rememberSaveable { mutableStateOf<ScreeningDialog?>(null) }
    val rules = LocalRepositories.current.rules
    // Rules that cannot be read say nothing here; the blocking page says that they cannot.
    val blocking by remember(rules) { rules.rules().catch { } }.collectAsState(null)

    val appWording = stringResource(R.string.settings_screening_script_default)
    val script = settings.script ?: appWording
    val voiceName = voiceName(settings.voice, voices)

    SettingsScaffold(
        stringResource(R.string.settings_screening_title),
        navigator,
        modifier,
        gate = rememberGate(FeatureId.ManualScreening),
        saveFailed = saveFailed,
    ) {
        Labeled(stringResource(R.string.settings_screening_unknown_callers)) {
            ConnectedChoice(
                UnknownCallerAction.entries.map { it to stringResource(it.label) },
                settings.unknownCallers,
                model::setUnknownCallers,
                Modifier.fillMaxWidth(),
            )
        }
        Labeled(stringResource(R.string.settings_screening_spam_callers)) {
            ConnectedChoice(
                SpamCallerAction.entries.map { it to stringResource(it.label) },
                settings.spamCallers,
                model::setSpamCallers,
                Modifier.fillMaxWidth(),
            )
            spamChoiceNote(settings.spamCallers, blocking)?.let { note ->
                val words = when (note) {
                    SpamChoiceNote.Blocked -> R.string.settings_screening_spam_blocked_note
                    SpamChoiceNote.Rings -> R.string.settings_screening_spam_rings_note
                }
                Text(
                    stringResource(words),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SegmentedGroup(title = stringResource(R.string.settings_screening_assistant)) {
            ListRow(
                stringResource(R.string.settings_screening_voice),
                supporting = voiceName,
                icon = Icons.Rounded.RecordVoiceOver,
                trailing = { Chevron() },
                onClick = { dialog = ScreeningDialog.Voice },
            )
            ListRow(
                stringResource(R.string.settings_screening_test_tts),
                supporting = stringResource(R.string.settings_screening_test_tts_supporting),
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                trailing = { Chevron() },
                onClick = { dialog = ScreeningDialog.TestVoice },
            )
            ListRow(
                stringResource(R.string.settings_screening_script),
                supporting = stringResource(R.string.settings_quoted, shortened(script)),
                icon = Icons.Rounded.EditNote,
                trailing = { Chevron() },
                onClick = { dialog = ScreeningDialog.Script },
            )
            // Report spam is an action beside the replies, so it is not counted as one.
            val replies = stringArrayResource(R.array.settings_screening_reply_buttons).size - 1
            ListRow(
                stringResource(R.string.settings_screening_reply_buttons),
                supporting = pluralStringResource(R.plurals.settings_screening_replies_and_spam, replies, replies),
                icon = Icons.Rounded.Quickreply,
                trailing = { Chevron() },
                onClick = { dialog = ScreeningDialog.Replies },
            )
        }
        SegmentedGroup(title = stringResource(R.string.settings_screening_transcripts)) {
            SwitchRow(
                stringResource(R.string.settings_screening_live_transcript),
                settings.liveTranscript,
                model::setLiveTranscript,
                icon = Icons.AutoMirrored.Rounded.Notes,
            )
            SwitchRow(
                stringResource(R.string.settings_screening_save_audio),
                settings.saveAudio,
                model::setSaveAudio,
                icon = Icons.Rounded.GraphicEq,
            )
        }
        ActionButton(
            stringResource(R.string.settings_screening_try_action),
            onClick = { navigator.openSample(Destination.DuringCall(Page.Screening)) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Rounded.PlayArrow,
            size = ActionSize.Medium,
        )
    }

    when (dialog) {
        ScreeningDialog.Voice -> SettingsDialog(
            stringResource(R.string.settings_screening_voice),
            onDismiss = { dialog = null },
        ) {
            val system = stringResource(R.string.settings_system_voice)
            val options = voices.map { it.id as VoiceId? to it.shownName() } + (null to system)
            RadioOptions(options, settings.voice, model::setVoice)
        }

        ScreeningDialog.TestVoice -> TestVoiceDialog(
            disclaimer = script,
            onDismiss = { dialog = null },
        )

        ScreeningDialog.Script -> ScriptDialog(script, onDismiss = { dialog = null }) {
            model.setScript(it, appWording)
            dialog = null
        }

        ScreeningDialog.Replies -> SettingsDialog(
            stringResource(R.string.settings_screening_reply_buttons),
            onDismiss = { dialog = null },
        ) {
            stringArrayResource(R.array.settings_screening_reply_buttons).forEach {
                Text(it, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }

        null -> Unit
    }
}

/** The name of the chosen voice. A voice whose model is gone is said to be unavailable. */
@Composable
private fun voiceName(chosen: VoiceId?, voices: List<AssistantVoice>): String = when (chosen) {
    null -> stringResource(R.string.settings_system_voice)

    else -> voices.firstOrNull { it.id == chosen }?.shownName()
        ?: stringResource(R.string.settings_screening_voice_gone)
}

/** The voice's name, with what its publisher says of it. */
@Composable
private fun AssistantVoice.shownName(): String = when (sex) {
    VoiceSex.Female -> stringResource(R.string.settings_screening_voice_female, isolate(name))
    VoiceSex.Male -> stringResource(R.string.settings_screening_voice_male, isolate(name))
    null -> name
}

@Composable
private fun ScriptDialog(script: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var draft by rememberSaveable { mutableStateOf(script) }
    SettingsDialog(
        stringResource(R.string.settings_screening_script),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.settings_save_action),
        onConfirm = { onSave(draft) },
        dismissLabel = stringResource(R.string.settings_cancel_action),
    ) {
        OutlinedTextField(
            draft,
            { draft = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.settings_screening_script_field)) },
            minLines = 3,
        )
    }
}

@Composable
private fun TestVoiceDialog(disclaimer: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val followUpSample = stringResource(R.string.settings_screening_test_tts_followup_text)
    var phrase by rememberSaveable { mutableStateOf(disclaimer) }
    var rate by rememberSaveable { mutableFloatStateOf(1.0f) }
    var pitch by rememberSaveable { mutableFloatStateOf(1.0f) }
    var ready by remember { mutableStateOf(false) }
    var activeVoiceName by remember { mutableStateOf<String?>(null) }
    var ttsEngine by remember { mutableStateOf<TextToSpeech?>(null) }

    DisposableEffect(context) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val tts = engine ?: return@TextToSpeech
                val offline = tts.voices.orEmpty()
                    .filterNotNull()
                    .filter {
                        !it.isNetworkConnectionRequired &&
                            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() &&
                            it.locale.language.lowercase(Locale.ROOT) in setOf("en", "eng")
                    }
                    .sortedWith(
                        compareByDescending<android.speech.tts.Voice> { it.name == tts.defaultVoice?.name }
                            .thenByDescending { it.quality }
                            .thenBy { it.name },
                    )
                val chosen = offline.firstOrNull()
                if (chosen != null) {
                    tts.voice = chosen
                    activeVoiceName = chosen.name
                    ready = true
                }
            }
        }
        ttsEngine = engine
        onDispose {
            engine.stop()
            engine.shutdown()
            ttsEngine = null
        }
    }

    SettingsDialog(
        stringResource(R.string.settings_screening_test_tts),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.settings_screening_test_tts_speak),
        onConfirm = {
            val tts = ttsEngine
            if (ready && tts != null && phrase.isNotBlank()) {
                tts.setSpeechRate(rate)
                tts.setPitch(pitch)
                tts.speak(phrase.trim(), TextToSpeech.QUEUE_FLUSH, null, "tts-test")
            }
        },
        dismissLabel = stringResource(R.string.settings_cancel_action),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (activeVoiceName != null) {
                    stringResource(R.string.settings_screening_test_tts_voice, activeVoiceName!!)
                } else {
                    stringResource(R.string.settings_screening_test_tts_unavailable)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = { phrase = disclaimer },
                    label = { Text(stringResource(R.string.settings_screening_test_tts_sample_disclaimer)) },
                )
                AssistChip(
                    onClick = { phrase = followUpSample },
                    label = { Text(stringResource(R.string.settings_screening_test_tts_sample_followup)) },
                )
                TextButton(onClick = { ttsEngine?.stop() }) {
                    Text(stringResource(R.string.settings_screening_test_tts_stop))
                }
            }
            OutlinedTextField(
                value = phrase,
                onValueChange = { phrase = it },
                label = { Text(stringResource(R.string.settings_screening_test_tts_phrase)) },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.settings_screening_test_tts_rate, String.format(Locale.US, "%.2fx", rate)),
                style = MaterialTheme.typography.labelMedium,
            )
            Slider(value = rate, onValueChange = { rate = it }, valueRange = 0.75f..1.35f)
            Text(
                stringResource(R.string.settings_screening_test_tts_pitch, String.format(Locale.US, "%.2fx", pitch)),
                style = MaterialTheme.typography.labelMedium,
            )
            Slider(value = pitch, onValueChange = { pitch = it }, valueRange = 0.80f..1.25f)
        }
    }
}
