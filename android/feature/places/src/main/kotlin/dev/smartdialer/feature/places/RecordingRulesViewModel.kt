package dev.smartdialer.feature.places

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.recording.ConsentPolicy
import dev.smartdialer.domain.recording.LocationConsentPolicy
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The recording rules of one bundle of [repositories], with a call with [person] worked through, or
 * a call with a stranger when it is null. [state] is null until everything has been read, so that
 * no outcome is shown from half the facts.
 */
internal class RecordingRulesViewModel(
    private val handle: SavedStateHandle,
    private val person: PersonId?,
    repositories: Repositories,
    device: PlacesDevice?,
    private val speech: NoticeSpeech,
    policy: ConsentPolicy = LocationConsentPolicy(),
) : ViewModel() {
    private val rules = repositories.settings.recordingRules
    private val asks = MutableStateFlow(0)
    private val saveFailed = MutableStateFlow(false)

    val state: StateFlow<RulesState?> = run {
        val origin = repositories.origin
        val places = repositories.places.places().asReading()
        val here = whereabouts(origin, places, repositories.settings.places.value.asReading(), device, asks)
        val choices: Flow<Reading<RecordingRuleSettings>> = rules.value.asReading()
        val canSpeak = speech.canSpeak.catch { emit(false) }.onStart { emit(false) }
        val facts = combine(places, here, otherPerson(repositories), choices, canSpeak) {
                saved,
                finding,
                other,
                chosen,
                speaks,
            ->
            RulesState(
                origin = origin,
                choices = chosen.valueOrNull ?: NOTHING_RECORDED,
                choicesUnreadable = chosen == Reading.Unreadable,
                placesUnreadable = saved == Reading.Unreadable,
                call = previewCall(policy, other, finding, chosen, speaks),
                canSpeakNotice = speaks,
                canPreviewSpeech = speech.preview != null,
            )
        }
        // Read again whenever the position is, as when the user returns from Android's settings.
        val background = combine(places, asks) { saved, _ ->
            backgroundNeed(origin, saved, device?.location?.access())
        }
        combine(facts, handle.getStateFlow(QUERY, ""), saveFailed, background) { now, query, failed, need ->
            now.copy(query = query, saveFailed = failed, background = need)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), null)
    }

    private fun otherPerson(repositories: Repositories): Flow<Other> {
        val id = person ?: return flowOf(Other(null, null, Reading.Value(null)))
        // A contact that cannot be read leaves their number unknown, which is never looser.
        val known = repositories.contacts.person(id).catch { emit(null) }
        val region = repositories.personPrefs.prefs(id).map { it.region }.asReading()
        return combine(known, region) { found, set -> Other(id, found, set) }
    }

    fun choose(situation: Situation, action: ConsentAction) {
        if (action !in situation.allowed) return
        change { situation.choose(it, action) }
    }

    /** Has calls involving [region] handled as needing everyone's consent, or as the table lists it. */
    fun setStricter(region: RegionCode, on: Boolean) = change {
        it.copy(stricterRegions = if (on) it.stricterRegions + region else it.stricterRegions - region)
    }

    fun search(text: String) {
        handle[QUERY] = text
    }

    /** Sample only: pretends that the phone can or cannot speak the notice. */
    fun previewSpeech(canSpeak: Boolean) {
        speech.preview?.invoke(canSpeak)
    }

    /** Reads the phone's position again. */
    fun askAgain() = asks.update { it + 1 }

    private fun change(change: (RecordingRuleSettings) -> RecordingRuleSettings) {
        viewModelScope.launch { saveFailed.value = !saved { rules.update(change) } }
    }

    private companion object {
        const val QUERY = "query"
    }
}
