package dev.smartdialer.permissions

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.smartdialer.audiotest.AudioTestActivity
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.ui.nav.Page

/**
 * Turns a [Fix] into the Android screen or app page that does it. Create it while [activity] is
 * being constructed, so that answers reach it after the activity is recreated.
 */
internal class FixLauncher(
    private val activity: ComponentActivity,
    private val permissions: () -> PermissionsViewModel,
    private val openPage: (Page) -> Unit,
    private val onChanged: () -> Unit,
) {
    private val question =
        activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            permissions().answered(results, explainable(results.keys))
        }

    private val role =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { onChanged() }

    fun fix(fix: Fix) {
        when (fix) {
            Fix.BecomeDefaultDialer -> askForPhoneRole()

            is Fix.GrantPermissions -> permissions().request(fix.permissions)

            // Shizuku is explained on the setup page.
            Fix.StartShizuku -> openPage(Page.Setup)

            Fix.RunAudioTest -> activity.startActivity(Intent(activity, AudioTestActivity::class.java))

            is Fix.ImportModel -> openPage(Page.OfflineData)
        }
    }

    /** Does what the permission flow needs from the activity. */
    fun perform(step: PermissionStep) {
        when (step) {
            is PermissionStep.Ask -> {
                permissions().asked(explainable(step.permissions))
                question.launch(step.permissions.toTypedArray())
            }

            PermissionStep.OpenSettings -> {
                permissions().settingsOpened()
                openAppSettings()
            }
        }
    }

    private fun explainable(names: Set<String>): Set<String> =
        names.filter(activity::shouldShowRequestPermissionRationale).toSet()

    private fun askForPhoneRole() {
        val roles = activity.getSystemService(RoleManager::class.java) ?: return
        if (!roles.isRoleAvailable(RoleManager.ROLE_DIALER)) return
        try {
            role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_DIALER))
        } catch (missing: ActivityNotFoundException) {
            // A device without the question cannot change its phone app here.
        }
    }

    private fun openAppSettings() {
        val details = Uri.fromParts("package", activity.packageName, null)
        try {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, details))
        } catch (missing: ActivityNotFoundException) {
            // The pause stays on screen with its reason.
        }
    }
}
