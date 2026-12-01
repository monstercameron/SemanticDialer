package dev.smartdialer.phone

import android.content.Intent
import android.os.Bundle
import android.telecom.Call
import android.telecom.VideoProfile
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import dev.smartdialer.SystemBarIcons
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.isDark
import dev.smartdialer.storage.AppStorage

/** The screen for real calls. It shows over the lock screen and closes when no call is left. */
class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // A recreated activity has already done what it was opened for.
        if (savedInstanceState == null) follow(intent)
        // Saved appearance and call choices apply as soon as they have loaded.
        val saved = AppStorage.get(this).state
        setContent {
            SmartDialerTheme(saved.shownTheme) {
                SystemBarIcons(dark = saved.shownTheme.isDark())
                val front = LiveCalls.front
                LaunchedEffect(front == null) {
                    if (front == null) {
                        // A closing screen must not keep the next call's banner away.
                        LiveCalls.showingCallScreen(false)
                        finishAndRemoveTask()
                    }
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    if (front != null) {
                        RealCallScreen(
                            front,
                            Modifier.safeDrawingPadding(),
                            answerStyle = saved.answerStyle,
                            inCallLayout = saved.inCallLayout,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    override fun onStart() {
        super.onStart()
        LiveCalls.showingCallScreen(true)
    }

    override fun onStop() {
        super.onStop()
        // Turning or folding the phone is not leaving the screen.
        if (!isChangingConfigurations) LiveCalls.showingCallScreen(false)
    }

    /** Does what a notification opened the screen for. */
    private fun follow(intent: Intent) {
        if (LiveCalls.calls.isEmpty()) clearCallNotifications(this)
        if (intent.action != ACTION_ANSWER) return
        val live = LiveCalls.byKey(intent.getIntExtra(EXTRA_CALL_KEY, 0))
        if (live?.state == Call.STATE_RINGING) live.call.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    internal companion object {
        /** Opens the screen and answers the ringing call named by [EXTRA_CALL_KEY]. */
        const val ACTION_ANSWER = "dev.smartdialer.action.ANSWER"
    }
}
