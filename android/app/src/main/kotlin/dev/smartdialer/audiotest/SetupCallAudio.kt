// What the Setup page shows about call audio: how to set up Shizuku, the way to the call audio
// test, and the notice that comes with the Shizuku library.

package dev.smartdialer.audiotest

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.smartdialer.R
import dev.smartdialer.notices.NoticesActivity
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.recording.RecordingHub
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup

private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

private fun openShizuku(context: Context) {
    val open = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) ?: return
    try {
        context.startActivity(open)
    } catch (_: ActivityNotFoundException) {
        // The steps on screen say what to do.
    }
}

@Composable
internal fun SetupCallAudio(hub: RecordingHub) {
    val context = LocalContext.current
    val shizuku = hub.system.shizuku
    val state by shizuku.state.collectAsState()
    val phone by hub.phone.collectAsState()
    // Installing or starting Shizuku sends no signal.
    LifecycleResumeEffect(shizuku) {
        shizuku.refresh()
        onPauseOrDispose {}
    }
    SegmentedGroup(title = stringResource(R.string.setup_audio_title)) {
        ListRow(
            stringResource(shizukuText(state)),
            supporting = stringResource(R.string.setup_shizuku_steps),
            icon = Icons.Rounded.Terminal,
        )
        if (state == ShizukuState.NoPermission) {
            ListRow(
                stringResource(R.string.setup_shizuku_allow),
                icon = Icons.Rounded.Key,
                onClick = shizuku::requestPermission,
            )
        }
        if (state != ShizukuState.NotInstalled) {
            ListRow(
                stringResource(R.string.setup_shizuku_open),
                icon = Icons.Rounded.Terminal,
                onClick = { openShizuku(context) },
            )
        }
        val record = phone.record.map { stringResource(outputText(it)) }
        val speak = phone.speak.map { stringResource(outputText(it)) }
        val none = stringResource(R.string.setup_audio_none)
        ListRow(
            stringResource(R.string.setup_audio_test),
            supporting = stringResource(
                R.string.setup_audio_proven,
                record.joinToString().ifEmpty { none },
                speak.joinToString().ifEmpty { none },
            ),
            icon = Icons.Rounded.GraphicEq,
            onClick = { context.startActivity(Intent(context, AudioTestActivity::class.java)) },
        )
        ListRow(
            stringResource(R.string.setup_notices),
            icon = Icons.Rounded.Description,
            onClick = { context.startActivity(Intent(context, NoticesActivity::class.java)) },
        )
    }
}
