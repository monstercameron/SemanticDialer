package dev.smartdialer.ui.data

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf

/** What the user has changed about people and lists. All of it is private. */
class PeopleStore {
    /** Overrides a contact's favorite mark. */
    val favorites = mutableStateMapOf<String, Boolean>()

    /** Contact notes the user wrote or changed. */
    val notes = mutableStateMapOf<String, String>()
    val sims = mutableStateMapOf<String, Int>()

    /** People whose call history was deleted. */
    val deletedHistory = mutableStateMapOf<String, Boolean>()

    /** Senders whose message was deleted. */
    val deletedMessages = mutableStateListOf<String>()
}
