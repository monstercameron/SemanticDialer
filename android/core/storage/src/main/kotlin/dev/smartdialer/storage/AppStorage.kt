package dev.smartdialer.storage

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.smartdialer.ui.data.AppState
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/** A storage problem the user should be told about. The app words it. */
enum class StorageProblem {
    /** Some saved items could not be read. They were kept as they are. */
    Unreadable,

    /** The saved data could not be opened, so changes to it are not kept this time. */
    Unopened,

    /** A change could not be saved. */
    Unsaved,
}

/**
 * The app state and its saving, one per process so that no second copy can overwrite the first.
 * Use it from the main thread.
 *
 * Settings are in place as soon as [get] returns, so the theme is right from the first frame. The
 * rest follows when [ready] turns true; until then nothing may change the state.
 */
class AppStorage private constructor(context: Context) {
    val state = AppState()

    /** Saved data is in place and changes are being saved. */
    var ready by mutableStateOf(false)
        private set

    /** A storage problem the user should be told about, until [takeNotice] collects it. */
    var notice by mutableStateOf<StorageProblem?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())

    /** The one thread that reads and writes, so writes keep their order. */
    private val worker = Executors.newSingleThreadExecutor()
    private val scope = MainScope()
    private val waiting = mutableListOf<() -> Unit>()
    private val keeper = Keeper(
        state,
        PreferenceSettings(context),
        Vault(SqliteRows(context), KeystoreCipher(), JsonFormat),
    ) { problem ->
        log("write", problem)
        main.post { notice = StorageProblem.Unsaved }
    }

    init {
        val settingProblems = keeper.restoreSettings()
        settingProblems.forEach { log("read", it) }
        worker.execute {
            val loaded = try {
                keeper.readPrivate()
            } catch (e: Exception) {
                log("open", Problem("database", e.javaClass.simpleName))
                null
            }
            main.post { finish(loaded, settingProblems.isNotEmpty()) }
        }
    }

    private fun finish(loaded: Loaded<() -> Unit>?, settingsUnreadable: Boolean) {
        var unreadable = settingsUnreadable
        loaded?.problems?.forEach {
            log("read", it)
            unreadable = true
        }
        loaded?.values?.forEach { apply ->
            try {
                apply()
            } catch (e: Exception) {
                log("restore", Problem("saved item", e.javaClass.simpleName))
                unreadable = true
            }
        }
        notice = when {
            loaded == null -> StorageProblem.Unopened
            unreadable -> StorageProblem.Unreadable
            else -> null
        }
        // Without having read the database, writing to it could hide what is in it.
        val private = if (loaded != null) keeper.watchPrivate(worker) else emptyList()
        (keeper.watchSettings(worker) + private).forEach { watched ->
            scope.launch { snapshotFlow { watched.read() }.collect(watched::offer) }
        }
        ready = true
        waiting.forEach { it() }
        waiting.clear()
    }

    /** Runs [action] now, or as soon as the saved data is in place. */
    fun whenReady(action: () -> Unit) {
        if (ready) action() else waiting.add(action)
    }

    fun takeNotice(): StorageProblem? = notice.also { notice = null }

    private fun log(step: String, problem: Problem) {
        Log.w(LOG_TAG, "Could not $step ${problem.section}: ${problem.cause}")
    }

    companion object {
        private var instance: AppStorage? = null

        fun get(context: Context): AppStorage =
            instance ?: AppStorage(context.applicationContext).also { instance = it }
    }
}
