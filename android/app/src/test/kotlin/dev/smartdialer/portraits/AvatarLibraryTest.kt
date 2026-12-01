@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.portraits

import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

private const val SIDE = 100

/** Which picture an avatar shows, and what is kept of the pictures. */
class AvatarLibraryTest {
    private val number = PhoneNumber("+15550100")
    private val ada = PersonId("ada")
    private val photo = FileRef("content://com.android.contacts/display_photo/1")
    private val contact = Contact(ada, "Ada", listOf(PersonNumber(number)), photo = photo)
    private val portrait = Portrait(ada, PortraitType.Photo, media = PortraitMedia(FileRef("portrait/a")))

    private val ofPortrait = AvatarImage.OfPortrait(portrait)
    private val ofContact = AvatarImage.OfContact(photo)

    private val made = mutableListOf<Pair<AvatarImage, Int>>()

    /** What cannot be made. */
    private val broken = mutableSetOf<AvatarImage>()

    private fun index(saved: List<Portrait> = emptyList(), contacts: List<Contact> = listOf(contact)) =
        MutableStateFlow<AvatarIndex?>(AvatarIndex(saved.associateBy { it.person }, contacts))

    private fun library(
        index: MutableStateFlow<AvatarIndex?>,
        maxBytes: Long = 10_000,
        render: suspend (AvatarImage, Int) -> String? = { image, side ->
            made += image to side
            if (image in broken) null else "$image@$side"
        },
    ) = AvatarLibrary(index, maxBytes, { 1_000L }, render)

    @Test
    fun `a saved portrait comes before the contact photo`() {
        val both = AvatarIndex(mapOf(ada to portrait), listOf(contact))

        assertEquals(listOf(ofPortrait, ofContact), both.imagesFor(ada))
    }

    @Test
    fun `typography leaves the contact photo, and without one the initials`() {
        val letters = Portrait(ada)

        assertEquals(listOf(ofContact), AvatarIndex(mapOf(ada to letters), listOf(contact)).imagesFor(ada))
        assertEquals(
            emptyList<AvatarImage>(),
            AvatarIndex(mapOf(ada to letters), listOf(contact.copy(photo = null))).imagesFor(ada),
        )
        assertEquals(emptyList<AvatarImage>(), AvatarIndex(emptyMap(), emptyList()).imagesFor(ada))
    }

    @Test
    fun `a portrait saved for a number serves its contact and the bare number`() {
        val byNumber = portrait.copy(person = PersonId.ofNumber(number))
        val saved = mapOf(byNumber.person to byNumber)

        assertEquals(AvatarImage.OfPortrait(byNumber), AvatarIndex(saved, listOf(contact)).imagesFor(ada).first())
        assertEquals(
            listOf(AvatarImage.OfPortrait(byNumber)),
            AvatarIndex(saved, emptyList()).imagesFor(byNumber.person),
        )
    }

    @Test
    fun `a picture is made once at each size and then comes from memory`() = runTest {
        val library = library(index())
        assertNull(library.cached(ada, SIDE))

        assertEquals("$ofContact@$SIDE", library.picture(ada, SIDE).first())
        assertEquals("$ofContact@$SIDE", library.picture(ada, SIDE).first())
        assertEquals("$ofContact@$SIDE", library.cached(ada, SIDE))
        library.picture(ada, 40).first()

        assertEquals(listOf<Pair<AvatarImage, Int>>(ofContact to SIDE, ofContact to 40), made)
    }

    @Test
    fun `a portrait that cannot be made gives way to the contact photo, and is not tried again`() = runTest {
        broken += ofPortrait
        val library = library(index(listOf(portrait)))

        assertEquals("$ofContact@$SIDE", library.picture(ada, SIDE).first())
        assertEquals("$ofContact@$SIDE", library.cached(ada, SIDE))
        library.picture(ada, SIDE).first()

        assertEquals(listOf<AvatarImage>(ofPortrait, ofContact), made.map { it.first })
    }

    @Test
    fun `a lesser picture in memory is not shown before the better one was tried`() = runTest {
        val saved = index()
        val library = library(saved)
        library.picture(ada, SIDE).first()

        saved.value = AvatarIndex(mapOf(ada to portrait), listOf(contact))

        assertNull(library.cached(ada, SIDE))
    }

    @Test
    fun `a changed portrait shows without asking again`() = runTest {
        val saved = index()
        val library = library(saved)
        val seen = mutableListOf<String?>()
        val job = launch { library.picture(ada, SIDE).collect { seen += it } }
        runCurrent()
        saved.value = AvatarIndex(mapOf(ada to portrait), listOf(contact))
        runCurrent()

        assertEquals(listOf<String?>("$ofContact@$SIDE", "$ofPortrait@$SIDE"), seen)
        job.cancel()
    }

    @Test
    fun `nothing is shown until it is known who has pictures`() = runTest {
        val unknown = MutableStateFlow<AvatarIndex?>(null)
        val library = library(unknown)
        val seen = mutableListOf<String?>()
        val job = launch { library.picture(ada, SIDE).collect { seen += it } }
        runCurrent()
        assertNull(library.cached(ada, SIDE))
        assertEquals(emptyList<String?>(), seen)
        job.cancel()
    }

    @Test
    fun `a failure is not remembered`() = runTest {
        var fail = true
        val library = library(index()) { _, _ -> if (fail) throw IOException("busy") else "picture" }

        assertNull(library.picture(ada, SIDE).first())
        fail = false

        assertEquals("picture", library.picture(ada, SIDE).first())
    }

    @Test
    fun `few pictures are made at once and a row that left asks for nothing`() = runTest {
        val people = (1..5).map { Contact(PersonId("p$it"), "P$it", photo = FileRef("content://photo/$it")) }
        val gate = CompletableDeferred<String>()
        var started = 0
        val library = library(index(contacts = people)) { _, _ ->
            started++
            gate.await()
        }
        val jobs = people.map { person -> launch { library.picture(person.id, SIDE).collect {} } }
        runCurrent()
        assertEquals(2, started)

        // The rows still waiting are scrolled away.
        jobs.drop(2).forEach { it.cancel() }
        gate.complete("picture")
        runCurrent()

        assertEquals(2, started)
        jobs.forEach { it.cancel() }
    }

    @Test
    fun `memory stays within its bound, dropping what was used longest ago`() {
        val cache = SizedCache<String, String>(maxBytes = 10) { it.length.toLong() }
        cache.put("a", "aaaa")
        cache.put("b", "bbbb")
        assertEquals("aaaa", cache.get("a"))

        cache.put("c", "cccc")

        assertNull(cache.get("b"))
        assertEquals("aaaa", cache.get("a"))
        assertEquals("cccc", cache.get("c"))
        assertEquals(8L, cache.bytes)

        cache.put("a", "aaaaaa")
        assertEquals(10L, cache.bytes)
        cache.put("huge", "x".repeat(11))
        assertNull(cache.get("huge"))
        assertEquals(10L, cache.bytes)
    }

    @Test
    fun `a picture is decoded only as large as covers its square`() {
        assertEquals(SquareCrop(100, 100, 100), squareCrop(720, 720, 100))
        assertEquals(SquareCrop(200, 100, 100), squareCrop(1440, 720, 100))
        assertEquals(SquareCrop(100, 134, 100), squareCrop(300, 400, 100))
        // A small picture is not made larger.
        assertEquals(SquareCrop(60, 80, 60), squareCrop(60, 80, 100))
    }
}
