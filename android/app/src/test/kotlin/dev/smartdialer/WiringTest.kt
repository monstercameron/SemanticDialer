package dev.smartdialer

import android.telecom.Call
import dev.smartdialer.callscreen.chosenPortrait
import dev.smartdialer.callscreen.knownCaller
import dev.smartdialer.callscreen.liveCallers
import dev.smartdialer.callscreen.savedPicture
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.feature.calls.CallerPicture
import dev.smartdialer.feature.calls.LiveCaller
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ColorSource
import dev.smartdialer.model.ColorStyle
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.SeedColor
import dev.smartdialer.model.ThemeMode
import dev.smartdialer.models.ForegroundModelStore
import dev.smartdialer.models.KeepAlive
import dev.smartdialer.phone.AlertPlan
import dev.smartdialer.phone.CallSnapshot
import dev.smartdialer.phone.Foreground
import dev.smartdialer.phone.IncomingAlert
import dev.smartdialer.phone.OngoingAlert
import dev.smartdialer.phone.OngoingStatus
import dev.smartdialer.phone.foregroundOf
import dev.smartdialer.platform.telecom.screening.CallSignals
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.speech.InMemoryModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class CallScreenSupportTest {
    private val data = FakeRepositories()
    private val number = PhoneNumber("+15550100")
    private val person = PersonId("ada")
    private val call = PhoneCall(CallId("a"), Party.Known(number), CallState.Ringing, CallDirection.Incoming)

    private fun picture(portrait: Portrait, name: String) = CallerPicture(portrait, name)

    @Test
    fun aContactIsNamed() = runTest {
        assertNull(knownCaller(data.repositories.contacts, number))
        data.contacts.put(Contact(person, "Ada", listOf(PersonNumber(number))))
        val found = knownCaller(data.repositories.contacts, number)
        assertEquals("Ada", found?.name)
        assertEquals(true, found?.isContact)
    }

    @Test
    fun aContactWithoutASavedPortraitGetsTypographyFromTheirName() = runTest {
        data.contacts.put(Contact(person, "Ada", listOf(PersonNumber(number))))
        val pictures = savedPicture(data.repositories.contacts, data.repositories.portraits, number, ::picture)
        val standIn = pictures.first()
        assertEquals("Ada", standIn?.name)
        assertEquals(defaultPortrait(person), standIn?.portrait)
        assertEquals(true, standIn?.standIn)

        data.portraits.save(Portrait(person, nameAtBottom = true))
        val shown = pictures.first { it?.standIn == false }
        assertEquals("Ada", shown?.name)
        assertEquals(true, shown?.portrait?.nameAtBottom)
    }

    @Test
    fun someoneNotInTheContactsHasOnlyAPortraitSavedForThem() = runTest {
        val pictures = savedPicture(data.repositories.contacts, data.repositories.portraits, number, ::picture)
        assertNull(pictures.first())
        data.portraits.save(Portrait(PersonId.ofNumber(number)))
        assertEquals(false, pictures.first { it != null }?.standIn)
    }

    @Test
    fun noPictureIsMadeUpWhilePortraitsCannotBeRead() = runTest {
        data.contacts.put(Contact(person, "Ada", listOf(PersonNumber(number))))
        val broken = object : PortraitRepository by data.repositories.portraits {
            override fun saved(): Flow<Map<PersonId, Portrait>> = flow { error("unreadable") }
        }
        assertNull(savedPicture(data.repositories.contacts, broken, number, ::picture).first())
    }

    @Test
    fun likelySpamGetsNoStandInButKeepsASavedPortrait() = runTest {
        val standIn = CallerPicture(defaultPortrait(person), "Ada", standIn = true)
        val saved = picture(Portrait(person), "Ada")
        val calls = flowOf(listOf(call))
        suspend fun shown(
            picture: CallerPicture,
            signals: Map<CallId, CallSignals> = emptyMap(),
            spam: Set<CallId> = emptySet(),
        ) = liveCallers(calls, flowOf(signals), flowOf(spam)) { flowOf(picture) }
            .first { it[call.id]?.pictureLoading == false }
            .getValue(call.id).picture

        assertSame(standIn, shown(standIn))
        assertNull(shown(standIn, spam = setOf(call.id)))
        assertNull(shown(standIn, signals = mapOf(call.id to CallSignals(likelySpam = true))))
        assertSame(saved, shown(saved, spam = setOf(call.id)))
    }

    @Test
    fun aStandInGoesWhenTheCallIsMarkedLater() = runTest {
        val standIn = CallerPicture(defaultPortrait(person), "Ada", standIn = true)
        val spam = MutableStateFlow(emptySet<CallId>())
        val seen = mutableListOf<Map<CallId, LiveCaller>>()
        val job = launch {
            liveCallers(flowOf(listOf(call)), flowOf(emptyMap()), spam) { flowOf(standIn) }.collect { seen += it }
        }
        runCurrent()
        assertSame(standIn, seen.last().getValue(call.id).picture)
        spam.value = setOf(call.id)
        runCurrent()
        assertNull(seen.last().getValue(call.id).picture)
        job.cancel()
    }

    @Test
    fun theContactsPortraitComesBeforeOneSavedForTheNumber() = runTest {
        data.contacts.put(Contact(person, "Ada", listOf(PersonNumber(number))))
        val chosen = chosenPortrait(data.repositories.contacts, data.repositories.portraits, number)
        val byNumber = Portrait(PersonId.ofNumber(number), seedColor = 1)
        data.portraits.save(byNumber)
        assertEquals(byNumber, chosen.first()?.portrait)
        data.portraits.save(Portrait(person, seedColor = 2))
        assertEquals(2L, chosen.first()?.portrait?.seedColor)
        data.portraits.reset(person)
        data.portraits.reset(byNumber.person)
        assertNull(chosen.first())
    }

    @Test
    fun aNumbersPortraitIsShownWhileTheContactsCannotBeRead() = runTest {
        val closed = object : ContactRepository by data.repositories.contacts {
            override suspend fun lookup(number: PhoneNumber): Person? = throw SecurityException("no access")
        }
        data.portraits.save(Portrait(PersonId.ofNumber(number)))
        val chosen = chosenPortrait(closed, data.repositories.portraits, number).first()
        assertEquals(number.raw, chosen?.name)
    }

    @Test
    fun portraitsThatCannotBeReadLeaveTheCallWithoutOne() = runTest {
        val broken = object : PortraitRepository by data.repositories.portraits {
            override fun saved(): Flow<Map<PersonId, Portrait>> = flow { error("unreadable") }
        }
        assertNull(chosenPortrait(data.repositories.contacts, broken, number).first())
    }

    @Test
    fun aCallIsListedBeforeItsPictureAndKeepsItWhileAnotherCallArrives() = runTest {
        val first = picture(Portrait(person), "Ada")
        val second = call.copy(id = CallId("b"), party = Party.Known(PhoneNumber("+15550101")))
        val calls = MutableStateFlow(listOf(call))
        val slow = CompletableDeferred<CallerPicture>()
        val seen = mutableListOf<Map<CallId, LiveCaller>>()
        val signals = flowOf(mapOf(call.id to CallSignals()))
        val job = launch {
            liveCallers(calls, signals) { asked -> flow { emit(if (asked == number) slow.await() else null) } }
                .collect { seen += it }
        }
        runCurrent()
        assertNull(seen.last().getValue(call.id).picture)
        assertEquals(true, seen.last().getValue(call.id).pictureLoading)
        slow.complete(first)
        runCurrent()
        assertSame(first, seen.last().getValue(call.id).picture)
        seen.clear()
        calls.value = listOf(call, second)
        runCurrent()
        assertTrue(seen.isNotEmpty())
        assertTrue(seen.all { it.getValue(call.id).picture === first })
        job.cancel()
    }

    @Test
    fun aCallIsLoadingOnlyUntilItIsKnownWhetherTheyHaveAPortrait() = runTest {
        val calls = MutableStateFlow(listOf(call))
        val answer = CompletableDeferred<CallerPicture?>()
        val seen = mutableListOf<Map<CallId, LiveCaller>>()
        val job = launch {
            liveCallers(calls, flowOf(emptyMap())) { flow { emit(answer.await()) } }.collect { seen += it }
        }
        runCurrent()
        assertEquals(LiveCaller(pictureLoading = true), seen.last().getValue(call.id))

        answer.complete(null)
        runCurrent()
        assertEquals(LiveCaller(), seen.last().getValue(call.id))

        // Another call arriving does not make a caller without one load again.
        seen.clear()
        calls.value = listOf(call, call.copy(id = CallId("b"), party = Party.Known(PhoneNumber("+15550101"))))
        runCurrent()
        assertTrue(seen.isNotEmpty())
        assertTrue(seen.none { it.getValue(call.id).pictureLoading })
        job.cancel()
    }

    @Test
    fun signalsAndPicturesBelongToTheirCall() = runTest {
        val portrait = Portrait(person)
        val callers = liveCallers(
            flowOf(listOf(call)),
            flowOf(mapOf(call.id to CallSignals(likelySpam = true, spamSource = "spam.csv"))),
        ) { flowOf(picture(portrait, "Ada")) }
        val found = callers.first { it[call.id]?.picture != null }.getValue(call.id)
        assertEquals(true, found.signals?.likelySpam)
        assertEquals("spam.csv", found.signals?.spamSource)
    }

    @Test
    fun aHiddenCallerHasNoPicture() = runTest {
        val hidden = call.copy(party = Party.Hidden)
        val callers = liveCallers(flowOf(listOf(hidden)), flowOf(emptyMap())) { error("nothing to look up") }
        assertTrue(callers.first().isEmpty())
    }
}

class ForegroundTest {
    private val snapshot = CallSnapshot(1, Call.STATE_RINGING, null)

    @Test
    fun aRingingCallRunsInTheForegroundUntilThereIsAnOngoingOne() {
        val ringing = IncomingAlert(snapshot, loud = true)
        assertEquals(Foreground.Incoming, foregroundOf(AlertPlan(incoming = ringing)))
        assertEquals(
            Foreground.Ongoing,
            foregroundOf(AlertPlan(ringing, OngoingAlert(snapshot, OngoingStatus.Active))),
        )
        assertNull(foregroundOf(AlertPlan()))
    }
}

class ForegroundModelStoreTest {
    private val held = mutableListOf<String>()
    private val keep = object : KeepAlive {
        override fun begin() {
            held += "begin"
        }

        override fun end() {
            held += "end"
        }
    }

    @Test
    fun theProcessIsHeldForAsLongAsAnImportRuns() = runTest {
        val store = ForegroundModelStore(InMemoryModelStore({ Instant.EPOCH }), keep)
        val result = store.import(listOf(FileRef("content://model")), ModelKind.Voice) {
            assertEquals("begin", held.last())
        }
        assertTrue(result is ImportResult.Imported)
        store.import(emptyList(), ModelKind.Voice)
        assertEquals(listOf("begin", "end", "begin", "end"), held)
    }
}

class AppThemeTest {
    @Test
    fun everySavedChoiceHasItsTheme() {
        ThemeMode.entries.forEach { assertEquals(it.name, AppearanceSettings(themeMode = it).theme().mode.name) }
        ColorSource.entries.forEach { assertEquals(it.name, AppearanceSettings(colorSource = it).theme().source.name) }
        ColorStyle.entries.forEach { assertEquals(it.name, AppearanceSettings(colorStyle = it).theme().style.name) }
        SeedColor.entries.forEach {
            val theme = AppearanceSettings(seed = it, secondSeed = it).theme()
            assertEquals(it.name, theme.seed.name)
            assertEquals(it.name, theme.secondSeed.name)
        }
    }
}
