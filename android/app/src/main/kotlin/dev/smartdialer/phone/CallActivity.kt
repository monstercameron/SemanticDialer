package dev.smartdialer.phone

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.smartdialer.SystemBarIcons
import dev.smartdialer.appGraph
import dev.smartdialer.callscreen.CallScreenViewModel
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.isDark
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.feature.calls.LiveCallScreen
import dev.smartdialer.feature.calls.LocalLiveCallSupport
import dev.smartdialer.model.CallState
import dev.smartdialer.theme

/** The screen for real calls. It shows over the lock screen and closes when no call is left. */
class CallActivity : ComponentActivity() {
    private val gateway by lazy { appGraph.telecom(DataOrigin.Real) }
    private val shown by viewModels<CallScreenViewModel> {
        val graph = appGraph
        viewModelFactory { initializer { graph.callScreenModel() } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // A recreated activity has already done what it was opened for.
        if (savedInstanceState == null) follow(intent)
        // Saved appearance and call choices apply as soon as they have loaded.
        val data = appGraph.realData
        data.start()
        val appearance = data.repositories.settings.appearance.value
        setContent {
            val look by appearance.collectAsState()
            val theme = look.theme()
            SmartDialerTheme(theme) {
                val calls by gateway.calls.collectAsState()
                val callers by shown.support.callers.collectAsState()
                // A portrait that fills the screen is dark whatever the theme.
                val portrait = calls.any {
                    it.state == CallState.Ringing && callers[it.id]?.picture?.portrait?.fullScreen == true
                }
                SystemBarIcons(dark = portrait || theme.isDark())
                val over = calls.isEmpty()
                LaunchedEffect(over) {
                    if (over) {
                        // A closing screen must not keep the next call's banner away.
                        LiveCalls.showingCallScreen(false)
                        finishAndRemoveTask()
                    }
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
                    CompositionLocalProvider(LocalLiveCallSupport provides shown.support) {
                        LiveCallScreen(
                            gateway,
                            appGraph.time,
                            answerStyle = look.answerStyle,
                            inCallLayout = look.inCallLayout,
                            spam = shown.support.support.spam,
                            insets = Modifier.safeDrawingPadding(),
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
        // The gateway answers only a call that is still ringing.
        gateway.send(callId(intent.getIntExtra(EXTRA_CALL_KEY, 0)), CallAction.Answer)
    }

    internal companion object {
        /** Opens the screen and answers the ringing call named by [EXTRA_CALL_KEY]. */
        const val ACTION_ANSWER = "dev.smartdialer.action.ANSWER"
    }
}
