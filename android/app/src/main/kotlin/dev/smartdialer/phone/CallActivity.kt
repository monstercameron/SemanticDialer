package dev.smartdialer.phone

import android.os.Bundle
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
        // Saved appearance and call choices apply as soon as they have loaded.
        val saved = AppStorage.get(this).state
        setContent {
            SmartDialerTheme(saved.shownTheme) {
                SystemBarIcons(dark = saved.shownTheme.isDark())
                val front = LiveCalls.front
                LaunchedEffect(front == null) { if (front == null) finishAndRemoveTask() }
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
}
