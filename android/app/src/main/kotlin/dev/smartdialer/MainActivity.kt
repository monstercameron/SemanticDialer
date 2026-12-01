package dev.smartdialer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.ViewModel
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Keeps the sample data and the back stack while the window turns, folds or resizes. */
class ShellViewModel : ViewModel() {
    val state = AppState()
    val navigator = Navigator()
}

class MainActivity : ComponentActivity() {
    private val model by viewModels<ShellViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity keeps where the user is; only a fresh start reads the extras.
        if (savedInstanceState == null) applyExtras(intent)
        setContent {
            CompositionLocalProvider(LocalAppState provides model.state) {
                SmartDialerTheme(model.state.theme) { AppShell(model.navigator) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyExtras(intent)
    }

    /**
     * Optional extras for automated screenshots:
     * `adb shell am start -n dev.smartdialer/.MainActivity --es page InCall --ez dark true`
     */
    private fun applyExtras(intent: Intent) {
        val name = intent.getStringExtra(EXTRA_PAGE)
        Page.entries.firstOrNull { it.name == name }?.let { model.navigator.switchTab(it) }
        if (intent.hasExtra(EXTRA_DARK)) {
            val mode = if (intent.getBooleanExtra(EXTRA_DARK, false)) ThemeMode.Dark else ThemeMode.Light
            model.state.theme = model.state.theme.copy(mode = mode)
        }
    }

    private companion object {
        const val EXTRA_PAGE = "page"
        const val EXTRA_DARK = "dark"
    }
}
