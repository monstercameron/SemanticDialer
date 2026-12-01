package dev.smartdialer.platform.audio.shizuku

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the app can use Shizuku now. */
enum class ShizukuState {
    NotInstalled,

    /** Installed but not started, as after every restart of the phone. */
    NotRunning,

    /** Too old to run the user service. */
    Outdated,

    /** Running, and it has not allowed this app. */
    NoPermission,
    Ready,
}

/** The first Shizuku version whose user services are given a context. */
internal const val OLDEST_SHIZUKU = 13

/** What the app asks of the Shizuku library. Any call may throw when Shizuku dies. */
internal interface ShizukuApi {
    fun installed(): Boolean

    fun running(): Boolean

    fun version(): Int

    fun allowed(): Boolean

    fun requestPermission()

    /**
     * Which server is running and which Shizuku app is installed, so that a change of either is
     * seen, while a restart of the same is not. Null when it cannot be told. Asked only when ready.
     */
    fun identity(): String?

    /** Runs [changed] when Shizuku starts, stops or answers a permission request. */
    fun watch(changed: () -> Unit)
}

/** The state of Shizuku, kept up to date. */
class ShizukuAccess internal constructor(private val api: ShizukuApi) {
    private val current = MutableStateFlow(ShizukuState.NotRunning)

    val state: StateFlow<ShizukuState> = current.asStateFlow()

    private val running = MutableStateFlow<String?>(null)

    /** Which Shizuku is ready, or null while none is or it cannot be told. */
    val server: StateFlow<String?> = running.asStateFlow()

    init {
        runCatching { api.watch(::refresh) }
        refresh()
    }

    /** Looks again. Call it when the app's screen returns: installing Shizuku sends no signal. */
    @Synchronized
    fun refresh() {
        val state = read()
        running.value = if (state == ShizukuState.Ready) runCatching { api.identity() }.getOrNull() else null
        current.value = state
    }

    /** Asks Shizuku to allow the app. Does nothing unless that is what is missing. */
    fun requestPermission() {
        refresh()
        if (state.value == ShizukuState.NoPermission) runCatching { api.requestPermission() }
        refresh()
    }

    private fun read(): ShizukuState = try {
        when {
            !api.running() -> if (api.installed()) ShizukuState.NotRunning else ShizukuState.NotInstalled
            api.version() < OLDEST_SHIZUKU -> ShizukuState.Outdated
            !api.allowed() -> ShizukuState.NoPermission
            else -> ShizukuState.Ready
        }
    } catch (_: Exception) {
        ShizukuState.NotRunning
    }
}
