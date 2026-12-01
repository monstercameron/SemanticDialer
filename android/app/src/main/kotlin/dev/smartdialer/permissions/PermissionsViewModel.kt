package dev.smartdialer.permissions

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the activity is to do next about a permission request. */
internal sealed interface PermissionStep {
    /** Show Android's question for these. */
    data class Ask(val permissions: Set<String>) : PermissionStep

    /** Android will not ask again, so open the app's settings. */
    data object OpenSettings : PermissionStep
}

private const val PRECISE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
private const val APPROXIMATE_LOCATION = "android.permission.ACCESS_COARSE_LOCATION"

/**
 * One runtime permission request at a time, such as for contacts and the call history. Nothing is
 * asked unless the user pressed something that calls [request].
 *
 * [onChanged] is told whenever permissions may differ from before.
 */
internal class PermissionsViewModel(private val isGranted: (String) -> Boolean, private val onChanged: () -> Unit) :
    ViewModel() {
    private val next = MutableStateFlow<PermissionStep?>(null)

    /** What the activity has to do now, until it says it has with [asked] or [settingsOpened]. */
    val step: StateFlow<PermissionStep?> = next.asStateFlow()

    /** While Android's question is up: those it would have explained before asking. */
    private var explainableBefore: Set<String>? = null

    /** Asks for whichever of [permissions] are missing. Ignored while a question is up. */
    fun request(permissions: Set<String>) {
        if (explainableBefore != null) return
        val missing = permissions.filterNot(isGranted).toSet()
        if (missing.isEmpty()) {
            next.value = null
            onChanged()
        } else {
            next.value = PermissionStep.Ask(missing)
        }
    }

    /** The question of the [PermissionStep.Ask] step is being shown. */
    fun asked(explainable: Set<String>) {
        next.value = null
        explainableBefore = explainable
    }

    /**
     * Android's answer; empty when the question was interrupted. [explainable] are the permissions
     * Android would explain now. One that was refused, and is explainable neither before nor after,
     * will not be asked about again.
     */
    fun answered(results: Map<String, Boolean>, explainable: Set<String>) {
        // Null after the process was stopped while the question was up.
        val before = explainableBefore
        explainableBefore = null
        onChanged()
        if (before == null) return
        val blocked = results.any { (name, granted) ->
            // Choosing approximate location answers the question; it is not a refusal for good.
            val enough = name == PRECISE_LOCATION && results[APPROXIMATE_LOCATION] == true
            !granted && !enough && name !in before && name !in explainable
        }
        if (blocked) next.value = PermissionStep.OpenSettings
    }

    fun settingsOpened() {
        next.value = null
    }
}
