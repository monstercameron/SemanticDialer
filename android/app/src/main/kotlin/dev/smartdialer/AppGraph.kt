package dev.smartdialer

import android.app.Application
import android.content.pm.PackageManager
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.androiddata.valueOrNull
import dev.smartdialer.data.realRepositories
import dev.smartdialer.domain.capability.DefaultFeatureRegistry
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.RandomIds
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.features.CheckingProbes
import dev.smartdialer.features.DATA_READ_PERMISSIONS
import dev.smartdialer.features.DATA_WRITE_PERMISSIONS
import dev.smartdialer.features.DeviceChanges
import dev.smartdialer.features.featureSpecs
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.sample.SampleIds
import dev.smartdialer.sample.SampleRepositories
import dev.smartdialer.storage.AppStorage
import dev.smartdialer.telecom.AndroidPhoneSystem
import dev.smartdialer.telecom.RealTelecomGateway
import dev.smartdialer.telecom.SamplePhone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import dev.smartdialer.sample.sampleTelecom as newSampleTelecom

/** Makes the app's [graph]. Starting the process builds nothing else. */
class SmartDialerApp : Application() {
    internal val graph by lazy { AppGraph(this) }
}

/** The app's graph, for an activity or service. */
internal val android.content.Context.appGraph: AppGraph
    get() = (applicationContext as SmartDialerApp).graph

/**
 * The app's few long-lived objects, wired by hand (ARCHITECTURE.md section 5). Everything is made
 * when first used, so that a ringing call waits for nothing it does not need. Use it from the main
 * thread.
 *
 * Android services get only the real objects, never the sample ones.
 */
internal class AppGraph(private val app: Application) {
    val dispatchers by lazy { AppDispatchers(Dispatchers.Main.immediate, Dispatchers.IO, Dispatchers.Default) }

    val time: TimeSource by lazy { SystemTimeSource(SystemClock::elapsedRealtimeNanos) }

    /** Lives as long as the process. */
    val appScope by lazy { CoroutineScope(SupervisorJob() + dispatchers.compute) }

    /** The saved state that the sample data and the screens not yet moved still use. */
    val storage by lazy { AppStorage.get(app) }

    private val lazyAndroidData = lazy { AndroidData(app, dispatchers) }

    /** The phone's own contacts, call log and SIMs. */
    val androidData: AndroidData by lazyAndroidData

    private val real by lazy { realRepositories(androidData.contacts, androidData.callLog) }

    private val sample by lazy { SampleRepositories(storage.state, time, dispatchers.main).repositories }

    private val lazyTelecom = lazy {
        val telephony = app.getSystemService(TelephonyManager::class.java)
        RealTelecomGateway(
            system = AndroidPhoneSystem(app),
            emergency = { checkNotNull(telephony).isEmergencyNumber(it.raw) },
            readSims = { androidData.sims.sims().valueOrNull().orEmpty() },
            scope = appScope,
            main = dispatchers.main,
            live = LiveCalls.board,
        )
    }

    private val sampleTelecom by lazy { SamplePhone(newSampleTelecom(time)) }

    private val sampleIds by lazy { SampleIds(RandomIds) }

    private val deviceChanges = DeviceChanges()

    private var dataPermissions: Set<String>? = null

    val features: FeatureRegistry by lazy {
        val probes = CheckingProbes(::isDefaultDialer, ::isGranted, deviceChanges.changes, dispatchers.io)
        DefaultFeatureRegistry(featureSpecs(probes), appScope)
    }

    fun repositories(origin: DataOrigin): Repositories = when (origin) {
        DataOrigin.Real -> real
        DataOrigin.Sample -> sample
    }

    fun telecom(origin: DataOrigin): TelecomGateway = when (origin) {
        DataOrigin.Real -> lazyTelecom.value
        DataOrigin.Sample -> sampleTelecom
    }

    fun ids(origin: DataOrigin): IdSource = when (origin) {
        DataOrigin.Real -> RandomIds
        DataOrigin.Sample -> sampleIds
    }

    fun isGranted(permission: String): Boolean =
        app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun isDefaultDialer(): Boolean =
        app.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == app.packageName

    /**
     * Call when permissions or the phone app role may have changed. It updates what already
     * exists and builds nothing.
     */
    fun deviceChanged() {
        deviceChanges.changed()
        val granted = (DATA_READ_PERMISSIONS + DATA_WRITE_PERMISSIONS).filter(::isGranted).toSet()
        // Lists already on screen read again only when a permission differs.
        if (granted != dataPermissions && lazyAndroidData.isInitialized()) androidData.refresh()
        dataPermissions = granted
        if (lazyTelecom.isInitialized()) lazyTelecom.value.refresh()
    }
}
