// Opening a melody for editing, and keeping the draft while the process is gone.

package dev.smartdialer.feature.sound.editor

import androidx.lifecycle.SavedStateHandle
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.feature.sound.model.soundName
import dev.smartdialer.model.PatternId
import kotlinx.coroutines.flow.first

/** A melody opened for editing; [own] is the user's melody that saving replaces. */
internal data class OpenedDraft(val state: EditorState, val own: PatternId?)

/** The draft for the melody [source]: a copy of a built-in one, and a new one when it is gone. */
internal suspend fun openDraft(source: PatternId?, sounds: SoundRepository): OpenedDraft {
    val patterns = sounds.catalog().first().patterns
    val found = patterns.firstOrNull { it.id == source }
        ?: return OpenedDraft(EditorState(SuggestedName.New(patterns.count { !it.builtIn } + 1)), own = null)
    val mine = !found.builtIn
    val state = EditorState(
        suggested = if (mine) SuggestedName.Kept(found.name) else SuggestedName.CopyOf(found.soundName),
        stepMillis = found.step.toMillis().toInt().coerceAtLeast(1),
        steps = found.steps,
        mine = mine,
    )
    return OpenedDraft(state, found.id.takeIf { mine })
}

private const val NAME = "name"
private const val STEP_MILLIS = "stepMillis"
private const val STEPS = "steps"
private const val BRUSH = "brush"

/** The edited parts of a draft in saved instance state. */
internal class DraftStore(private val saved: SavedStateHandle) {
    fun keep(state: EditorState) {
        saved[NAME] = state.name
        saved[STEP_MILLIS] = state.stepMillis
        saved[STEPS] = state.steps.toIntArray()
        saved[BRUSH] = state.brush
    }

    /** [opened] with the kept changes, when there are any. */
    fun restore(opened: EditorState): EditorState {
        val steps = saved.get<IntArray>(STEPS) ?: return opened
        return opened.copy(
            name = saved.get<String>(NAME),
            stepMillis = saved.get<Int>(STEP_MILLIS) ?: opened.stepMillis,
            steps = steps.toList(),
            brush = saved.get<Int>(BRUSH) ?: opened.brush,
        )
    }

    fun clear() {
        listOf(NAME, STEP_MILLIS, STEPS, BRUSH).forEach { saved.remove<Any>(it) }
    }
}
