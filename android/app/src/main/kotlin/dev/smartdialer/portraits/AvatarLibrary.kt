// Which picture each person's avatar shows, and the few of them kept in memory. It knows nothing
// of Android's pictures, so its rules and its cache are tested on a computer.

package dev.smartdialer.portraits

import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** A picture an avatar can show. Equal values give equal pictures, so they are what is cached. */
internal sealed interface AvatarImage {
    /** A still of a saved portrait. */
    data class OfPortrait(val portrait: Portrait) : AvatarImage

    /** The photo the phone's contacts keep. */
    data class OfContact(val photo: FileRef) : AvatarImage
}

/** Who has which pictures, from the saved portraits and the contacts. */
internal class AvatarIndex(private val saved: Map<PersonId, Portrait>, contacts: List<Contact>) {
    private val contacts = contacts.associateBy { it.id }

    /**
     * The pictures to try for [person], the best first: the portrait their calls would show, unless
     * it is typography, which leaves the initials, then their contact photo.
     */
    fun imagesFor(person: PersonId): List<AvatarImage> {
        val contact = contacts[person]
        // As for a call: the person's own portrait, else one saved for a number of theirs.
        val portrait = saved[person]
            ?: contact?.numbers?.firstNotNullOfOrNull { saved[PersonId.ofNumber(it.number)] }
        return listOfNotNull(
            portrait?.takeIf { it.type != PortraitType.Typography }?.let(AvatarImage::OfPortrait),
            contact?.photo?.let(AvatarImage::OfContact),
        )
    }
}

/** At most [maxBytes] of values, dropping those unused longest. Safe on any thread. */
internal class SizedCache<K : Any, V : Any>(private val maxBytes: Long, private val bytesOf: (V) -> Long) {
    private val entries = LinkedHashMap<K, V>(16, 0.75f, true)

    private var taken = 0L

    /** What the kept values take now. */
    val bytes: Long
        @Synchronized get() = taken

    @Synchronized
    fun get(key: K): V? = entries[key]

    @Synchronized
    fun put(key: K, value: V) {
        val old = entries.remove(key)
        if (old != null) taken -= bytesOf(old)
        val size = bytesOf(value)
        // One that could never fit would only push everything else out.
        if (size > maxBytes) return
        entries[key] = value
        taken += size
        val oldest = entries.entries.iterator()
        while (taken > maxBytes && oldest.hasNext()) {
            taken -= bytesOf(oldest.next().value)
            oldest.remove()
        }
    }
}

/** A picture, or that there turned out to be none. */
internal class Rendered<T : Any>(val picture: T?)

/** What an entry without a picture is counted as. */
private const val EMPTY_BYTES = 64L

/** Few pictures are decoded at once, so that a fast scroll does not take every thread. */
private const val AT_ONCE = 2

/**
 * The avatar pictures of one origin's people, of type [T]. [index] says who has which, and is null
 * until that is known. [render] makes a picture a number of pixels each way, or gives null when it
 * cannot; it must be safe to call on the main thread. At most [maxBytes] of pictures, as [bytesOf]
 * counts them, are kept.
 */
internal class AvatarLibrary<T : Any>(
    private val index: StateFlow<AvatarIndex?>,
    maxBytes: Long,
    bytesOf: (T) -> Long,
    private val render: suspend (AvatarImage, Int) -> T?,
) {
    private data class Key(val image: AvatarImage, val side: Int)

    private val cache = SizedCache<Key, Rendered<T>>(maxBytes) { it.picture?.let(bytesOf) ?: EMPTY_BYTES }
    private val permits = Semaphore(AT_ONCE)

    /** The picture of [person] when it is in memory now; null otherwise. It returns at once. */
    fun cached(person: PersonId, sidePx: Int): T? {
        for (image in index.value?.imagesFor(person).orEmpty()) {
            // A better picture that has not been tried yet may still come.
            val found = cache.get(Key(image, sidePx)) ?: return null
            if (found.picture != null) return found.picture
        }
        return null
    }

    /** The picture of [person], now and as their pictures change. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun picture(person: PersonId, sidePx: Int): Flow<T?> = index
        .filterNotNull()
        .map { it.imagesFor(person) }
        .distinctUntilChanged()
        .mapLatest { images -> images.firstNotNullOfOrNullSuspending { load(Key(it, sidePx)) } }
        .distinctUntilChanged()

    private suspend fun load(key: Key): T? {
        cache.get(key)?.let { return it.picture }
        return permits.withPermit {
            // Another row may have made it while this one waited.
            cache.get(key)?.let { return@withPermit it.picture }
            try {
                render(key.image, key.side).also { cache.put(key, Rendered(it)) }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Exception) {
                // Not kept: it may work another time. The initials stay.
                null
            }
        }
    }

    private suspend fun <A, B : Any> List<A>.firstNotNullOfOrNullSuspending(find: suspend (A) -> B?): B? {
        for (item in this) find(item)?.let { return it }
        return null
    }
}
