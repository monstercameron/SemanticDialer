package dev.smartdialer.phone

import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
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
import dev.smartdialer.model.CallId
import dev.smartdialer.theme
import dev.smartdialer.ui.fold.DeviceHinge

/** How much of the screen a video call's pictures take. */
private const val VIDEO_SHARE = 0.4f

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
        follow(intent, recreated = savedInstanceState != null)
        // Whatever this screen is made from again, it asks for nothing.
        setIntent(Intent(intent).setAction(null))
        // Saved appearance and call choices apply as soon as they have loaded.
        val data = appGraph.realData
        data.start()
        val appearance = data.repositories.settings.appearance.value
        setContent {
            val look by appearance.collectAsState()
            val theme = look.theme()
            SmartDialerTheme(theme) {
                val calls by gateway.calls.collectAsState()
                // A portrait that fills the screen is dark whatever the theme.
                var portrait by remember { mutableStateOf(false) }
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
                        DeviceHinge {
                            val video = rememberVideoCall(calls)
                            Column {
                                // A video call's pictures stand above the call controls.
                                if (video != null) {
                                    CallVideo(video, Modifier.fillMaxWidth().weight(VIDEO_SHARE).statusBarsPadding())
                                }
                                Box(Modifier.weight(1f - VIDEO_SHARE)) {
                                    LiveCallScreen(
                                        gateway,
                                        appGraph.time,
                                        answerStyle = look.answerStyle,
                                        inCallLayout = look.inCallLayout,
                                        spam = shown.support.support.spam,
                                        insets = Modifier.safeDrawingPadding(),
                                        onAddCall = ::addCall,
                                        defaultReplies = stringArrayResource(
                                            dev.smartdialer.feature.settings.R.array.settings_default_replies,
                                        ).toList(),
                                        theme = theme,
                                        onPortrait = { portrait = it },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Add call, pressed on the screen of the call [id]. */
    private fun addCall(id: CallId) = openKeypadToAddCall {
        mayAddCallTo(gateway.calls.value, id, LiveCalls.service?.mayAddCall() == true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent, recreated = false)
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
    private fun follow(intent: Intent, recreated: Boolean) {
        if (LiveCalls.calls.isEmpty()) clearCallNotifications(this)
        val request = ScreenRequest(
            action = intent.action,
            key = intent.getIntExtra(EXTRA_CALL_KEY, 0),
            ticket = intent.getStringExtra(EXTRA_CALL_TICKET),
            fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0,
            recreated = recreated,
        )
        val screen = callToScreen(request, LiveCalls.screens)
        if (screen != null) {
            appGraph.screenFromNotification(callId(screen))
            return
        }
        val key = callToAnswer(request, LiveCalls.answers) ?: return
        Log.i(TAG, "Answer pressed on a notification")
        // The gateway answers only a call that is still ringing, or hands over the assistant's.
        gateway.send(callId(key), CallAction.Answer)
    }

    internal companion object {
        private const val TAG = "SmartDialerCalls"

        /** Opens the screen and answers the ringing call named by [EXTRA_CALL_KEY]. */
        const val ACTION_ANSWER = "dev.smartdialer.action.ANSWER"

        /** Opens the screen and asks the assistant to screen the named ringing call. */
        const val ACTION_SCREEN = "dev.smartdialer.action.SCREEN"
    }
}
