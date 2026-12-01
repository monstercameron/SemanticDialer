package dev.smartdialer.platform.audio.shizuku

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
private const val PERMISSION_REQUEST = 4_201

/** [ShizukuApi] from the Shizuku library. Make one for the process: its listeners stay. */
internal class AndroidShizukuApi(private val context: Context) : ShizukuApi {
    override fun installed(): Boolean = try {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, PackageManager.PackageInfoFlags.of(0))
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    override fun running(): Boolean = Shizuku.pingBinder()

    override fun version(): Int = if (Shizuku.isPreV11()) 0 else Shizuku.getVersion()

    override fun allowed(): Boolean = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

    override fun requestPermission() = Shizuku.requestPermission(PERMISSION_REQUEST)

    override fun watch(changed: () -> Unit) {
        // Sticky: also runs at once when Shizuku is already connected.
        Shizuku.addBinderReceivedListenerSticky { changed() }
        Shizuku.addBinderDeadListener { changed() }
        Shizuku.addRequestPermissionResultListener { _, _ -> changed() }
    }
}
