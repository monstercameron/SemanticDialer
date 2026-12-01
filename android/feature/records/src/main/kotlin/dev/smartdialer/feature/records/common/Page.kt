package dev.smartdialer.feature.records.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.feature.records.R
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.nav.LocalTimeSource
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

/** The words for a [Notice]. */
@Composable
internal fun noticeText(notice: Notice): String = when (notice) {
    is Notice.CalendarPreview -> stringResource(R.string.records_preview_calendar, isolate(notice.title))

    Notice.TextPreview -> stringResource(R.string.records_preview_text)

    Notice.VoicemailPreview -> stringResource(R.string.records_preview_voicemail)

    Notice.NoMessagingApp -> stringResource(R.string.records_no_messaging_app)

    Notice.NoCalendarApp -> stringResource(R.string.records_no_calendar_app)

    Notice.ShareFailed -> stringResource(R.string.records_share_failed)

    Notice.NotDefaultDialer -> stringResource(R.string.records_call_not_default)

    Notice.SimUnknown -> stringResource(R.string.records_call_sim_unknown)

    Notice.NoCallPermission -> stringResource(R.string.records_call_no_permission)

    Notice.CallFailed -> stringResource(R.string.records_call_failed)

    is Notice.VoicemailNotSetUp -> stringResource(
        if (notice.settingsOpened) {
            R.string.records_voicemail_setting_open
        } else {
            R.string.records_voicemail_not_set
        },
    )

    Notice.SaveFailed -> stringResource(R.string.records_save_failed)

    Notice.VoicemailFetching -> stringResource(R.string.records_voicemail_fetching)

    Notice.VoicemailNotDownloaded -> stringResource(R.string.records_voicemail_not_downloaded)

    Notice.VoicemailGone -> stringResource(R.string.records_message_gone)

    Notice.VoicemailUnavailable -> stringResource(R.string.records_voicemail_unavailable)

    Notice.VoicemailNotDeleted -> stringResource(R.string.records_messages_delete_failed)
}

/** The time now, renewed when the page is resumed and after midnight, so "Today" stays right. */
@Composable
internal fun rememberNow(): Instant {
    val time = LocalTimeSource.current
    var now by remember(time) { mutableStateOf(time.now()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { now = time.now() }
    LaunchedEffect(time, now) {
        delay(untilTomorrow(time))
        now = time.now()
    }
    return now
}

private fun untilTomorrow(time: TimeSource): Long {
    val local = time.now().atZone(time.zone())
    val midnight = local.toLocalDate().plusDays(1).atStartOfDay(local.zone)
    return Duration.between(local, midnight).toMillis().coerceAtLeast(1_000)
}

/**
 * Tells a page's [model] when its page leaves the screen: [onHidden] runs when the page is no
 * longer composed for it, or the app is stopped. Rotating or folding, which only draws the page
 * again, is not leaving.
 */
@Composable
internal fun OnPageHidden(model: Any, onHidden: () -> Unit) {
    val activity = LocalContext.current.activity()
    val hidden by rememberUpdatedState(onHidden)
    DisposableEffect(model) {
        // This model's own callback: by the time it runs, the page may already show another's.
        val own = onHidden
        onDispose { if (activity?.isChangingConfigurations != true) own() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (activity?.isChangingConfigurations != true) hidden()
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
