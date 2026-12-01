package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.ui.a11y.announceChanges
import kotlinx.coroutines.delay

private const val NOTICE_MILLIS = 2_500L

/** A short message on the call screen itself, which also shows over the lock screen. */
internal class Notice {
    var taps by mutableIntStateOf(0)
        private set
    var visible by mutableStateOf(false)

    fun show() {
        taps++
    }
}

@Composable
internal fun rememberNotice(): Notice {
    val notice = remember { Notice() }
    LaunchedEffect(notice.taps) {
        if (notice.taps > 0) {
            notice.visible = true
            delay(NOTICE_MILLIS)
            notice.visible = false
        }
    }
    return notice
}

/** Says "Not enabled yet". Keeps its height when empty, so no button moves under a finger. */
@Composable
internal fun NoticeLine(notice: Notice) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = if (notice.visible) colors.inverseSurface else Color.Transparent,
            contentColor = colors.inverseOnSurface,
        ) {
            Text(
                if (notice.visible) stringResource(R.string.calls_not_enabled) else "",
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp).announceChanges(),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
