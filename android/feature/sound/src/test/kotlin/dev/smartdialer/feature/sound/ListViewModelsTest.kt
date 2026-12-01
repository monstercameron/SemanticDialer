@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.sound.model.ContactSoundViewModel
import dev.smartdialer.feature.sound.model.PEOPLE_PAGE
import dev.smartdialer.feature.sound.model.PreviewNotice
import dev.smartdialer.feature.sound.model.RingtonesViewModel
import dev.smartdialer.feature.sound.model.SoundName
import dev.smartdialer.feature.sound.model.SoundsViewModel
import dev.smartdialer.feature.sound.model.ToneBook
import dev.smartdialer.feature.sound.model.VibrationViewModel
import dev.smartdialer.feature.sound.model.deviceUri
import dev.smartdialer.feature.sound.model.id
import dev.smartdialer.feature.sound.model.plain
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.SAMPLE_ID_PREFIX
import dev.smartdialer.model.ToneId
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class ListViewModelsTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val rig = Rig()

    private suspend fun FakeRepositories.maya() = personPrefs.prefs(maya).first().sound

    private fun sounds(data: FakeRepositories, ring: SettingsStore<RingSettings> = data.repositories.settings.ring) =
        data.repositories.let { SoundsViewModel(it.contacts, it.personPrefs, it.sounds, ring, rig.tones) }

    private fun contact(data: FakeRepositories) = data.repositories.let {
        ContactSoundViewModel(
            maya,
            it.contacts,
            it.personPrefs,
            it.sounds,
            it.settings.ring,
            rig.devices,
            it.portraits,
        )
    }

    @Test
    fun aPersonWhoseVideoRingsIsSaidSo() = runTest(main.dispatcher) {
        val data = repositories()
        val model = contact(data)
        watch(model.state)
        assertEquals(false, model.state.value?.videoSound)

        val media = PortraitMedia(FileRef("portrait/video"), useVideoSound = true)
        data.portraits.save(Portrait(maya, type = PortraitType.Video, media = media))
        assertEquals(true, model.state.value?.videoSound)

        data.portraits.save(Portrait(maya, media = media))
        assertEquals(false, model.state.value?.videoSound)
    }

    private fun ringtones(data: FakeRepositories, person: PersonId?) = data.repositories.let {
        RingtonesViewModel(person, it.contacts, it.personPrefs, it.sounds, it.settings.ring, rig.devices)
    }

    private fun vibration(data: FakeRepositories, person: PersonId?) = data.repositories.let {
        VibrationViewModel(person, it.contacts, it.personPrefs, it.sounds, it.settings.ring, rig.playback)
    }

    @Test
    fun soundsListsPeopleAndCountsThoseWithTheirOwnSound() = runTest(main.dispatcher) {
        val data = repositories()
        data.personPrefs.update(maya) { it.copy(sound = PersonSound(mode = RingMode.Vibrate)) }
        data.personPrefs.update(PersonId("sam")) { it.copy(note = "Only a note") }
        val model = sounds(data)
        watch(model.state)

        val state = checkNotNull(model.state.value)
        assertEquals(listOf("Maya Chen", "Sam Roy"), state.people.map { it.name })
        assertEquals(1, state.changed)
        assertEquals(RingMode.Vibrate, state.people.first().own?.mode)
        assertNull(state.people.last().own)
        // The fake catalog holds the chime, which is worded by its id.
        assertEquals(SoundName.Resource(R.string.sound_tone_chime), state.everyone.tone)
    }

    @Test
    fun soundsSavesEveryonesChoices() = runTest(main.dispatcher) {
        val data = repositories()
        val model = sounds(data)
        watch(model.state)

        model.setMode(RingMode.Ring)
        model.setStartQuiet(false)

        assertEquals(RingMode.Ring, model.state.value?.mode)
        assertEquals(false, data.repositories.settings.ring.value.value.startQuiet)
    }

    @Test
    fun soundsShowsMorePeopleOnRequest() = runTest(main.dispatcher) {
        val data = repositories()
        repeat(PEOPLE_PAGE) { data.contacts.put(Contact(PersonId("p$it"), "Person %03d".format(it))) }
        val model = sounds(data)
        watch(model.state)
        assertEquals(PEOPLE_PAGE, model.state.value?.people?.size)
        assertEquals(true, model.state.value?.morePeople)

        model.showMore()

        assertEquals(PEOPLE_PAGE + 2, model.state.value?.people?.size)
        assertEquals(false, model.state.value?.morePeople)
    }

    @Test
    fun aChangeThatCannotBeSavedIsReported() = runTest(main.dispatcher) {
        val data = repositories()
        val real = data.repositories.settings.ring
        val refusing = object : SettingsStore<RingSettings> by real {
            override suspend fun update(change: (RingSettings) -> RingSettings) = throw UnsupportedOperationException()
        }
        val model = sounds(data, refusing)
        watch(model.state)

        model.setMode(RingMode.Silent)

        assertEquals(true, model.state.value?.saveFailed)
        assertEquals(RingMode.Both, model.state.value?.mode)
    }

    @Test
    fun aPersonsModeCanBeSetAndReset() = runTest(main.dispatcher) {
        val data = repositories()
        val model = contact(data)
        watch(model.state)

        model.setMode(RingMode.Vibrate)
        assertEquals(RingMode.Vibrate, data.maya().mode)
        assertEquals(RingMode.Vibrate, model.state.value?.effective?.mode)

        model.reset()
        assertEquals(PersonSound(), data.maya())
        assertEquals(RingMode.Both, model.state.value?.effective?.mode)
    }

    @Test
    fun ringingThroughSilentIsStoredForThePersonAndResetTakesItBack() = runTest(main.dispatcher) {
        val data = repositories()
        val model = contact(data)
        watch(model.state)
        assertEquals(false, model.state.value?.own?.ringThroughSilent)

        model.setRingThroughSilent(true)
        assertEquals(PersonSound(ringThroughSilent = true), data.maya())
        assertEquals(true, model.state.value?.own?.ringThroughSilent)

        model.reset()
        assertEquals(PersonSound(), data.maya())
    }

    @Test
    fun tryItPlaysTheBuiltInToneAndStopsOnPause() = runTest(main.dispatcher) {
        val model = contact(repositories())
        watch(model.state)

        model.tryIt()

        assertEquals(builtInUri("chime"), rig.player.playing)
        assertEquals(true, rig.player.looping)
        assertNotNull(rig.vibrator.current)
        assertEquals(true, model.state.value?.playing)
        assertNull(model.state.value?.preview?.notice)

        model.pause()
        assertNull(rig.player.playing)
        assertNull(rig.vibrator.current)
        assertEquals(false, model.state.value?.playing)
    }

    @Test
    fun tryItPlaysTheDefaultForAToneThatCannotBeMade() = runTest(main.dispatcher) {
        rig.builtIn.fails = true
        val model = contact(repositories())
        watch(model.state)

        model.tryIt()

        assertEquals(DEFAULT_TONE, rig.player.playing)
        assertEquals(PreviewNotice.DefaultInstead, model.state.value?.preview?.notice)
        model.pause()
    }

    @Test
    fun tryItFollowsThePersonsMode() = runTest(main.dispatcher) {
        val data = repositories()
        data.personPrefs.update(maya) { it.copy(sound = PersonSound(mode = RingMode.Ring, tone = pickedTone.id)) }
        rig.tones.files += pickedTone
        val model = contact(data)
        watch(model.state)

        model.tryIt()

        assertEquals(pickedTone.uri, rig.player.playing)
        assertNull(rig.vibrator.current)
        model.pause()
    }

    @Test
    fun anUnknownPersonIsNotFound() = runTest(main.dispatcher) {
        val data = repositories()
        data.contacts.remove(maya)
        val model = contact(data)
        watch(model.state)

        assertEquals(false, model.state.value?.found)
    }

    @Test
    fun everyonesRingtoneIsChosenFromAllSources() = runTest(main.dispatcher) {
        val data = repositories()
        val model = ringtones(data, person = null)
        watch(model.state)
        val state = checkNotNull(model.state.value)
        assertEquals(ToneId("chime"), state.chosen)
        assertEquals(listOf(phoneTone.id), state.phone.map { it.id })
        assertEquals(false, state.chosenMissing)

        model.pick(phoneTone.id)

        assertEquals(phoneTone.id, data.repositories.settings.ring.value.value.tone)
        assertEquals(phoneTone.id, model.state.value?.chosen)
    }

    @Test
    fun aPersonCanGoBackToEveryonesRingtone() = runTest(main.dispatcher) {
        val data = repositories()
        val model = ringtones(data, maya)
        watch(model.state)
        assertNull(model.state.value?.chosen)
        assertEquals("Maya Chen", model.state.value?.personName)

        model.pick(phoneTone.id)
        assertEquals(phoneTone.id, data.maya().tone)

        model.pick(null)
        assertNull(data.maya().tone)
    }

    @Test
    fun aPickedFileIsKeptAndChosen() = runTest(main.dispatcher) {
        val data = repositories()
        val model = ringtones(data, maya)
        watch(model.state)

        model.addFile(pickedTone.uri)

        assertEquals(listOf(pickedTone.id), model.state.value?.files?.map { it.id })
        assertEquals(pickedTone.id, data.maya().tone)
        assertEquals(false, model.state.value?.addFailed)

        model.addFile("content://files/gone")
        assertEquals(true, model.state.value?.addFailed)
        assertEquals(pickedTone.id, data.maya().tone)
    }

    @Test
    fun aLostFileIsShownAsMissing() = runTest(main.dispatcher) {
        val data = repositories()
        data.repositories.settings.ring.update { it.copy(tone = pickedTone.id) }
        val model = ringtones(data, person = null)
        watch(model.state)

        assertEquals(true, model.state.value?.chosenMissing)
    }

    @Test
    fun previewingARingtonePlaysItOnce() = runTest(main.dispatcher) {
        val model = ringtones(repositories(), person = null)
        watch(model.state)
        val row = checkNotNull(model.state.value).phone.single()

        model.play(row)

        assertEquals(phoneTone.uri, rig.player.playing)
        assertEquals(false, rig.player.looping)
        assertEquals(row.id.value, model.state.value?.preview?.key)
        model.pause()
        assertNull(rig.player.playing)
    }

    @Test
    fun previewingABuiltInTonePlaysItsSoundAndStopsOnASecondTap() = runTest(main.dispatcher) {
        val model = ringtones(repositories(), person = null)
        watch(model.state)
        val row = checkNotNull(model.state.value).builtIn.single()

        model.play(row)
        assertEquals(builtInUri("chime"), rig.player.playing)
        assertEquals(row.id.value, model.state.value?.preview?.key)

        model.play(row)
        assertNull(rig.player.playing)
        assertNull(model.state.value?.preview?.key)
    }

    @Test
    fun previewingAToneThatCannotBeMadeSaysSo() = runTest(main.dispatcher) {
        rig.builtIn.fails = true
        val model = ringtones(repositories(), person = null)
        watch(model.state)
        val row = checkNotNull(model.state.value).builtIn.single()

        model.play(row)

        assertNull(rig.player.playing)
        assertEquals(PreviewNotice.NoToneAudio, model.state.value?.preview?.noticeFor(row.id.value))
    }

    @Test
    fun removingAFileTakesItFromEveryoneWhoChoseIt() = runTest(main.dispatcher) {
        val data = repositories()
        val sam = PersonId("sam")
        rig.tones.files += pickedTone
        data.repositories.settings.ring.update { it.copy(tone = pickedTone.id) }
        data.personPrefs.update(maya) { it.copy(sound = PersonSound(RingMode.Ring, tone = pickedTone.id)) }
        data.personPrefs.update(sam) { it.copy(sound = PersonSound(tone = phoneTone.id)) }
        val model = ringtones(data, person = null)
        watch(model.state)
        val row = checkNotNull(model.state.value).files.single()
        model.play(row)

        model.removeFile(row)

        assertNull(rig.player.playing)
        assertEquals(emptyList<ToneId>(), model.state.value?.files?.map { it.id })
        assertEquals(RingSettings().tone, data.repositories.settings.ring.value.value.tone)
        assertEquals(PersonSound(mode = RingMode.Ring), data.maya())
        assertEquals(phoneTone.id, data.personPrefs.prefs(sam).first().sound.tone)
        assertEquals(false, model.state.value?.chosenMissing)
        assertEquals(false, model.state.value?.removeFailed)
    }

    @Test
    fun aFileThatCannotBeRemovedStaysChosen() = runTest(main.dispatcher) {
        val data = repositories()
        rig.tones.files += pickedTone
        rig.tones.stuck = true
        data.repositories.settings.ring.update { it.copy(tone = pickedTone.id) }
        val model = ringtones(data, person = null)
        watch(model.state)

        model.removeFile(checkNotNull(model.state.value).files.single())

        assertEquals(true, model.state.value?.removeFailed)
        assertEquals(listOf(pickedTone.id), model.state.value?.files?.map { it.id })
        assertEquals(pickedTone.id, data.repositories.settings.ring.value.value.tone)
    }

    @Test
    fun melodiesAreSplitAndChosen() = runTest(main.dispatcher) {
        val data = repositories()
        val model = vibration(data, maya)
        watch(model.state)
        val state = checkNotNull(model.state.value)
        assertEquals(listOf(PatternId("pulse")), state.builtIn.map { it.id })
        assertEquals(5, state.yours.size)

        model.pick(PatternId("sos"))
        assertEquals(PatternId("sos"), data.maya().pattern)

        model.play(state.builtIn.single())
        assertNotNull(rig.vibrator.current)
        model.pause()
        assertNull(rig.vibrator.current)
    }

    @Test
    fun idsOfOutsideSoundsSurviveTheSampleMark() {
        val marked = ToneId(SAMPLE_ID_PREFIX + phoneTone.id.value)

        assertEquals(phoneTone.id, marked.plain())
        assertEquals(phoneTone.uri, marked.deviceUri())
        assertNull(ToneId("chime").deviceUri())
        val ownSample = ToneId(SAMPLE_ID_PREFIX + "custom")
        assertEquals(ownSample, ownSample.plain())
        assertEquals(SoundName.Missing, ToneBook(emptyList(), emptyList()).name(marked))
        assertEquals(SoundName.Text("Orion"), ToneBook(emptyList(), listOf(phoneTone)).name(marked))
    }
}
