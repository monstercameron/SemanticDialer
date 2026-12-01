package dev.smartdialer.platform.audio.shizuku

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.security.MessageDigest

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

    // Without the app's package, as with a server built into the system, it cannot be told apart
    // from another, so there is no identity.
    override fun identity(): String? {
        val flags = PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val manager = try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, flags)
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val signers = manager.signingInfo?.apkContentsSigners.orEmpty()
        if (signers.isEmpty()) return null
        val signer = MessageDigest.getInstance("SHA-256").run {
            signers.forEach { update(it.toByteArray()) }
            digest().joinToString("") { "%02x".format(it) }
        }
        return "uid ${Shizuku.getUid()}, api ${Shizuku.getVersion()}.${Shizuku.getServerPatchVersion()}, " +
            "context ${Shizuku.getSELinuxContext()}, app ${manager.longVersionCode}, signer $signer"
    }

    override fun watch(changed: () -> Unit) {
        // Sticky: also runs at once when Shizuku is already connected.
        Shizuku.addBinderReceivedListenerSticky { changed() }
        Shizuku.addBinderDeadListener { changed() }
        Shizuku.addRequestPermissionResultListener { _, _ -> changed() }
    }
}
