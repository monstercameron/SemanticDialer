// What the app itself says about the user's own data and about what it still needs.

package dev.smartdialer

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.smartdialer.data.RealBundle
import dev.smartdialer.data.RealData
import dev.smartdialer.platform.telecom.screening.ScreeningRole
import dev.smartdialer.storage.db.GuardedArea
import dev.smartdialer.storage.db.UnavailableReason
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/** Says once that some saved choices cannot be read. */
@Composable
internal fun SavedDataNotice(data: RealData) {
    val bundle by data.state.collectAsState()
    val opened = bundle ?: return
    // Data that cannot be opened at all has a screen of its own: [SavedDataLost].
    if (opened.unavailable == null) UnreadableDialog(opened)
}

/**
 * Whether [SavedDataLost] stands in place of the app: the saved data cannot be opened, and the user
 * has not moved on. It never stands in the way of dialing or of a call, and previews show samples.
 */
internal fun showsSavedDataLost(
    reason: UnavailableReason?,
    page: Page,
    calling: Boolean,
    preview: Boolean,
    dismissed: Boolean,
): Boolean = reason != null && !dismissed && !calling && !preview && page != Page.Keypad

/**
 * Says that the saved data cannot be opened, as after the phone lost the app's key, and offers the
 * way back: importing a backup into a new database, which leaves the old one as it is.
 */
@Composable
internal fun SavedDataLost(
    reason: UnavailableReason,
    onImport: () -> Unit,
    onKeypad: () -> Unit,
    onContinue: () -> Unit,
) {
    val why = when (reason) {
        UnavailableReason.KeyUnavailable -> R.string.saved_data_key_lost
        UnavailableReason.DatabaseUnreadable -> R.string.saved_data_damaged
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.saved_data_unavailable_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(stringResource(why))
            Text(stringResource(R.string.saved_data_recover))
            Text(stringResource(R.string.saved_data_still_works))
            ActionButton(
                stringResource(R.string.saved_data_import),
                onImport,
                Modifier.fillMaxWidth(),
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
            )
            ActionButton(
                stringResource(R.string.saved_data_keypad),
                onKeypad,
                Modifier.fillMaxWidth(),
                size = ActionSize.Medium,
            )
            ActionButton(
                stringResource(R.string.saved_data_continue),
                onContinue,
                Modifier.fillMaxWidth(),
                size = ActionSize.Medium,
            )
        }
    }
}

@Composable
private fun UnreadableDialog(opened: RealBundle) {
    var dismissed by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val unreadable = remember(opened) { opened.consent.unreadable().catch { emit(emptySet()) } }
    val areas by unreadable.collectAsState(emptySet())
    if (dismissed || areas.isEmpty()) return
    val names = areas.map { stringResource(areaName(it)) }.joinToString("\n") { "• $it" }
    AlertDialog(
        onDismissRequest = { dismissed = true },
        title = { Text(stringResource(R.string.saved_choices_unreadable_title)) },
        text = { Text(stringResource(R.string.saved_choices_unreadable_text, names)) },
        confirmButton = {
            TextButton(onClick = {
                dismissed = true
                scope.launch {
                    try {
                        areas.forEach { opened.consent.acknowledge(it) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Still unacknowledged, so it is said again the next time.
                    }
                }
            }) { Text(stringResource(R.string.saved_choices_continue)) }
        },
        dismissButton = {
            TextButton(onClick = { dismissed = true }) { Text(stringResource(R.string.saved_choices_later)) }
        },
    )
}

private fun areaName(area: GuardedArea): Int = when (area) {
    GuardedArea.RecordingChoices -> R.string.saved_area_recording
    GuardedArea.Places -> R.string.saved_area_places
    GuardedArea.PersonChoices -> R.string.saved_area_people
    GuardedArea.BlockingRules -> R.string.saved_area_blocking
}

/** On the blocking pages, while another app may be the one Android asks to screen calls. */
@Composable
internal fun ScreeningRoleNotice(role: ScreeningRole, modifier: Modifier = Modifier) {
    var wanted by remember { mutableStateOf(false) }
    fun look() {
        wanted = role.available && !role.held
    }
    LifecycleResumeEffect(role) {
        look()
        onPauseOrDispose {}
    }
    val ask = rememberLauncherForActivityResult(StartActivityForResult()) { look() }
    if (!wanted) return
    SegmentedGroup(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        ListRow(
            stringResource(R.string.screening_role_title),
            supporting = stringResource(R.string.screening_role_text),
            icon = Icons.Rounded.Shield,
            onClick = {
                try {
                    role.requestIntent()?.let(ask::launch)
                } catch (_: ActivityNotFoundException) {
                    // A phone without the question cannot give the role here.
                }
            },
        )
    }
}
