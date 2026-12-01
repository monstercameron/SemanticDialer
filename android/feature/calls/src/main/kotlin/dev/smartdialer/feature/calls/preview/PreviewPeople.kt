package dev.smartdialer.feature.calls.preview

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.domain.data.personId
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.feature.calls.recording.RecordingFacts
import dev.smartdialer.feature.calls.state.KnownCaller
import dev.smartdialer.feature.calls.state.RegionHint
import dev.smartdialer.feature.calls.state.regionGuess
import dev.smartdialer.model.Contact
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.soundVideo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** How calls from someone would ring. A null part is not played. */
@Immutable
internal data class RingSummary(
    val tone: String?,
    val vibration: String?,
    /** Their portrait video's sound plays in place of the tone. */
    val video: Boolean = false,
) {
    val silent: Boolean get() = tone == null && vibration == null
}

/** What the sample data knows about a ringing caller. */
@Immutable
internal data class IncomingInfo(
    val name: String?,
    val isContact: Boolean,
    val kind: NumberKind?,
    val portrait: Portrait?,
    /** The region the user set for them. */
    val setRegion: RegionCode?,
    /** The region their number suggests. */
    val guessedRegion: RegionCode?,
    /** The place the user is at, while calls are tagged with places. */
    val here: String?,
    val ring: RingSummary,
    /** The number they are shown to call from. */
    val number: PhoneNumber? = null,
)

/** Reads about the people of sample calls from the repositories. */
internal class PreviewPeople(private val repositories: Repositories) {
    suspend fun lookup(number: PhoneNumber): KnownCaller? = repositories.contacts.lookup(number)?.let {
        KnownCaller(it.id, it.name, it is Contact)
    }

    /**
     * The first number of [person]. Someone not known may be named by the number itself, such as
     * one typed on the sample keypad; null otherwise.
     */
    suspend fun numberOf(person: PersonId): PhoneNumber? =
        repositories.contacts.person(person).first()?.numbers?.firstOrNull()?.number
            ?: person.value.removePrefix(SAMPLE_ID_PREFIX)
                .takeIf { key -> key.any(Char::isDigit) && key.all { it.isDigit() || it in "+*#()-. " } }
                ?.let(::PhoneNumber)

    suspend fun contacts(): List<Contact> = repositories.contacts.contacts().first()

    /** The facts recording needs, kept up to date. [names] are the numbers looked up so far. */
    fun recordingFacts(
        names: Flow<Map<PhoneNumber, KnownCaller?>>,
        canSpeakNotice: Flow<Boolean>,
    ): Flow<RecordingFacts> {
        val settings = repositories.settings
        val here = combine(repositories.places.places(), settings.places.value) { places, choice ->
            places.filter { it.id == choice.chosenPlace }
        }
        val regions = combine(names, repositories.personPrefs.changed()) { known, prefs ->
            known.mapValues { (number, caller) -> prefs[caller?.person ?: PersonId.ofNumber(number)]?.region }
        }
        return combine(settings.recordingRules.value, here, regions, canSpeakNotice, ::RecordingFacts)
    }

    /** What to show about the caller ringing from [number]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun incoming(number: PhoneNumber): Flow<IncomingInfo> = flow { emit(repositories.contacts.lookup(number)) }
        .flatMapLatest { person ->
            about(person, person?.id ?: Party.Known(number).personId ?: PersonId.ofNumber(number), number)
        }

    /**
     * What to show about a call from the person with [id], from their first number, as a preview of
     * their portrait does. Null when nobody has the id.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun callFrom(id: PersonId): Flow<IncomingInfo?> = repositories.contacts.person(id).flatMapLatest { person ->
        if (person == null) flowOf(null) else about(person, id, person.numbers.firstOrNull()?.number)
    }

    private fun about(person: Person?, id: PersonId, number: PhoneNumber?): Flow<IncomingInfo> {
        val place = combine(repositories.places.places(), repositories.settings.places.value) { places, choice ->
            places.firstOrNull { it.id == choice.chosenPlace }?.name.takeIf { choice.tagging }
        }
        val ring = combine(
            repositories.personPrefs.prefs(id),
            repositories.settings.ring.value,
            repositories.sounds.catalog(),
        ) { prefs, everyone, catalog ->
            val used = everyone.withChoicesOf(prefs.sound)
            val tone = catalog.tones.firstOrNull { it.id == used.tone } ?: catalog.tones.firstOrNull()
            val pattern = catalog.patterns.firstOrNull { it.id == used.pattern }
                ?: catalog.patterns.firstOrNull()
            val summary = RingSummary(
                tone?.name.takeIf { used.mode == RingMode.Both || used.mode == RingMode.Ring },
                pattern?.name.takeIf { used.mode == RingMode.Both || used.mode == RingMode.Vibrate },
            )
            prefs.region to summary
        }
        val portrait = repositories.portraits.saved().map { it[id] ?: defaultPortrait(id) }
        return combine(place, ring, portrait) { here, (region, summary), card ->
            IncomingInfo(
                name = person?.name,
                isContact = person is Contact,
                kind = person?.numbers?.firstOrNull()?.kind,
                portrait = card.takeIf { person is Contact },
                setRegion = RecordingRegions.byCode(region)?.code,
                // The sample numbers are written the North American way.
                guessedRegion = number?.let { regionGuess(it) as? RegionHint.Guess }?.region,
                here = here,
                // A portrait video that is to be heard rings instead of any ringtone.
                ring = if (card.soundVideo != null && summary.tone != null) summary.copy(video = true) else summary,
                number = number,
            )
        }
    }
}
