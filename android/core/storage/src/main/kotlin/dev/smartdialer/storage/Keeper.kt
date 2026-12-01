package dev.smartdialer.storage

import dev.smartdialer.ui.data.AppState
import java.util.concurrent.Executor

/**
 * Watches one saved item and writes it when it differs from what was last handed over. It starts
 * from the state as it is when created, so nothing is written until something changes.
 */
internal class Watched(val read: () -> Any, private val write: (Any) -> Unit) {
    private var last = read()

    fun offer(value: Any) {
        if (value != last) {
            last = value
            write(value)
        }
    }
}

/**
 * Moves the app state to and from storage. Settings are read and applied at once; private items
 * are read on a background thread and applied afterwards. Nothing may be watched for saving
 * before it has been applied, or defaults would replace what was saved.
 */
internal class Keeper(
    app: AppState,
    private val settings: PlainSettings,
    private val vault: Vault,
    private val onWriteFailed: (Problem) -> Unit,
) {
    private val settingList = plainSettings(app)
    private val parts = privateParts(app)

    /** Applies the saved settings. A value that cannot be understood stays as it is on disk. */
    fun restoreSettings(): List<Problem> {
        val saved = settings.readAll()
        return settingList.mapNotNull { setting ->
            val raw = saved[setting.key] ?: return@mapNotNull null
            try {
                setting.decode(raw)()
                null
            } catch (e: Exception) {
                Problem(setting.key, e.javaClass.simpleName)
            }
        }
    }

    /** Reads and checks the private items. Does not touch the state; run each value to apply it. */
    fun readPrivate(): Loaded<() -> Unit> {
        val known = parts.associateBy { it.section to it.id }
        return vault.load { section, id, data -> known[section to id]?.decode?.invoke(data) }
    }

    fun watchSettings(writer: Executor): List<Watched> = settingList.map { setting ->
        Watched(setting.read) { value ->
            writer.attempt(setting.key) { settings.write(setting.key, value) }
        }
    }

    /** Call only after the values of [readPrivate] have been applied, with the same [writer] thread. */
    fun watchPrivate(writer: Executor): List<Watched> = parts.map { part ->
        Watched(part.read) { value ->
            writer.attempt(part.section) { vault.write(part.section, part.id, value) }
        }
    }

    private fun Executor.attempt(section: String, write: () -> Unit) = execute {
        try {
            write()
        } catch (e: Exception) {
            onWriteFailed(Problem(section, e.javaClass.simpleName))
        }
    }
}
