package dev.smartdialer.data

import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.SampleIdException
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RealRepositoriesTest {
    private val phone = FakeRepositories().repositories
    private val real = realRepositories(phone.contacts, phone.callLog)

    @Test
    fun whatCannotBeKeptYetIsEmpty() = runTest {
        val call = CallId("call")
        assertEquals(DataOrigin.Real, real.origin)
        assertEquals(null, real.notes.notes(call).first())
        assertTrue(real.messages.messages(limit = 10).first().isEmpty())
        assertTrue(real.recordings.recordings(10).first().isEmpty())
        assertTrue(real.transcripts.lines(call).first().isEmpty())
        assertTrue(real.places.places().first().isEmpty())
        assertTrue(real.portraits.saved().first().isEmpty())
        assertTrue(real.sounds.catalog().first().tones.isEmpty())
        assertEquals(BlockingConfig(warnSpam = false, blockSpam = false), real.rules.rules().first())
        assertFalse(real.notes.apply(call, NotesEdit.SetNote("text")))
    }

    @Test
    fun aChangeThatCannotBeKeptFails() {
        assertThrows(DataUnavailableException::class.java) {
            runTest { real.places.save(Place(PlaceId("place"), "Office")) }
        }
        assertThrows(DataUnavailableException::class.java) {
            runTest { real.settings.appearance.update { it } }
        }
    }

    @Test
    fun sampleIdsAreRefused() {
        assertThrows(SampleIdException::class.java) {
            runTest { real.places.save(Place(PlaceId("sample:place"), "Office")) }
        }
    }

    @Test
    fun nothingIsRecordedWithoutSavedRules() {
        val rules = real.settings.recordingRules.value.value
        assertEquals(
            setOf(ConsentAction.Off),
            setOf(rules.oneParty, rules.everyone, rules.unknown),
        )
        assertFalse(real.settings.recording.value.value.unknownNumbers)
    }
}
