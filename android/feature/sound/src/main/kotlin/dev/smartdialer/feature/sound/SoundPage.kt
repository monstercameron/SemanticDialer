// The entry of every sound page. Only this file reads what the app provides; it hands narrow
// interfaces to the view models and values to the screens.

package dev.smartdialer.feature.sound

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.device.AndroidDeviceTones
import dev.smartdialer.feature.sound.device.AndroidLoudness
import dev.smartdialer.feature.sound.device.DeviceTone
import dev.smartdialer.feature.sound.device.PreviewDeviceTones
import dev.smartdialer.feature.sound.device.SoundDevices
import dev.smartdialer.feature.sound.device.androidPlayback
import dev.smartdialer.feature.sound.editor.VibrationEditorPage
import dev.smartdialer.feature.sound.model.ContactSoundViewModel
import dev.smartdialer.feature.sound.model.RingtonesViewModel
import dev.smartdialer.feature.sound.model.SoundPageModel
import dev.smartdialer.feature.sound.model.SoundsViewModel
import dev.smartdialer.feature.sound.model.VibrationViewModel
import dev.smartdialer.model.PersonId
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.Dispatchers

/** Draws every page whose area is Sound. */
@Composable
fun SoundPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    if (page.area != Area.Sound) return
    val destination = LocalRoute.current.destination
    val onBack: (() -> Unit)? = if (navigator.canGoBack) ({ navigator.back() }) else null
    FeatureGate(page, navigator, onBack, modifier) {
        when (page) {
            Page.Sounds -> SoundsPage(navigator, onBack, modifier)

            Page.ContactSound -> {
                val person = (destination as? Destination.ContactSound)?.person
                if (person == null) {
                    NobodyChosen(onBack, modifier)
                } else {
                    ContactSoundPage(person, navigator, onBack, modifier)
                }
            }

            Page.Ringtones ->
                RingtonesPage((destination as? Destination.Ringtones)?.person, onBack, modifier)

            Page.Vibration ->
                VibrationPage((destination as? Destination.Vibration)?.person, navigator, onBack, modifier)

            Page.VibrationEditor -> VibrationEditorPage(navigator, onBack, modifier)

            else -> Unit
        }
    }
}

/** The pretend files of sample previews, kept while the app runs. */
private val previewFiles = mutableListOf<DeviceTone>()

/** The phone's sounds, player and vibrator. A sample preview gets no way to the app's files. */
@Composable
internal fun rememberSoundDevices(): SoundDevices {
    val context = LocalContext.current.applicationContext
    val sample = LocalRoute.current.origin == DataOrigin.Sample
    val previewName = stringResource(R.string.sound_preview_file)
    return remember(context, sample, previewName) {
        val dispatchers = AppDispatchers(Dispatchers.Main.immediate, Dispatchers.IO, Dispatchers.Default)
        val real = AndroidDeviceTones(context, dispatchers)
        val tones = if (sample) PreviewDeviceTones(real, previewFiles, previewName) else real
        SoundDevices(tones, androidPlayback(context, dispatchers), AndroidLoudness(context, dispatchers))
    }
}

/** Tells [model] when the page is shown and when it is hidden or left. */
@Composable
internal fun FollowPage(model: SoundPageModel) {
    LifecycleResumeEffect(model) {
        model.resume()
        onPauseOrDispose { model.pause() }
    }
}

@Composable
private fun SoundsPage(navigator: Navigator, onBack: (() -> Unit)?, modifier: Modifier) {
    val data = LocalRepositories.current
    val devices = rememberSoundDevices()
    val model = viewModel(key = LocalRoute.current.key) {
        SoundsViewModel(data.contacts, data.personPrefs, data.sounds, data.settings.ring, devices.tones)
    }
    FollowPage(model)
    val state by model.state.collectAsState()
    SoundsScreen(
        state,
        SoundsActions(
            mode = model::setMode,
            startQuiet = model::setStartQuiet,
            ringtone = { navigator.open(Destination.Ringtones()) },
            vibration = { navigator.open(Destination.Vibration()) },
            person = { navigator.open(Destination.ContactSound(it)) },
            showMore = model::showMore,
        ),
        onBack,
        modifier,
    )
}

@Composable
private fun ContactSoundPage(person: PersonId, navigator: Navigator, onBack: (() -> Unit)?, modifier: Modifier) {
    val data = LocalRepositories.current
    val devices = rememberSoundDevices()
    val model = viewModel(key = LocalRoute.current.key) {
        ContactSoundViewModel(
            person,
            data.contacts,
            data.personPrefs,
            data.sounds,
            data.settings.ring,
            devices,
            data.portraits,
        )
    }
    FollowPage(model)
    val state by model.state.collectAsState()
    ContactSoundScreen(
        state,
        ContactSoundActions(
            mode = model::setMode,
            ringThroughSilent = model::setRingThroughSilent,
            ringtone = { navigator.open(Destination.Ringtones(person)) },
            vibration = { navigator.open(Destination.Vibration(person)) },
            tryIt = model::tryIt,
            reset = model::reset,
        ),
        onBack,
        modifier,
    )
}

@Composable
private fun RingtonesPage(person: PersonId?, onBack: (() -> Unit)?, modifier: Modifier) {
    val data = LocalRepositories.current
    val devices = rememberSoundDevices()
    val model = viewModel(key = LocalRoute.current.key) {
        RingtonesViewModel(person, data.contacts, data.personPrefs, data.sounds, data.settings.ring, devices)
    }
    FollowPage(model)
    val state by model.state.collectAsState()
    var noPicker by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) model.addFile(picked.toString())
    }
    RingtonesScreen(
        state,
        RingtonesActions(
            pick = model::pick,
            play = model::play,
            addFile = {
                try {
                    picker.launch(arrayOf("audio/*"))
                } catch (_: ActivityNotFoundException) {
                    noPicker = true
                }
            },
            removeFile = model::removeFile,
        ),
        onBack,
        modifier,
        noPicker = noPicker,
    )
}

@Composable
private fun VibrationPage(person: PersonId?, navigator: Navigator, onBack: (() -> Unit)?, modifier: Modifier) {
    val data = LocalRepositories.current
    val devices = rememberSoundDevices()
    val model = viewModel(key = LocalRoute.current.key) {
        VibrationViewModel(
            person,
            data.contacts,
            data.personPrefs,
            data.sounds,
            data.settings.ring,
            devices.playback,
        )
    }
    FollowPage(model)
    val state by model.state.collectAsState()
    VibrationScreen(
        state,
        VibrationActions(
            pick = model::pick,
            play = model::play,
            edit = { navigator.open(Destination.VibrationEditor(it)) },
        ),
        onBack,
        modifier,
    )
}
