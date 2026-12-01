package dev.smartdialer.settings

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import dev.smartdialer.feature.settings.home.HearingPhone
import dev.smartdialer.feature.settings.home.HearingScreen
import dev.smartdialer.feature.settings.home.HearingState
import dev.smartdialer.feature.settings.home.Support
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The screens that can stand for [screen], the best one first. */
internal fun actionsFor(screen: HearingScreen): List<String> = when (screen) {
    HearingScreen.CallAccessibility -> listOf(
        TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS,
        TelecomManager.ACTION_SHOW_CALL_SETTINGS,
    )

    HearingScreen.Accessibility -> listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS)
}

/** Tries each of [actions] with [start] until one opens. */
internal fun openFirst(actions: List<String>, start: (String) -> Unit): Boolean = actions.any { action ->
    try {
        start(action)
        true
    } catch (missing: ActivityNotFoundException) {
        false
    } catch (refused: SecurityException) {
        false
    }
}

/** [answer] as support, or unknown when the phone will not say. */
internal fun supportOf(answer: () -> Boolean?): Support = try {
    when (answer()) {
        true -> Support.Yes
        false -> Support.No
        null -> Support.Unknown
    }
} catch (refused: SecurityException) {
    Support.Unknown
} catch (none: UnsupportedOperationException) {
    Support.Unknown
}

/** TTY and real-time text on this phone. */
internal class AndroidHearingPhone(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : HearingPhone {
    // Allowed with READ_PHONE_STATE; a refusal reads as "unknown".
    @SuppressLint("MissingPermission")
    override suspend fun read(): HearingState = withContext(io) {
        HearingState(
            tty = supportOf { context.getSystemService(TelecomManager::class.java)?.isTtySupported },
            rtt = supportOf { context.getSystemService(TelephonyManager::class.java)?.isRttSupported },
        )
    }

    override fun open(screen: HearingScreen): Boolean = openFirst(actionsFor(screen)) {
        context.startActivity(Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
