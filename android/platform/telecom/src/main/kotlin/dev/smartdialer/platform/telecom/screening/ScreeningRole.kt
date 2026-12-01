package dev.smartdialer.platform.telecom.screening

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent

/**
 * The call screening ("caller ID and spam") role. While another app holds it, Android asks that app
 * instead of this one, and Android's verification of caller numbers is documented as tied to it.
 */
class ScreeningRole(context: Context) {
    private val roles = context.getSystemService(RoleManager::class.java)

    val available: Boolean get() = roles?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true

    val held: Boolean get() = roles?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true

    /** Start this from an activity for a result to ask for the role. Null when it cannot be asked. */
    fun requestIntent(): Intent? =
        if (available) roles?.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING) else null
}
