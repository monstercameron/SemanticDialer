package dev.smartdialer.platform.audio.service

import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper

internal const val SHELL_PACKAGE = "com.android.shell"
internal const val SHELL_UID = 2_000

/**
 * A context that says it is the shell. Shizuku gives the service a context of this app's package,
 * but the process runs as the shell, and the audio server rejects a package that does not belong to
 * the caller.
 */
internal class ShellContext(base: Context) : ContextWrapper(base) {
    override fun getPackageName(): String = SHELL_PACKAGE

    override fun getOpPackageName(): String = SHELL_PACKAGE

    override fun getAttributionSource(): AttributionSource =
        AttributionSource.Builder(SHELL_UID).setPackageName(SHELL_PACKAGE).build()

    override fun getApplicationContext(): Context = this
}
