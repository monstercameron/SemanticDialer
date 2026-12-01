package dev.smartdialer

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.phone.DialerInCallService
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.storage.AppStorage
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Keeps the back stack while the window turns, folds or resizes. */
class ShellViewModel : ViewModel() {
    val navigator = Navigator()
}

class MainActivity : ComponentActivity() {
    private val model by viewModels<ShellViewModel>()
    private val storage by lazy { AppStorage.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity keeps where the user is; only a fresh start reads the intent.
        if (savedInstanceState == null) applyWhenReady(intent)
        setContent {
            val state = storage.state
            CompositionLocalProvider(LocalAppState provides state) {
                SmartDialerTheme(state.shownTheme) {
                    // Reading the saved data takes a moment. Until it is in place the window
                    // shows only its background, so nothing can be changed and then replaced.
                    if (!storage.ready) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {}
                    } else {
                        Box {
                            AppShell(model.navigator)
                            // A real call stays reachable from anywhere in the app.
                            if (LiveCalls.calls.isNotEmpty()) {
                                ActionButton(
                                    "Return to call",
                                    { DialerInCallService.showCall(this@MainActivity) },
                                    Modifier.align(Alignment.TopCenter).statusBarsPadding(),
                                    icon = Icons.Rounded.Call,
                                    style = ActionStyle.Call,
                                    size = ActionSize.Medium,
                                )
                            }
                        }
                        StorageNotice(storage)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyWhenReady(intent)
    }

    private fun applyWhenReady(intent: Intent) = storage.whenReady { apply(intent) }

    private fun apply(intent: Intent) {
        if (intent.action == Intent.ACTION_DIAL) openKeypad(intent) else applyExtras(intent)
    }

    /** A dial request from a link or another app. It fills in the keypad and never calls. */
    private fun openKeypad(intent: Intent) {
        val number = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
            // Pauses and extensions are not dialable here, so only the number itself is kept.
            .substringBefore(';').substringBefore(',')
            .filter { it in "0123456789*#+" }
        if (number.isNotEmpty()) storage.state.dialRequest = number
        model.navigator.switchTab(Page.Keypad)
        Toast.makeText(this, R.string.preview_no_calls, Toast.LENGTH_LONG).show()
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
            storage.state.previewMode = mode
        }
    }

    private companion object {
        const val EXTRA_PAGE = "page"
        const val EXTRA_DARK = "dark"
    }
}

/** Says once when something could not be read or saved. */
@Composable
private fun StorageNotice(storage: AppStorage) {
    val context = LocalContext.current
    val notice = storage.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            storage.takeNotice()?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
    }
}
