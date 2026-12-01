package dev.smartdialer.feature.places

import androidx.lifecycle.SavedStateHandle
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SettingsStores
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentBasis
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.Region
import dev.smartdialer.model.RegionCode
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class RecordingRulesViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val data = FakeRepositories(DataOrigin.Sample)
    private val ada = PersonId("sample:ada")
    private val speaks = MutableStateFlow(true)
    private val speech = NoticeSpeech(speaks) { speaks.value = it }

    private suspend fun seed(number: String = "(415) 555-0112", here: Boolean = true) {
        data.contacts.put(Contact(ada, "Ada Okafor", listOf(PersonNumber(PhoneNumber(number)))))
        data.places.save(office)
        data.places.save(gym)
        data.places.save(berlin)
        if (here) choose(office)
    }

    private suspend fun choose(place: dev.smartdialer.model.Place?) =
        data.repositories.settings.places.update { it.copy(chosenPlace = place?.id) }

    private fun TestScope.model(
        person: PersonId? = ada,
        repositories: Repositories = data.repositories,
        handle: SavedStateHandle = SavedStateHandle(),
        device: PlacesDevice? = null,
        notice: NoticeSpeech = speech,
    ) = RecordingRulesViewModel(handle, person, repositories, device, notice)
        .also { it.state.launchIn(backgroundScope) }

    private val RecordingRulesViewModel.now get() = requireNotNull(state.value)

    private val RulesState.action get() = call.decision.action
    private val RulesState.reason get() = call.decision.reason

    /** The fakes' repositories with another way to read the recording choices. */
    private fun withRules(rules: SettingsStore<RecordingRuleSettings>): Repositories {
        val base = data.repositories
        val stores = base.settings
        return Repositories(
            base.origin, base.contacts, base.callLog, base.notes, base.transcripts, base.recordings,
            base.messages, base.personPrefs, base.rules, base.places, base.portraits, base.sounds,
            SettingsStores(
                stores.appearance, stores.ring, stores.gestures, stores.screening, stores.takeMessage,
                stores.replies, stores.recording, rules, stores.places, stores.backup,
            ),
        )
    }

    @Test
    fun showsBothSidesAndTheOutcome() = runTest(main.dispatcher) {
        seed()
        val state = model().now
        assertEquals("Ada Okafor", state.call.name)
        assertEquals(
            listOf(
                SideSummary(ConsentBasis.YourPlace, listOf(texas), ConsentRule.One),
                SideSummary(ConsentBasis.TheirNumber, listOf(RegionCode("US-CA")), ConsentRule.All),
            ),
            state.call.sides,
        )
        assertEquals(ConsentAction.Announce, state.action)
        assertEquals(ConsentReason.SomeoneNeedsEveryone, state.reason)
    }

    @Test
    fun aRegionSetForThePersonIsASideOfItsOwn() = runTest(main.dispatcher) {
        seed("(512) 555-0100")
        val model = model()
        assertEquals(ConsentAction.Quiet, model.now.action)
        data.personPrefs.update(ada) { it.copy(region = RegionCode("US-FL")) }
        assertEquals(3, model.now.call.sides.size)
        assertEquals(ConsentBasis.TheirSetRegion, model.now.call.sides.last().basis)
        assertEquals(ConsentAction.Announce, model.now.action)
    }

    @Test
    fun theExplanationNamesTheChoiceThatStopsRecording() = runTest(main.dispatcher) {
        seed()
        data.personPrefs.update(ada) { it.copy(region = RegionCode("ZZ")) }
        val model = model()
        assertEquals(ConsentAction.Announce, model.now.action)
        model.choose(Situation.Unknown, ConsentAction.Off)
        assertEquals(ConsentAction.Off, model.now.action)
        assertEquals(ConsentReason.SomeoneUnknown, model.now.reason)
        model.choose(Situation.Unknown, ConsentAction.Announce)
        model.choose(Situation.OneParty, ConsentAction.Off)
        assertEquals(ConsentAction.Off, model.now.action)
        assertEquals(ConsentReason.SomeoneOneParty, model.now.reason)
    }

    @Test
    fun australiaIsAlwaysOffWhateverIsChosen() = runTest(main.dispatcher) {
        seed("+61 2 5550 0100")
        val model = model()
        Situation.entries.forEach { model.choose(it, ConsentAction.Announce) }
        assertEquals(ConsentAction.Off, model.now.action)
        assertEquals(ConsentReason.RecordingOffRegion(RegionCode("AU")), model.now.reason)
        model.setStricter(RegionCode("AU"), false)
        assertEquals(ConsentAction.Off, model.now.action)
        assertTrue(alwaysOff(RegionCode("AU")))
        assertFalse(alwaysOff(texas))
    }

    @Test
    fun theNoticeCannotBeTurnedOffWhereItIsNeeded() = runTest(main.dispatcher) {
        seed()
        val model = model()
        model.choose(Situation.Everyone, ConsentAction.Quiet)
        model.choose(Situation.Unknown, ConsentAction.Quiet)
        assertEquals(RecordingRuleSettings(), model.now.choices)
        assertFalse(model.now.saveFailed)
        assertFalse(ConsentAction.Quiet in Situation.Everyone.allowed)
        assertFalse(ConsentAction.Quiet in Situation.Unknown.allowed)
        model.choose(Situation.Everyone, ConsentAction.Off)
        assertEquals(ConsentAction.Off, model.now.action)
        model.choose(Situation.OneParty, ConsentAction.Announce)
        assertEquals(ConsentAction.Announce, model.now.choices.oneParty)
    }

    @Test
    fun unreadableChoicesAreShownAsNotRecording() = runTest(main.dispatcher) {
        seed("(512) 555-0100")
        val model = model(repositories = withRules(BrokenStore(RecordingRuleSettings())))
        assertTrue(model.now.choicesUnreadable)
        assertEquals(NOTHING_RECORDED, model.now.choices)
        assertEquals(ConsentAction.Off, model.now.action)
        assertEquals(ConsentReason.Unreadable, model.now.reason)
        model.choose(Situation.OneParty, ConsentAction.Quiet)
        assertTrue(model.now.saveFailed)
        assertEquals(ConsentAction.Off, model.now.action)
    }

    @Test
    fun lostChoicesThatAllSayNoMeanNoRecording() = runTest(main.dispatcher) {
        seed("(512) 555-0100")
        data.repositories.settings.recordingRules.update { NOTHING_RECORDED }
        assertEquals(ConsentAction.Off, model().now.action)
    }

    @Test
    fun unreadablePlacesMeanNoRecording() = runTest(main.dispatcher) {
        seed()
        val base = data.repositories
        val broken = Repositories(
            base.origin, base.contacts, base.callLog, base.notes, base.transcripts, base.recordings,
            base.messages, base.personPrefs, base.rules, BrokenPlaces, base.portraits, base.sounds,
            base.settings,
        )
        val state = model(repositories = broken).now
        assertTrue(state.placesUnreadable)
        assertEquals(ConsentAction.Off, state.action)
        assertEquals(ConsentReason.Unreadable, state.reason)
    }

    @Test
    fun anUnreadableContactRegionMeansNoRecording() = runTest(main.dispatcher) {
        seed()
        val base = data.repositories
        val prefs = object : dev.smartdialer.domain.data.PersonPrefsRepository by base.personPrefs {
            override fun prefs(id: PersonId) = flow<dev.smartdialer.model.PersonPrefs> { throw IOException() }
        }
        val broken = Repositories(
            base.origin, base.contacts, base.callLog, base.notes, base.transcripts, base.recordings,
            base.messages, prefs, base.rules, base.places, base.portraits, base.sounds, base.settings,
        )
        assertEquals(ConsentReason.Unreadable, model(repositories = broken).now.reason)
    }

    @Test
    fun aNeverRecordPlaceWins() = runTest(main.dispatcher) {
        seed()
        choose(gym)
        val state = model().now
        assertEquals(ConsentReason.NeverRecordPlace(gym), state.reason)
        assertTrue(state.call.finding.certainlyAt(gym))
    }

    @Test
    fun notKnowingWhereYouAreNeverRulesOutANeverRecordPlace() = runTest(main.dispatcher) {
        seed(here = false)
        val state = model().now
        assertEquals(ConsentReason.NeverRecordPlace(gym), state.reason)
        assertFalse(state.call.finding.certainlyAt(gym))
        val yours = state.call.sides.first()
        assertEquals(ConsentBasis.YourPlace, yours.basis)
        assertTrue(null in yours.regions)
    }

    @Test
    fun aPhoneThatCannotSpeakTheNoticeDoesNotRecord() = runTest(main.dispatcher) {
        seed()
        val model = model()
        assertTrue(model.now.canPreviewSpeech)
        model.previewSpeech(false)
        assertFalse(model.now.canSpeakNotice)
        assertEquals(ConsentReason.CannotSpeakNotice, model.now.reason)
    }

    @Test
    fun aRealPhoneCannotPretendToSpeak() = runTest(main.dispatcher) {
        seed()
        val model = model(notice = NoticeSpeech(MutableStateFlow(false)))
        model.previewSpeech(true)
        assertFalse(model.now.canPreviewSpeech)
        assertFalse(model.now.canSpeakNotice)
        assertEquals(ConsentAction.Off, model.now.action)
    }

    @Test
    fun withNobodyChosenTheOtherSideIsUnknown() = runTest(main.dispatcher) {
        seed("(512) 555-0100")
        val state = model(person = null).now
        assertEquals(ConsentRule.Unknown, state.call.decision.level)
        assertEquals(ConsentReason.SomeoneUnknown, state.reason)
    }

    @Test
    fun aStricterRegionNeedsEveryone() = runTest(main.dispatcher) {
        seed("(512) 555-0100")
        val model = model()
        model.setStricter(texas, true)
        assertEquals(ConsentAction.Announce, model.now.action)
        assertEquals(ConsentRule.All, model.now.ruleOf(requireNotNull(regionOf(texas))))
        model.setStricter(texas, false)
        assertEquals(ConsentAction.Quiet, model.now.action)
    }

    @Test
    fun searchIgnoresCaseAccentsAndSpacesAndSurvivesRecreation() = runTest(main.dispatcher) {
        seed()
        val handle = SavedStateHandle()
        model(handle = handle).search("  gérMany ")
        val restored = model(handle = handle)
        assertEquals("  gérMany ", restored.now.query)
        assertEquals(listOf("Germany"), restored.now.regions().map { it.name })
        val spanish = { region: Region -> if (region.code == RegionCode("ES")) "España" else region.name }
        assertEquals(listOf("ES"), searchRegions(" espana ", spanish).map { it.code.value })
        assertEquals(listOf("ES"), searchRegions("spain", spanish).map { it.code.value })
        restored.search("zzz")
        assertTrue(restored.now.regions().isEmpty())
    }
}
