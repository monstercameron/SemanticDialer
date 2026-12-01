package dev.smartdialer.ui.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** [Mixed] means disputed. */
enum class ConsentRule { One, All, Mixed, Unknown }

/** Information only, not legal advice. */
@Immutable
data class Region(val code: String, val name: String, val rule: ConsentRule, val note: String, val source: String, val dated: String)

enum class ConsentAction(val label: String) {
    Quiet("Record without a notice"),
    Announce("Give a notice, then record"),
    Off("Do not record"),
}

/** What the app says before recording. Staying on the line afterwards is not a spoken yes. */
const val RECORDING_NOTICE = "This call is about to be recorded. If you don’t agree, please hang up now."

/** Why recording pauses on a phone that cannot give the notice. */
const val CANNOT_SPEAK_NOTICE = "This phone cannot speak the recording notice into a call"

/**
 * Regions where a call is not recorded even after a notice: the owner's choice, made because the
 * region table's note for them says calls may not be recorded. Not legal advice.
 */
val RECORDING_OFF_REGIONS: Set<String> = setOf("AU")

@Immutable
data class Place(val id: String, val name: String, val kind: String, val regionCode: String, val radiusMeters: Int = 200, val noRecord: Boolean = false, val tag: String = "")

@Immutable
data class Side(val who: String, val regionCode: String?, val rule: ConsentRule)

@Immutable
data class Consent(val level: ConsentRule, val sides: List<Side>, val place: Place?, val action: ConsentAction, val why: String)

object Regions {
    val all: List<Region> get() = regionTable
    fun byCode(code: String?): Region? = regionTable.firstOrNull { it.code == code }
    fun name(code: String?): String = byCode(code)?.name ?: "Unknown region"

    private val areaCodes = mapOf(
        "206" to "US-WA", "212" to "US-NY", "303" to "US-CO", "305" to "US-FL", "312" to "US-IL", "408" to "US-CA",
        "415" to "US-CA", "503" to "US-OR", "510" to "US-CA", "512" to "US-TX", "617" to "US-MA", "628" to "US-CA",
        "650" to "US-CA", "702" to "US-NV", "707" to "US-CA",
    )

    /** A guess from a North American area code. Mobile numbers move. */
    fun guessFromNumber(number: String): String? {
        val digits = number.filter { it.isDigit() }
        val start = if (digits.length == 11 && digits.startsWith("1")) 1 else 0
        return if (digits.length >= start + 3) areaCodes[digits.substring(start, start + 3)] else null
    }
}

class PlaceStore {
    var tagging by mutableStateOf(true)
    var hereId by mutableStateOf<String?>("office")
    val places = mutableStateListOf(
        Place("home", "Home", "home", "US-TX"),
        Place("office", "Office", "work", "US-TX"),
        Place("gym", "Gym", "gym", "US-TX", noRecord = true),
        Place("seattle", "Seattle trip", "travel", "US-WA"),
        Place("berlin", "Berlin", "travel", "DE"),
    )
    var oneParty by mutableStateOf(ConsentAction.Quiet)
    var everyone by mutableStateOf(ConsentAction.Announce)
    var unknown by mutableStateOf(ConsentAction.Announce)
    /** What the phone can do, not a choice. Unproven on real phones; the preview acts as if it can. */
    var canSpeakNotice by mutableStateOf(true)
    /** Regions the user wants treated as "everyone must consent". */
    val stricter = mutableStateMapOf<String, Boolean>()
    /** A region set on a contact. It can only make the rule stricter. */
    val contactRegion = mutableStateMapOf<String, String>()

    val here: Place? get() = places.firstOrNull { it.id == hereId }
    fun byId(id: String?): Place? = places.firstOrNull { it.id == id }

    fun ruleOf(code: String?): ConsentRule {
        val region = Regions.byCode(code) ?: return ConsentRule.Unknown
        return if (stricter[region.code] == true) ConsentRule.All else region.rule
    }

    /** Applies the strictest of: where you are, the guess from their number, and the region you set. */
    fun evaluate(contactName: String, number: String = SampleData.numberOf(contactName)): Consent {
        val sides = buildList {
            val you = here?.regionCode
            add(Side("You", you, ruleOf(you)))
            val guess = Regions.guessFromNumber(number)
            add(Side("Them, from the number", guess, ruleOf(guess)))
            contactRegion[contactName]?.let { add(Side("Them, set by you", it, ruleOf(it))) }
        }
        val level = when {
            sides.any { it.rule == ConsentRule.All || it.rule == ConsentRule.Mixed } -> ConsentRule.All
            sides.any { it.rule == ConsentRule.Unknown } -> ConsentRule.Unknown
            else -> ConsentRule.One
        }
        val place = here
        if (place?.noRecord == true) return Consent(level, sides, place, ConsentAction.Off, "Recording is off at ${place.name}")
        sides.firstOrNull { it.regionCode in RECORDING_OFF_REGIONS }?.let {
            val why = "Recording is off for calls involving ${Regions.name(it.regionCode)}"
            return Consent(level, sides, place, ConsentAction.Off, why)
        }
        val (action, why) = when (level) {
            ConsentRule.One -> oneParty to "Every side looks one-party"
            ConsentRule.Unknown -> unknown to "One side’s rule is not known"
            else -> everyone to "At least one side needs everyone’s consent"
        }
        // Silent recording is only ever allowed when every side is one-party.
        val safe = if (level != ConsentRule.One && action == ConsentAction.Quiet) ConsentAction.Announce else action
        // A notice that cannot be spoken cannot be given, so recording that needs it stays off.
        if (safe == ConsentAction.Announce && !canSpeakNotice) {
            return Consent(level, sides, place, ConsentAction.Off, CANNOT_SPEAK_NOTICE)
        }
        return Consent(level, sides, place, safe, why)
    }
}
