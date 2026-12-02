package dev.smartdialer

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.smartdialer.aftercall.ACTION_OPEN_NOTES
import dev.smartdialer.aftercall.EXTRA_NOTES_CALL
import dev.smartdialer.assistant.ACTION_OPEN_MESSAGE
import dev.smartdialer.assistant.EXTRA_MESSAGE
import dev.smartdialer.audiotest.SetupCallAudio
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.everyday.LocalNumberLookups
import dev.smartdialer.feature.everyday.NumberLookups
import dev.smartdialer.feature.places.LocalPlacesDevice
import dev.smartdialer.feature.settings.home.LocalHearingPhone
import dev.smartdialer.feature.settings.ports.LocalSettingsPorts
import dev.smartdialer.feature.settings.setup.LocalSetupExtras
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.permissions.FixLauncher
import dev.smartdialer.permissions.PermissionsViewModel
import dev.smartdialer.phone.AndroidDialer
import dev.smartdialer.phone.DialerInCallService
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.phone.PhoneSetup
import dev.smartdialer.phone.clearCallNotifications
import dev.smartdialer.settings.AndroidHearingPhone
import dev.smartdialer.storage.AppStorage
import dev.smartdialer.storage.StorageProblem
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.fold.DeviceHinge
import dev.smartdialer.ui.fold.offHinge
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Opens the blocking page, from the notification that counts blocked spam calls. */
internal const val ACTION_OPEN_BLOCKING = "dev.smartdialer.action.OPEN_BLOCKING"

/** Keeps the back stack while the window turns, folds or resizes. */
class ShellViewModel(application: Application) : AndroidViewModel(application) {
    private val bridge = SampleRouteBridge { application.appGraph.storage.state }

    /** The app starts on the user's own data; sample pages are previews opened from there. */
    val navigator = Navigator(homeOrigin = DataOrigin.Real, bridge = bridge)

    /** Opens [page] as a sample preview, with the real Home behind it. */
    fun preview(page: Page) {
        navigator.showTab(Page.Home)
        navigator.openSample(bridge.destination(page, DataOrigin.Sample))
    }
}

class MainActivity : ComponentActivity() {
    private val model by viewModels<ShellViewModel>()
    private val graph by lazy { appGraph }
    private val storage by lazy { graph.storage }
    private val dialer by lazy { AndroidDialer(this) }
    private val setup = PhoneSetup(this)
    private val permissions by viewModels<PermissionsViewModel> {
        val graph = appGraph
        viewModelFactory { initializer { PermissionsViewModel(graph::isGranted, graph::deviceChanged) } }
    }
    private val fixes = FixLauncher(
        this,
        permissions = { permissions },
        openPage = { model.navigator.open(it) },
        onChanged = { graph.deviceChanged() },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity keeps where the user is; only a fresh start reads the intent.
        if (savedInstanceState == null) follow(intent)
        graph.realData.start()
        setContent {
            AfterFirstFrame {
                // A process that ended during a call may have left its notifications behind.
                if (LiveCalls.calls.isEmpty()) clearCallNotifications(this@MainActivity)
                // Takes up whatever recordings still wait to be written down.
                graph.recording.start()
                // And the voicemail that came without words.
                graph.voicemailText.start()
            }
            // The sample state reads from disk when made, so nothing asks for it outside a preview.
            val sampleState = remember { LocalAppState providesComputed { storage.state } }
            val moreSetup = remember { setupExtras(graph, setup) }
            val hearing = remember { AndroidHearingPhone(applicationContext) }
            val lookups = remember { NumberLookups(graph::lookUpNumber) }
            val permissionStep by permissions.step.collectAsState()
            LaunchedEffect(permissionStep) { permissionStep?.let(fixes::perform) }
            val samplePorts = LocalSettingsPorts.current
            val ports = remember(samplePorts) { graph.settingsPorts(samplePorts) }
            val opened by graph.realData.state.collectAsState()
            val appearance by graph.realData.repositories.settings.appearance.value.collectAsState()
            val preview = model.navigator.route.origin == DataOrigin.Sample
            val theme = if (preview) storage.state.shownTheme else appearance.theme()
            CompositionLocalProvider(
                sampleState,
                LocalNumberLookups provides lookups,
                LocalFeatures provides graph.features,
                LocalTimeSource provides graph.time,
                LocalFix provides fixes::fix,
                LocalSettingsPorts provides ports,
                LocalPlacesDevice provides graph.placesDevice,
                LocalSetupExtras provides moreSetup,
                LocalHearingPhone provides hearing,
            ) {
                SmartDialerTheme(theme) {
                    // Reading the saved data takes a moment. Until it is in place the window
                    // shows only its background, so that it is not drawn twice. The keypad
                    // needs none of it, and calling must not wait for it.
                    val waiting = if (preview) !storage.ready else opened == null
                    var lostSeen by rememberSaveable { mutableStateOf(false) }
                    val lost = opened?.unavailable?.takeIf {
                        showsSavedDataLost(
                            it,
                            model.navigator.current,
                            calling = LiveCalls.calls.isNotEmpty(),
                            preview = preview,
                            dismissed = lostSeen,
                        )
                    }
                    if (waiting && model.navigator.current != Page.Keypad) {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {}
                    } else if (lost != null) {
                        SavedDataLost(
                            lost,
                            onImport = {
                                lostSeen = true
                                model.navigator.open(Page.OfflineData)
                            },
                            onKeypad = { model.navigator.switchTab(Page.Keypad) },
                            onContinue = { lostSeen = true },
                        )
                        setup.Dialog()
                    } else {
                        DeviceHinge {
                            Box {
                                AppShell(model.navigator, graph, theme, model::preview)
                                // A real call stays reachable from anywhere in the app.
                                if (LiveCalls.calls.isNotEmpty()) {
                                    Box(
                                        Modifier.align(Alignment.TopCenter).fillMaxWidth().offHinge(),
                                        contentAlignment = Alignment.TopCenter,
                                    ) {
                                        ActionButton(
                                            stringResource(R.string.return_to_call),
                                            { DialerInCallService.showCall(this@MainActivity) },
                                            Modifier.statusBarsPadding(),
                                            icon = Icons.Rounded.Call,
                                            style = ActionStyle.Call,
                                            size = ActionSize.Medium,
                                        )
                                    }
                                }
                            }
                        }
                        if (preview) StorageNotice(storage)
                        // Nothing gets in the way of dialing or of a call.
                        if (model.navigator.current != Page.Keypad && LiveCalls.calls.isEmpty()) {
                            SavedDataNotice(graph.realData)
                        }
                        setup.Dialog()
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // What the activity was last opened for decides whether setup questions may be asked.
        setIntent(intent)
        follow(intent)
    }

    override fun onResume() {
        super.onResume()
        // Permissions and the phone app role may have been changed while the app was away.
        graph.deviceChanged()
        // Resume interrupted picture edits and follow any renamed contacts.
        graph.followRenamedContacts()
        // Asked again when the answer is in, as a call may have come meanwhile.
        setup.offer { isDial(intent) || model.navigator.current == Page.Keypad || LiveCalls.calls.isNotEmpty() }
    }

    private fun isDial(intent: Intent) = isDialRequest(intent.action, intent.data?.scheme)

    /** Opens a real page directly for installed tests of the page's production wiring. */
    internal fun openRealPageForTest(page: Page) {
        check(BuildConfig.DEBUG)
        setup.stepAside()
        model.navigator.showTab(Page.Home)
        model.navigator.open(page)
    }

    /** A dial request is shown at once; anything else waits for the saved data. */
    private fun follow(intent: Intent) {
        val notes = intent.getStringExtra(EXTRA_NOTES_CALL).takeIf { intent.action == ACTION_OPEN_NOTES }
        val message = intent.getStringExtra(EXTRA_MESSAGE).takeIf { intent.action == ACTION_OPEN_MESSAGE }
        if (notes != null) {
            model.navigator.showTab(Page.Home)
            model.navigator.open(Destination.CallNotes(CallId(notes)))
        } else if (message != null) {
            model.navigator.showTab(Page.Home)
            model.navigator.open(Destination.Message(MessageId(message)))
        } else if (intent.action == ACTION_OPEN_BLOCKING) {
            model.navigator.showTab(Page.Home)
            model.navigator.open(Page.Blocking)
        } else if (isDial(intent)) {
            setup.stepAside()
            openKeypad(intent)
        } else {
            screenshotRequest(
                BuildConfig.DEBUG,
                page = { intent.getStringExtra(EXTRA_PAGE) },
                dark = { if (intent.hasExtra(EXTRA_DARK)) intent.getBooleanExtra(EXTRA_DARK, false) else null },
            )?.takeIf { it.page != null || it.dark != null }?.let { storage.whenReady { apply(it) } }
        }
    }

    /** A dial request from a link or another app. It fills in the keypad and never calls. */
    private fun openKeypad(intent: Intent) {
        val number = dialRequestNumber(intent.data?.scheme, intent.data?.schemeSpecificPart)
        model.navigator.showTab(Destination.Keypad(number.takeIf { it.isNotEmpty() }?.let(::PhoneNumber)))
        dialer.blockedReason()?.let {
            Toast.makeText(this, getString(R.string.keypad_blocked, it), Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Extras for automated screenshots, in debug builds only, since any app can send them. The page
     * opens as a sample preview:
     * `adb shell am start -n dev.smartdialer/.MainActivity --es page InCall --ez dark true`
     */
    private fun apply(wanted: ScreenshotRequest) {
        wanted.page?.let { model.preview(it) }
        wanted.dark?.let { storage.state.previewMode = if (it) ThemeMode.Dark else ThemeMode.Light }
    }

    private companion object {
        const val EXTRA_PAGE = "page"
        const val EXTRA_DARK = "dark"
    }
}

/** Runs [work] once, after the first frame has been drawn, so that it does not hold that frame up. */
@Composable
private fun AfterFirstFrame(work: () -> Unit) {
    LaunchedEffect(Unit) {
        // The first call returns as the first frame begins, the second once it has been drawn.
        withFrameNanos {}
        withFrameNanos {}
        work()
    }
}

/** What the app adds to the setup page. */
private fun setupExtras(graph: AppGraph, setup: PhoneSetup): @Composable () -> Unit = {
    setup.FullScreenWarning()
    setup.RingingWarning()
    SetupCallAudio(graph.recording)
}

@StringRes
private fun storageProblemText(problem: StorageProblem): Int = when (problem) {
    StorageProblem.Unreadable -> R.string.storage_unreadable
    StorageProblem.Unopened -> R.string.storage_unopened
    StorageProblem.Unsaved -> R.string.storage_unsaved
}

/** Says once when something could not be read or saved. */
@Composable
private fun StorageNotice(storage: AppStorage) {
    val context = LocalContext.current
    val notice = storage.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            storage.takeNotice()?.let {
                Toast.makeText(context, storageProblemText(it), Toast.LENGTH_LONG).show()
            }
        }
    }
}
