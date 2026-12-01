/*
 * What the app keeps about people follows them when their contacts are merged, which gives them one
 * new id.
 */
package dev.smartdialer.domain.data

import dev.smartdialer.domain.export.mergePrefs
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.flow.first

private val screeningStrictness = listOf(PersonScreening.Never, PersonScreening.Ring, PersonScreening.Automatic)

/**
 * One set of choices for [merged] from those of the people who became it, of whom there is at least
 * one. They combine as in a merging import: the first one's choice stays, and the region stricter for
 * recording wins. Here every note is kept too, and the screening choice that does less wins.
 *
 * @param madeStricter the regions the recording choices treat as needing everyone's consent
 */
fun combinedChoices(
    merged: PersonId,
    all: List<PersonPrefs>,
    madeStricter: Set<RegionCode> = emptySet(),
): PersonPrefs = all
    .map { it.copy(person = merged) }
    .reduce { first, next -> mergePrefs(first, next, madeStricter) }
    .copy(
        note = all.map { it.note }.filter { it.isNotBlank() }.distinct().joinToString("\n"),
        screening = all.mapNotNull { it.screening }.minByOrNull(screeningStrictness::indexOf),
    )

/**
 * Moves what is kept about [former] people to [merged]: their choices, a portrait if the merged
 * contact has none, and being chosen for automatic recording. The first of [former] is the one the
 * user started from.
 */
suspend fun Repositories.followMerge(former: List<PersonId>, merged: PersonId) {
    val ids = (former + merged).distinct()
    val choices = ids.map { personPrefs.prefs(it).first() }
    if (choices.any { it != PersonPrefs(it.person) }) {
        val combined = combinedChoices(merged, choices, settings.recordingRules.value.value.stricterRegions)
        // The new id is written first, so that nothing is lost should clearing the old ones fail.
        personPrefs.update(merged) { combined }
        ids.filter { it != merged }.forEach { old -> personPrefs.update(old) { PersonPrefs(old) } }
    }
    if (settings.recording.value.value.selectedPeople.any { it in ids }) {
        settings.recording.update { it.copy(selectedPeople = it.selectedPeople + merged) }
    }
    val saved = portraits.saved().first()
    if (merged !in saved) {
        ids.firstNotNullOfOrNull(saved::get)?.let { portraits.save(it.copy(person = merged)) }
    }
}
