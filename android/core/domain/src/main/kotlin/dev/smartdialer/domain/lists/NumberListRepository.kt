/*
 * The imported spam, caller-name and do-not-call lists. The app bundles and downloads none: every
 * list comes from a file the user chose.
 */
package dev.smartdialer.domain.lists

import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@JvmInline
value class ImportedListId(val value: Long)

/** What is known about one imported list. */
data class ImportedList(
    val id: ImportedListId,
    val kind: NumberListKind,
    /** The name of the imported file. */
    val sourceName: String,
    val importedAt: Instant,
    /** A list that is off matches nothing. */
    val enabled: Boolean,
    val numbers: Int,
    val prefixes: Int,
    /** Lines of the file that repeated an earlier one. */
    val duplicates: Int,
    /** Lines of the file that could not be used. */
    val invalid: Int,
)

/** Where an import goes. */
sealed interface ListTarget {
    /** A list of its own, switched on. */
    data class New(val kind: NumberListKind) : ListTarget

    /** In place of a list's entries, all at once. It keeps its kind and whether it is on. */
    data class Replace(val id: ImportedListId) : ListTarget
}

data class ListImportRequest(
    val target: ListTarget,
    /** A file the user picked. */
    val file: FileRef,
    val sourceName: String,
    /** How the file writes domestic numbers. Without it, they match only numbers written alike. */
    val home: DiallingPlan? = null,
    /** The size of the file, for progress, when known. */
    val totalBytes: Long? = null,
)

sealed interface ListImportResult {
    data class Imported(val list: ImportedList, val report: ImportReport) : ListImportResult

    /** Nothing changed. */
    data class Failed(val reason: ImportFailure, val report: ImportReport = ImportReport()) : ListImportResult
}

interface NumberListRepository {
    /** The lists, by kind and then in the order they were first imported. */
    fun lists(): Flow<List<ImportedList>>

    /**
     * Imports a file; imports run one at a time. Earlier entries stay in use until the whole file has
     * been saved. Cancelling the calling coroutine changes nothing, unless the new entries were
     * already in place, which [lists] then shows. [onProgress] is called off the main thread.
     */
    suspend fun import(request: ListImportRequest, onProgress: (ImportProgress) -> Unit = {}): ListImportResult

    /** Switches a list on or off. False when there is no such list. */
    suspend fun setEnabled(id: ImportedListId, enabled: Boolean): Boolean

    /** Removes a list. False when there is no such list. */
    suspend fun delete(id: ImportedListId): Boolean

    /**
     * Everything the enabled lists say about a [number] the user asks about, where [home] is how
     * numbers are written where the SIM is from. Nothing leaves the phone.
     */
    suspend fun lookUp(number: PhoneNumber, home: DiallingPlan?): NumberLookupResult = NumberLookupResult.Unavailable
}

/** The answer when the user looks a number up. */
sealed interface NumberLookupResult {
    /**
     * [names] are the different names the caller-name lists give the number, the closest match
     * first; more than one means the lists do not agree on who it is. [spam] is set when a spam
     * list has it, and [doNotCall] when a do-not-call registry has the whole number.
     */
    data class Listed(val names: List<ListedName>, val spam: ListMatch? = null, val doNotCall: ListMatch? = null) :
        NumberLookupResult

    /** No enabled list has it. */
    data object NotListed : NumberLookupResult

    /** An emergency number, a short code or not a number: no list may match it. */
    data object NotLookable : NumberLookupResult

    /** The lists cannot be read, so nothing is known. */
    data object Unavailable : NumberLookupResult
}

/** The list a number was found in. */
data class ListMatch(
    val list: ImportedListId,
    val sourceName: String,
    val importedAt: Instant,
    /** What the file says about it, if anything. */
    val label: String?,
    /** Only the start of the number is listed. */
    val byPrefix: Boolean,
)

/** A name from a list, to be shown together with where it came from. It is not a contact's name. */
data class ListedName(val name: String, val source: ListMatch)

/** What the enabled lists say about a caller. */
data class ListedCaller(
    val spam: ListMatch? = null,
    val callerName: ListedName? = null,
    /**
     * The number is on a do-not-call registry the user imported. That is a fact about the number's
     * registration, not a judgement of the caller: no rule looks at it.
     */
    val doNotCall: ListMatch? = null,
) {
    companion object {
        val Nothing = ListedCaller()
    }
}

/** One entry found for one of a number's [lookupKeys]. */
data class ListCandidate(val kind: NumberListKind, val key: NumberKey, val match: ListMatch)

/** The closest entry first: the whole number, then the longest prefix, then the newest list. */
private val closestFirst = compareBy<ListCandidate> { it.key.isPrefix }
    .thenByDescending { it.key.value.length }
    .thenByDescending { it.match.importedAt }
    .thenByDescending { it.match.list.value }

/** What a look-up of a number says, given every entry [found] for it. */
fun numberLookup(found: List<ListCandidate>): NumberLookupResult {
    val ordered = found.sortedWith(closestFirst)
    val spam = ordered.firstOrNull { it.kind == NumberListKind.Spam }?.match
    val names = ordered.filter { it.kind == NumberListKind.CallerNames }
        .mapNotNull { candidate -> candidate.match.label?.let { ListedName(it, candidate.match) } }
        .distinctBy { it.name.trim().lowercase() }
    val doNotCall = ordered.firstOrNull { it.kind == NumberListKind.DoNotCall && !it.key.isPrefix }?.match
    return if (names.isEmpty() && spam == null && doNotCall == null) {
        NumberLookupResult.NotListed
    } else {
        NumberLookupResult.Listed(names, spam, doNotCall)
    }
}

/**
 * What to say about a caller found in the lists. Lists say nothing about a contact, or about someone
 * who may be one, so a listed name never replaces a contact's.
 */
fun listedCaller(contact: ContactStatus, found: List<ListCandidate>): ListedCaller {
    if (contact != ContactStatus.NotContact) return ListedCaller.Nothing
    val ordered = found.sortedWith(closestFirst)
    val spam = ordered.firstOrNull { it.kind == NumberListKind.Spam }?.match
    val name = ordered.firstNotNullOfOrNull { candidate ->
        candidate.match.label
            ?.takeIf { candidate.kind == NumberListKind.CallerNames }
            ?.let { ListedName(it, candidate.match) }
    }
    val doNotCall = ordered.firstOrNull { it.kind == NumberListKind.DoNotCall && !it.key.isPrefix }?.match
    return ListedCaller(spam, name, doNotCall)
}

/** Looks a caller up in the enabled lists. Fast enough to be asked while the call rings. */
fun interface CallerLists {
    /**
     * What the lists say about [number], where [home] is how numbers are written where the SIM is
     * from. Nothing for a contact, when [contact] is unknown, for emergency numbers and short codes,
     * and when the lists cannot be read.
     */
    suspend fun identify(number: PhoneNumber, contact: ContactStatus, home: DiallingPlan?): ListedCaller
}
