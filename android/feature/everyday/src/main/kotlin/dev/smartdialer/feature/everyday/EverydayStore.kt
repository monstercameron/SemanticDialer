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
import dev.smartdialer.ui.data.RecentCall
import dev.smartdialer.ui.data.SampleData
import java.util.WeakHashMap

internal const val SpamName = "Likely spam"
internal const val SampleNotePerson = "Ada Okafor"
internal const val SampleNote = "Prefers afternoons"

/** What the everyday pages change and AppState has no field for. It lives as long as its AppState. */
@Stable
internal class EverydayStore {
    /** The assistant banner stays away until the app starts again. */
    var bannerDismissed by mutableStateOf(false)
    var typeFilter by mutableIntStateOf(0)
    var placeFilter by mutableStateOf<String?>(null)
    var dialed by mutableStateOf("")
    var query by mutableStateOf("")

    private val favorites = mutableStateMapOf<String, Boolean>()
    private val editedNotes = mutableStateMapOf<String, String>()
    val sims = mutableStateMapOf<String, Int>()
    private val deletedHistory = mutableStateMapOf<String, Boolean>()

    fun isFavorite(contact: Contact): Boolean = favorites[contact.name] ?: contact.favorite
    fun setFavorite(name: String, favorite: Boolean) {
        favorites[name] = favorite
    }

    fun noteFor(name: String): String = editedNotes[name] ?: if (name == SampleNotePerson) SampleNote else ""
    fun isNoteEdited(name: String): Boolean = name in editedNotes
    fun setNote(name: String, text: String) {
        editedNotes[name] = text
    }

    fun simFor(name: String): Int = sims[name] ?: 1

    fun hasHistory(name: String): Boolean = deletedHistory[name] != true
    fun deleteHistory(name: String) {
        deletedHistory[name] = true
    }

    fun recents(): List<RecentCall> = SampleData.recents.filter { hasHistory(it.name) }
}

private val stores = WeakHashMap<AppState, EverydayStore>()

@Composable
internal fun rememberEverydayStore(): EverydayStore {
    val app = LocalAppState.current
    return remember(app) { stores.getOrPut(app) { EverydayStore() } }
}

internal fun contactNamed(name: String): Contact? = SampleData.contacts.firstOrNull { it.name == name }

/** The number to show for a person or a bare number. Blocked calls keep theirs in the note. */
internal fun numberFor(name: String): String {
    if (name != SpamName) return SampleData.numberOf(name)
    val note = SampleData.recents.firstOrNull { it.name == name }?.note ?: return name
    return note.indexOf('(').takeIf { it >= 0 }?.let { note.substring(it) } ?: name
}

internal fun firstName(name: String): String = name.substringBefore(' ')
