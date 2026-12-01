package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.Contact
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.PeopleStore
import dev.smartdialer.ui.data.RecentCall
import dev.smartdialer.ui.data.SampleData
import java.util.WeakHashMap

internal const val SPAM_NAME = "Likely spam"
internal const val SAMPLE_NOTE_PERSON = "Ada Okafor"
internal const val SAMPLE_NOTE = "Prefers afternoons"

/**
 * What the everyday pages change. The fields held here are passing choices that last while the
 * app runs; what is kept goes to [PeopleStore].
 */
@Stable
internal class EverydayStore(private val people: PeopleStore) {
    /** The assistant banner stays away until the app starts again. */
    var bannerDismissed by mutableStateOf(false)
    var typeFilter by mutableIntStateOf(0)
    var placeFilter by mutableStateOf<String?>(null)
    var dialed by mutableStateOf("")
    var query by mutableStateOf("")

    val sims get() = people.sims

    fun isFavorite(contact: Contact): Boolean = people.favorites[contact.name] ?: contact.favorite
    fun setFavorite(name: String, favorite: Boolean) {
        people.favorites[name] = favorite
    }

    fun noteFor(name: String): String = people.notes[name] ?: if (name == SAMPLE_NOTE_PERSON) SAMPLE_NOTE else ""
    fun isNoteEdited(name: String): Boolean = name in people.notes
    fun setNote(name: String, text: String) {
        people.notes[name] = text
    }

    fun simFor(name: String): Int = people.sims[name] ?: 1

    fun hasHistory(name: String): Boolean = people.deletedHistory[name] != true
    fun deleteHistory(name: String) {
        people.deletedHistory[name] = true
    }

    fun recents(): List<RecentCall> = SampleData.recents.filter { hasHistory(it.name) }
}

private val stores = WeakHashMap<AppState, EverydayStore>()

@Composable
internal fun rememberEverydayStore(): EverydayStore {
    val app = LocalAppState.current
    return remember(app) { stores.getOrPut(app) { EverydayStore(app.people) } }
}

internal fun contactNamed(name: String): Contact? = SampleData.contacts.firstOrNull { it.name == name }

/** The number to show for a person or a bare number. Blocked calls keep theirs in the note. */
internal fun numberFor(name: String): String {
    if (name != SPAM_NAME) return SampleData.numberOf(name)
    val note = SampleData.recents.firstOrNull { it.name == name }?.note ?: return name
    return note.indexOf('(').takeIf { it >= 0 }?.let { note.substring(it) } ?: name
}

internal fun firstName(name: String): String = name.substringBefore(' ')
