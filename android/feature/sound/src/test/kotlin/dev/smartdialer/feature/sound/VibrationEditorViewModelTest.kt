@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import androidx.lifecycle.SavedStateHandle
import dev.smartdialer.domain.data.DataOrigin.Real
import dev.smartdialer.domain.data.DataOrigin.Sample
import dev.smartdialer.feature.sound.editor.SuggestedName
import dev.smartdialer.feature.sound.editor.VibrationEditorViewModel
import dev.smartdialer.feature.sound.editor.editedFor
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Route
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.time.Duration

class VibrationEditorViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val rig = Rig()
    private val saved = SavedStateHandle()

    private fun TestScope.editor(data: FakeRepositories, source: PatternId? = null, person: PersonId? = null) =
        data.repositories.let {
            VibrationEditorViewModel(
                source,
                person,
                it.sounds,
                it.personPrefs,
                it.settings.ring,
                SequentialIds(),
                TestTimeSource(testScheduler),
                rig.playback,
                saved,
            )
        }.also {
            watch(it.state)
            it.enter()
        }

    private val VibrationEditorViewModel.now get() = checkNotNull(state.value)

    private suspend fun FakeRepositories.patterns() = sounds.catalog().first().patterns

    @Test
    fun aNewMelodyStartsStillAndNumbered() = runTest(main.dispatcher) {
        val model = editor(repositories())

        assertEquals(List(16) { 0 }, model.now.steps)
        assertEquals(SuggestedName.New(6), model.now.suggested)
        assertEquals(false, model.now.mine)
    }

    @Test
    fun aBuiltInMelodyIsCopied() = runTest(main.dispatcher) {
        val data = repositories()
        val model = editor(data, PatternId("pulse"))
        assertEquals(false, model.now.mine)
        model.paint(0, 1)

        model.save("Pulse copy")

        val patterns = data.patterns()
        assertEquals(7, patterns.size)
        assertEquals(listOf(3, 3, 0, 0), patterns.first { it.builtIn }.steps)
        assertEquals(listOf(1, 3, 0, 0), patterns.last().steps)
        assertEquals(patterns.last().id, data.repositories.settings.ring.value.value.pattern)
        assertEquals(true, model.now.finished)
    }

    @Test
    fun savingForAPersonChoosesItForThemOnly() = runTest(main.dispatcher) {
        val data = repositories()
        val model = editor(data, person = maya)
        model.cycle(2)
        model.setSpeed(85)

        model.save("Mine")

        val pattern = data.patterns().last()
        assertEquals(Duration.ofMillis(85), pattern.step)
        assertEquals("Mine", pattern.name)
        assertEquals(pattern.id, data.personPrefs.prefs(maya).first().sound.pattern)
        assertEquals(PatternId("pulse"), data.repositories.settings.ring.value.value.pattern)
    }

    @Test
    fun ownMelodiesAreReplacedAndDeleted() = runTest(main.dispatcher) {
        val data = repositories()
        val model = editor(data, PatternId("sos"))
        assertEquals(true, model.now.mine)
        model.clear()
        model.setLength(32)

        model.save("Quiet")

        assertEquals(6, data.patterns().size)
        assertEquals(List(32) { 0 }, data.patterns().first { it.id == PatternId("sos") }.steps)

        model.delete()
        assertEquals(5, data.patterns().size)
        assertEquals(PatternId("pulse"), data.repositories.settings.ring.value.value.pattern)
    }

    @Test
    fun playingVibratesWhatIsDrawn() = runTest(main.dispatcher) {
        val model = editor(repositories())
        model.paint(0, 3)

        model.togglePlay()
        assertNotNull(rig.vibrator.current)
        model.paint(1, 3)
        assertEquals(2, rig.vibrator.starts)

        model.togglePlay()
        assertNull(rig.vibrator.current)
    }

    @Test
    fun changingTheSpeedStopsPlaying() = runTest(main.dispatcher) {
        val model = editor(repositories())
        model.paint(0, 3)
        model.togglePlay()

        model.setSpeed(180)

        assertNull(model.now.preview.key)
        assertNull(rig.vibrator.current)
    }

    @Test
    fun tappingRecordsForTheLengthOfTheMelody() = runTest(main.dispatcher) {
        val model = editor(repositories())
        model.setBrush(2)

        model.press()
        assertEquals(true, model.now.recording)
        advanceTimeBy(250)
        model.lift()
        advanceTimeBy(16 * 125L)
        runCurrent()

        assertEquals(false, model.now.recording)
        assertEquals(listOf(2, 2) + List(14) { 0 }, model.now.steps)
    }

    @Test
    fun leavingThePageDropsTheRecordingAndKeepsTheDraft() = runTest(main.dispatcher) {
        val model = editor(repositories())
        model.paint(5, 1)
        model.press()

        model.pause()
        advanceTimeBy(10_000)

        assertEquals(false, model.now.recording)
        assertEquals(1, model.now.steps[5])
    }

    @Test
    fun theDraftComesBackAfterTheProcessWasGone() = runTest(main.dispatcher) {
        val data = repositories()
        editor(data).run {
            setName("Kept")
            paint(3, 2)
        }

        val again = editor(data)

        assertEquals("Kept", again.now.name)
        assertEquals(2, again.now.steps[3])
    }

    @Test
    fun discardingStartsOver() = runTest(main.dispatcher) {
        val model = editor(repositories())
        model.paint(3, 2)

        model.discard()
        model.enter()

        assertEquals(0, model.now.steps[3])
    }

    @Test
    fun theEditorMakesTheMelodyForWhoeverTheListWasFor() {
        val editor = Route(Destination.VibrationEditor(), Sample)
        val everyone = Route(Destination.Vibration(), Sample)
        val person = Route(Destination.Vibration(maya), Sample)
        val real = Route(Destination.Vibration(maya), Real)

        assertEquals(maya, editedFor(listOf(everyone, person, editor), editor))
        assertNull(editedFor(listOf(person, everyone, editor), editor))
        assertNull(editedFor(listOf(real, editor), editor))
    }
}
