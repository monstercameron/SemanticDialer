// What the recording rules page shows, worked out from saved data with the domain's own rules.
// Information only, not legal advice.

package dev.smartdialer.feature.places

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.personId
import dev.smartdialer.domain.location.PlaceFinding
import dev.smartdialer.domain.location.PlaceResolution
import dev.smartdialer.domain.location.located
import dev.smartdialer.domain.recording.ConsentDecision
import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.ConsentPolicy
import dev.smartdialer.domain.recording.RECORDING_OFF_COUNTRIES
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.domain.recording.RemoteParty
import dev.smartdialer.domain.recording.Whereabouts
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentBasis
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.ConsentSide
import dev.smartdialer.model.Party
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.Region
import dev.smartdialer.model.RegionCode
import java.text.Normalizer

/** The three outcomes of the location rules that the user chooses an action for. */
internal enum class Situation {
    OneParty,
    Everyone,
    Unknown,
    ;

    /** Recording without a notice is offered only where every side is listed one-party. */
    val allowed: List<ConsentAction>
        get() = when (this) {
            OneParty -> listOf(ConsentAction.Quiet, ConsentAction.Announce, ConsentAction.Off)
            Everyone, Unknown -> listOf(ConsentAction.Announce, ConsentAction.Off)
        }

    fun chosenIn(settings: RecordingRuleSettings): ConsentAction = when (this) {
        OneParty -> settings.oneParty
        Everyone -> settings.everyone
        Unknown -> settings.unknown
    }

    /** [settings] with [action] chosen here. An action that is not [allowed] changes nothing. */
    fun choose(settings: RecordingRuleSettings, action: ConsentAction): RecordingRuleSettings = when {
        action !in allowed -> settings
        this == OneParty -> settings.copy(oneParty = action)
        this == Everyone -> settings.copy(everyone = action)
        else -> settings.copy(unknown = action)
    }
}

/** Every choice as "do not record": what is shown when the saved choices cannot be read. */
internal val NOTHING_RECORDED = RecordingRuleSettings(
    oneParty = ConsentAction.Off,
    everyone = ConsentAction.Off,
    unknown = ConsentAction.Off,
)

/**
 * One row about one side of the call. There is more than one region when the user may be in
 * several places; [rule] is then the strictest of them. A null region is one that is not known.
 */
@Immutable
internal data class SideSummary(val basis: ConsentBasis, val regions: List<RegionCode?>, val rule: ConsentRule)

/** What the rules decide for a call with one person, or with a stranger, made now. */
@Immutable
internal data class CallPreview(
    val person: PersonId?,
    val name: String?,
    val number: PhoneNumber?,
    val finding: PlaceFinding,
    val sides: List<SideSummary>,
    val decision: ConsentDecision,
)

/**
 * @property choices The saved choices, or [NOTHING_RECORDED] when [choicesUnreadable].
 * @property canPreviewSpeech Whether the page may pretend about [canSpeakNotice]; only a sample may.
 */
@Immutable
internal data class RulesState(
    val origin: DataOrigin,
    val choices: RecordingRuleSettings,
    val choicesUnreadable: Boolean,
    val placesUnreadable: Boolean,
    val call: CallPreview,
    val canSpeakNotice: Boolean,
    val canPreviewSpeech: Boolean,
    val query: String = "",
    val saveFailed: Boolean = false,
    /** What to ask for so that the place is known during calls, if anything. */
    val background: BackgroundNeed? = null,
) {
    /** The regions the search finds, by the names [localName] gives or by the table's own. */
    fun regions(localName: (Region) -> String = Region::name): List<Region> = searchRegions(query, localName)

    /** The rule a region is handled by, with the user's stricter choice. */
    fun ruleOf(region: Region): ConsentRule =
        if (region.code in choices.stricterRegions) ConsentRule.All else region.rule
}

/** Whether calls involving this region are never recorded, whatever is chosen. */
internal fun alwaysOff(region: RegionCode): Boolean =
    region.value.substringBefore('-').uppercase() in RECORDING_OFF_COUNTRIES

private val accents = Regex("\\p{Mn}+")

private fun plain(text: String) = accents.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "")

/**
 * The regions whose name contains [query], ignoring case, accents and outer spaces. A region is
 * found by the name [localName] gives and by the table's English name.
 */
internal fun searchRegions(query: String, localName: (Region) -> String = Region::name): List<Region> {
    val wanted = plain(query.trim())
    return RecordingRegions.all.filter { region ->
        listOf(localName(region), region.name).any { plain(it).contains(wanted, ignoreCase = true) }
    }
}

/** The other person on the previewed call, as far as they are known. */
internal data class Other(val id: PersonId?, val person: Person?, val setRegion: Reading<RegionCode?>) {
    /** Their number: the first one known, or the id itself when it is a number. */
    val number: PhoneNumber?
        get() = person?.numbers?.firstOrNull()?.number
            ?: id?.value?.takeIf { text -> text.isNotEmpty() && text.all { it.isDigit() || it in "+*#" } }
                ?.let(::PhoneNumber)

    fun remote(): RemoteParty? {
        if (id == null) return null
        val party = number?.let { Party.Known(it, id) } ?: Party.Hidden
        return RemoteParty(party.takeIf { it.personId != null } ?: Party.Hidden, setRegion)
    }
}

/** Asks [policy] about a call with [other], from where [finding] puts the user. */
internal fun previewCall(
    policy: ConsentPolicy,
    other: Other,
    finding: PlaceFinding,
    choices: Reading<RecordingRuleSettings>,
    canSpeakNotice: Boolean,
): CallPreview {
    val input = ConsentInput(
        // With nobody chosen, the call is with someone unknown.
        others = listOfNotNull(other.remote()),
        whereabouts = Reading.Value(Whereabouts()),
        settings = choices,
        emergency = false,
        canSpeakNotice = canSpeakNotice,
    ).located(finding.resolution, finding.guess)
    val decision = policy.evaluate(input)
    return CallPreview(
        person = other.id,
        name = other.person?.name,
        number = other.number,
        finding = finding,
        sides = summarize(decision.sides),
        decision = decision,
    )
}

/** One row for each basis, in the order the policy gives them. */
internal fun summarize(sides: List<ConsentSide>): List<SideSummary> = sides.groupBy { it.basis }.map { (basis, group) ->
    SideSummary(basis, group.map { it.region }.distinct(), strictest(group.map { it.rule }))
}

private fun strictest(rules: List<ConsentRule>): ConsentRule =
    listOf(ConsentRule.All, ConsentRule.Mixed, ConsentRule.Unknown).firstOrNull { it in rules } ?: ConsentRule.One

/** Whether the user is certainly at the never-record place with this name, not only perhaps. */
internal fun PlaceFinding.certainlyAt(place: Place): Boolean = when (val now = resolution) {
    is PlaceResolution.Certain -> place in now.places
    is PlaceResolution.Uncertain -> place in now.inside
    is PlaceResolution.Unavailable -> false
}

/** The region for [code], if the table has it. */
internal fun regionOf(code: RegionCode?): Region? = RecordingRegions.byCode(code)
