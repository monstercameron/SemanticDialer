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
data class Region(
    val code: String,
    val name: String,
    val rule: ConsentRule,
    val note: String,
    val source: String,
    val dated: String,
)

/** A saved choice of the sample app. Which calls may be recorded is decided only by core:domain. */
enum class ConsentAction(val label: String) {
    Quiet("Record without a notice"),
    Announce("Give a notice, then record"),
    Off("Do not record"),
}

@Immutable
data class Place(
    val id: String,
    val name: String,
    val kind: String,
    val regionCode: String,
    val radiusMeters: Int = 200,
    val noRecord: Boolean = false,
    val tag: String = "",
)

/** The region table by code, for the sample's names of countries. */
object Regions {
    val all: List<Region> get() = regionTable
    fun byCode(code: String?): Region? = regionTable.firstOrNull { it.code == code }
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
}
