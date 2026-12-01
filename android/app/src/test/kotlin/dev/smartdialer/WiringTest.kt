package dev.smartdialer

import android.telecom.Call
import dev.smartdialer.callscreen.knownCaller
import dev.smartdialer.callscreen.liveCallers
import dev.smartdialer.callscreen.savedPicture
import dev.smartdialer.domain.speech.ImportResult
import dev.smartdialer.feature.calls.CallerPicture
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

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
    fun onlyASavedPortraitIsShown() = runTest {
        data.contacts.put(Contact(person, "Ada", listOf(PersonNumber(number))))
        val pictures = savedPicture(data.repositories.contacts, data.repositories.portraits, number, ::picture)
        assertNull(pictures.first())
        data.portraits.save(Portrait(person, nameAtBottom = true))
        val shown = pictures.first { it != null }
        assertEquals("Ada", shown?.name)
        assertEquals(true, shown?.portrait?.nameAtBottom)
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
