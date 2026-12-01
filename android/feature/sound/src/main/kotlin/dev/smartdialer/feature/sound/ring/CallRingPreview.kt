// Hearing, on request, what one person's calls ring with: for previews of a call, outside the
// sound pages.

package dev.smartdialer.feature.sound.ring

import android.content.Context
import androidx.annotation.StringRes
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.feature.sound.device.AndroidBackupRingtone
import dev.smartdialer.feature.sound.device.AndroidContactRingtones
import dev.smartdialer.feature.sound.device.ContactRingtones
import dev.smartdialer.feature.sound.device.PlaybackDevices
import dev.smartdialer.feature.sound.device.androidPlayback
import dev.smartdialer.feature.sound.model.PreviewController
import dev.smartdialer.feature.sound.model.PreviewRequest
import dev.smartdialer.feature.sound.model.ToneRequest
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val PREVIEW = CallId("sound/preview")

/** What a preview of the ringing is doing. [notice] says why less happens than was asked. */
data class CallRingPreviewState(val playing: Boolean = false, @param:StringRes val notice: Int? = null)

/**
 * Plays what a call from one person would ring with, chosen as the ringer chooses it: the sound of
 * their portrait's video where asked for, else their ringtone, with their vibration. As every
 * preview of a sound, it is quiet while the phone is silent or on Do Not Disturb, and says why.
 * Nothing plays until [toggle] is called. Call it on the main thread.
 */
class CallRingPreview internal constructor(
    private val ringer: AppRinger,
    devices: PlaybackDevices,
    private val scope: CoroutineScope,
) {
    private val controller = PreviewController(devices, scope)

    /** The choices being read before playing. */
    private var starting: Job? = null

    val state: StateFlow<CallRingPreviewState> = controller.state
        .map { CallRingPreviewState(playing = it.key != null, notice = it.notice?.text) }
        .stateIn(scope, SharingStarted.Eagerly, CallRingPreviewState())

    /** Plays the ringing of [person], calling from [number], or stops it when it plays or starts. */
    fun toggle(person: PersonId?, number: PhoneNumber?) {
        if (starting?.isActive == true || controller.state.value.key != null) {
            stop()
            return
        }
        starting = scope.launch {
            val heard = ringer.heardBy(RingingCall(PREVIEW, number, person))
            controller.toggle(
                PreviewRequest(
                    key = PREVIEW.value,
                    tone = heard.uri?.let { ToneRequest(it, startMillis = heard.startMillis) },
                    pattern = heard.pattern,
                    loopTone = true,
                    startQuiet = heard.startQuiet,
                ),
            )
        }
    }

    /** Ends it. Safe to repeat. */
    fun stop() {
        starting?.cancel()
        starting = null
        controller.stop()
    }
}

/**
 * The preview over [repositories], whose data the calls shown are of. [scope] runs on the main
 * thread and lives as long as the preview is kept. [toneFile] and [videoSound] are as for
 * [androidRinger]. With [sample], the ringtones of the phone's contacts are left alone.
 */
fun androidCallRingPreview(
    context: Context,
    repositories: Repositories,
    scope: CoroutineScope,
    dispatchers: AppDispatchers,
    sample: Boolean,
    toneFile: suspend (FileRef) -> String?,
    videoSound: suspend (FileRef) -> String?,
): CallRingPreview {
    val app = context.applicationContext
    val devices = androidPlayback(app, dispatchers)
    val contactTones = if (sample) ContactRingtones { null } else AndroidContactRingtones(app)
    val ringer = AppRinger(
        repositories,
        devices,
        contactTones,
        AndroidBackupRingtone(app),
        scope,
        dispatchers,
        toneFile,
        videoSound = videoSound,
    )
    return CallRingPreview(ringer, devices, scope)
}
