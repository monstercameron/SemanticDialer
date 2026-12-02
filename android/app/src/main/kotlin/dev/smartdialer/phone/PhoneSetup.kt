package dev.smartdialer.phone

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import dev.smartdialer.R
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Asking, once each, for what the phone app needs and Android has not already given it.

/** What the phone app still has to ask for. */
internal enum class SetupStep { AskPermissions, ExplainFullScreen }

/** What decides whether to ask now. */
internal data class SetupSituation(
    val defaultDialer: Boolean,
    /** A call is on, or the app was opened to dial: nothing may get in the way. */
    val busy: Boolean,
    val permissionsMissing: Boolean,
    val askedPermissions: Boolean,
    val fullScreenAllowed: Boolean,
    val explainedFullScreen: Boolean,
)

/** The next thing to ask, if any. Nothing is asked until the app is the phone app. */
internal fun setupStep(now: SetupSituation): SetupStep? = when {
    !now.defaultDialer || now.busy -> null
    now.permissionsMissing && !now.askedPermissions -> SetupStep.AskPermissions
    !now.fullScreenAllowed && !now.explainedFullScreen -> SetupStep.ExplainFullScreen
    else -> null
}

/** Android gives these with the phone app role; they are asked for only if one is missing anyway. */
private val NEEDED = listOf(
    Manifest.permission.POST_NOTIFICATIONS,
    Manifest.permission.CALL_PHONE,
    Manifest.permission.READ_PHONE_STATE,
    Manifest.permission.READ_CALL_LOG,
    Manifest.permission.WRITE_CALL_LOG,
)

private const val ASKED_PERMISSIONS = "asked_permissions"
private const val EXPLAINED_FULL_SCREEN = "explained_full_screen"
private const val SETUP_PREFERENCES = "phone_setup"
private const val RINGING_NOTIFICATION_FAILED = "ringing_notification_failed"

internal fun noteRingingNotificationFailure(context: Context) {
    context.getSharedPreferences(SETUP_PREFERENCES, Context.MODE_PRIVATE)
        .edit().putBoolean(RINGING_NOTIFICATION_FAILED, true).apply()
}

internal fun hasRingingNotificationFailure(context: Context): Boolean =
    context.getSharedPreferences(SETUP_PREFERENCES, Context.MODE_PRIVATE)
        .getBoolean(RINGING_NOTIFICATION_FAILED, false)

/** Runs the questions for [activity]. Create it while the activity is being constructed. */
internal class PhoneSetup(private val activity: ComponentActivity) {
    private var explaining by mutableStateOf(false)
    private var fullScreenMissing by mutableStateOf(false)
    private var ringingNotificationFailed by mutableStateOf(false)
    private val request =
        activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    private val asked by lazy { activity.getSharedPreferences(SETUP_PREFERENCES, Context.MODE_PRIVATE) }
    private var looking: Job? = null

    /**
     * Asks the next question, unless [busy]. What decides it is read off the main thread, as it
     * comes from disk and from other processes; [busy] is asked on the main thread after that.
     */
    fun offer(busy: () -> Boolean) {
        looking?.cancel()
        looking = activity.lifecycleScope.launch {
            val (now, missing) = withContext(Dispatchers.IO) { look() }
            fullScreenMissing = now.defaultDialer && !now.fullScreenAllowed
            ringingNotificationFailed = now.defaultDialer && hasRingingNotificationFailure(activity)
            when (setupStep(now.copy(busy = busy()))) {
                SetupStep.AskPermissions -> {
                    asked.edit().putBoolean(ASKED_PERMISSIONS, true).apply()
                    request.launch(missing.toTypedArray())
                }

                SetupStep.ExplainFullScreen -> explaining = true

                null -> Unit
            }
        }
    }

    /** The situation as far as the phone knows it, and the permissions that are missing. Blocks. */
    private fun look(): Pair<SetupSituation, List<String>> {
        val missing = NEEDED.filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        val telecom = activity.getSystemService(TelecomManager::class.java)
        val notifications = activity.getSystemService(NotificationManager::class.java)
        val now = SetupSituation(
            defaultDialer = telecom?.defaultDialerPackage == activity.packageName,
            busy = false,
            permissionsMissing = missing.isNotEmpty(),
            askedPermissions = asked.getBoolean(ASKED_PERMISSIONS, false),
            fullScreenAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                notifications.canUseFullScreenIntent(),
            explainedFullScreen = asked.getBoolean(EXPLAINED_FULL_SCREEN, false),
        )
        return now to missing
    }

    /** Takes a question off the screen without counting it as answered. */
    fun stepAside() {
        looking?.cancel()
        explaining = false
    }

    @Composable
    fun FullScreenWarning() {
        if (!fullScreenMissing) return
        SegmentedGroup {
            ListRow(
                stringResource(R.string.full_screen_title),
                supporting = stringResource(R.string.full_screen_text),
                onClick = ::openFullScreenSettings,
            )
        }
    }

    @Composable
    fun RingingWarning() {
        if (!ringingNotificationFailed) return
        SegmentedGroup {
            ListRow(
                stringResource(R.string.ringing_notification_warning_title),
                supporting = stringResource(R.string.ringing_notification_warning_text),
                onClick = {
                    try {
                        activity.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName),
                        )
                    } catch (_: ActivityNotFoundException) {
                        // The instructions still show on the setup page.
                    }
                },
            )
        }
    }

    @Composable
    fun Dialog() {
        if (!explaining) return
        AlertDialog(
            onDismissRequest = ::answered,
            title = { Text(stringResource(R.string.full_screen_title)) },
            text = { Text(stringResource(R.string.full_screen_text)) },
            confirmButton = {
                TextButton(onClick = {
                    answered()
                    openFullScreenSettings()
                }) { Text(stringResource(R.string.full_screen_open)) }
            },
            dismissButton = {
                TextButton(onClick = ::answered) { Text(stringResource(R.string.full_screen_later)) }
            },
        )
    }

    private fun answered() {
        explaining = false
        asked.edit().putBoolean(EXPLAINED_FULL_SCREEN, true).apply()
    }

    private fun openFullScreenSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        try {
            activity.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.fromParts("package", activity.packageName, null),
                ),
            )
        } catch (missing: ActivityNotFoundException) {
            // Without the page, calls still arrive as a banner or on the lock screen.
        }
    }
}
