@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.sound

import androidx.lifecycle.SavedStateHandle
import dev.smartdialer.feature.sound.editor.Followed
import dev.smartdialer.feature.sound.editor.VibrationEditorViewModel
import dev.smartdialer.feature.sound.model.SoundName
import dev.smartdialer.feature.sound.model.id
import dev.smartdialer.feature.sound.pattern.LoudnessMeter
import dev.smartdialer.feature.sound.pattern.PcmFormat
import dev.smartdialer.feature.sound.pattern.addPcm
import dev.smartdialer.feature.sound.pattern.stepsFollowing
import dev.smartdialer.feature.sound.pattern.toWaveform
import dev.smartdialer.feature.sound.ring.AppRinger
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.feature.sound.tones.SAMPLE_RATE
import dev.smartdialer.feature.sound.tones.render
import dev.smartdialer.feature.sound.tones.tuneIds
import dev.smartdialer.feature.sound.tones.tuneOf
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.ToneId
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val RATE = 8_000
private const val STEP = 125

/** The samples of one step at [RATE]. */
private const val PER_STEP = RATE * STEP / 1_000

private fun pcm16(samples: List<Short>): ByteBuffer {
    val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    samples.forEach { bytes.putShort(it) }
    bytes.flip()
    return bytes
}

/** A square wave of one step at each of [levels]. */
private fun spans(vararg levels: Int) = levels.flatMap { level ->
    List(PER_STEP) { (if (it % 2 == 0) level else -level).toShort() }
}

class LoudnessTest {
    private fun follow(samples: List<Short>, steps: Int, channels: Int = 1, startMicros: Long = 0): List<Int> {
        val meter = LoudnessMeter(STEP, steps)
        meter.addPcm(pcm16(samples), PcmFormat.Signed16, channels, RATE, startMicros)
        return stepsFollowing(checkNotNull(meter.loudness()))
    }

    @Test
    fun eachStepTakesItsStrengthFromItsShareOfTheLoudest() {
        val steps = follow(spans(20_000, 12_000, 7_000, 2_000, 0), steps = 5)

        assertEquals(listOf(3, 2, 1, 0, 0), steps)
    }

    @Test
    fun aQuietSoundIsFollowedAsCloselyAsALoudOne() {
        assertEquals(listOf(3, 2, 1), follow(spans(200, 120, 70), steps = 3))
    }

    @Test
    fun silenceMakesNoMelodyAndStepsPastTheEndStayStill() {
        assertEquals(listOf(0, 0), follow(spans(0, 0), steps = 2))
        assertEquals(listOf(3, 0, 0), follow(spans(9_000), steps = 3))
    }

    @Test
    fun whatComesBeforeTheStartIsLeftOut() {
        // The sound handed over begins two steps before the melody does.
        val steps = follow(spans(30_000, 30_000, 10_000, 4_000), steps = 2, startMicros = -2L * STEP * 1_000)

        assertEquals(listOf(3, 1), steps)
    }

    @Test
    fun channelsShareTheTime() {
        val stereo = spans(20_000, 8_000).flatMap { listOf(it, it) }

        assertEquals(listOf(3, 1), follow(stereo, steps = 2, channels = 2))
    }

    @Test
    fun otherWaysOfWritingNumbersReadTheSame() {
        fun loudness(format: PcmFormat, write: ByteBuffer.() -> Unit): Double {
            val bytes = ByteBuffer.allocate(format.bytes).order(ByteOrder.LITTLE_ENDIAN)
            bytes.write()
            bytes.flip()
            val meter = LoudnessMeter(STEP, 1)
            meter.addPcm(bytes, format, 1, RATE, 0)
            return checkNotNull(meter.loudness()).single()
        }

        assertEquals(0.5, loudness(PcmFormat.Unsigned8) { put(64) }, 0.001)
        assertEquals(0.5, loudness(PcmFormat.Signed16) { putShort(-16_384) }, 0.001)
        assertEquals(0.5, loudness(PcmFormat.Signed24) { put(byteArrayOf(0, 0, -64)) }, 0.001)
        assertEquals(0.5, loudness(PcmFormat.Signed32) { putInt(1 shl 30) }, 0.001)
        assertEquals(0.5, loudness(PcmFormat.Float32) { putFloat(-0.5f) }, 0.001)
    }

    @Test
    fun nothingReadIsNotASilentSound() {
        assertNull(LoudnessMeter(STEP, 4).loudness())
    }

    @Test
    fun everyBuiltInToneGivesAMelodyWithItsRhythm() {
        tuneIds.forEach { id ->
            val meter = LoudnessMeter(STEP, 32)
            val samples = checkNotNull(tuneOf(id)).render().toList()
            meter.addPcm(pcm16(samples), PcmFormat.Signed16, 1, SAMPLE_RATE, 0)

            val steps = stepsFollowing(checkNotNull(meter.loudness()))

            assertTrue(id.value, 3 in steps)
            assertTrue(id.value, steps.toSet().size > 1)
        }
    }
}

class FollowRingtoneTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val rig = Rig()

    private fun TestScope.editor(data: FakeRepositories, person: PersonId? = null) = data.repositories.let {
        VibrationEditorViewModel(
            null,
            person,
            it.sounds,
            it.personPrefs,
            it.settings.ring,
            SequentialIds(),
            TestTimeSource(testScheduler),
            rig.devices,
            SavedStateHandle(),
        )
    }.also {
        watch(it.state)
        it.enter()
    }

    private val VibrationEditorViewModel.now get() = checkNotNull(state.value)

    private val followed = List(32) { listOf(3, 2, 1, 0)[it % 4] }

    @Test
    fun followingEveryonesRingtoneMakesALongEditableMelody() = runTest(main.dispatcher) {
        val model = editor(repositories())

        model.follow()

        assertEquals(listOf(builtInUri("chime") to 0L), rig.loudness.read)
        assertEquals(followed, model.now.steps)
        assertEquals(false, model.now.following)
        assertEquals(followed, (model.now.followed as Followed.Made).steps)

        model.paint(3, 2)
        assertEquals(2, model.now.steps[3])
        assertNull(model.now.followed)
    }

    @Test
    fun aPersonsOwnPickedSoundIsTheOneFollowed() = runTest(main.dispatcher) {
        val data = repositories()
        data.personPrefs.update(maya) { it.copy(sound = PersonSound(tone = pickedTone.id)) }
        rig.tones.files += pickedTone
        val model = editor(data, person = maya)

        model.follow()

        assertEquals(listOf(pickedTone.uri to 0L), rig.loudness.read)
        assertEquals(SoundName.Text("My song"), (model.now.followed as Followed.Made).tone)
    }

    @Test
    fun aSoundThatCannotBeReadLeavesTheMelodyAsItWas() = runTest(main.dispatcher) {
        rig.loudness.values = null
        val model = editor(repositories())
        model.paint(0, 2)

        model.follow()

        assertEquals(Followed.Unreadable, model.now.followed)
        assertEquals(listOf(2) + List(15) { 0 }, model.now.steps)
        assertEquals(false, model.now.following)
    }

    @Test
    fun aSoundThatIsGoneCannotBeRead() = runTest(main.dispatcher) {
        val data = repositories()
        data.repositories.settings.ring.update { it.copy(tone = ToneId("gone")) }
        val model = editor(data)

        model.follow()

        assertEquals(Followed.Unreadable, model.now.followed)
        assertEquals(emptyList<Pair<String, Long>>(), rig.loudness.read)
    }

    @Test
    fun aSilentSoundSaysSoAndChangesNothing() = runTest(main.dispatcher) {
        rig.loudness.values = listOf(0.0)
        val model = editor(repositories())
        model.paint(0, 2)

        model.follow()

        assertEquals(Followed.Silent, model.now.followed)
        assertEquals(2, model.now.steps[0])
        assertEquals(16, model.now.steps.size)
    }

    @Test
    fun drawingWhileTheSoundIsReadKeepsTheDrawing() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        rig.loudness.gate = gate
        val model = editor(repositories())
        model.follow()
        assertEquals(true, model.now.following)

        model.paint(1, 3)
        gate.complete(Unit)
        runCurrent()

        assertEquals(false, model.now.following)
        assertEquals(listOf(0, 3) + List(14) { 0 }, model.now.steps)
    }

    @Test
    fun theSavedMelodyIsWhatTheCallVibratesWith() = runTest(main.dispatcher) {
        val data = repositories()
        val model = editor(data, person = maya)
        model.follow()

        model.save("Following")

        val saved = data.sounds.catalog().first().patterns.last()
        assertEquals(followed, saved.steps)
        assertEquals(saved.id, data.personPrefs.prefs(maya).first().sound.pattern)

        val ringer = AppRinger(
            data.repositories,
            rig.playback,
            rig.contactTones,
            rig.backup,
            this,
            testAppDispatchers(testScheduler),
        )
        val call = RingingCall(CallId("1"), number = mayaNumber, emergencyCallback = false)
        ringer.ring(call)
        runCurrent()
        assertEquals(saved.toWaveform(strengthControl = true), rig.vibrator.current)
        ringer.stop()

        // A phone that cannot vary the strength plays the same rhythm, on or off.
        rig.vibrator.strengthControl = false
        ringer.ring(call)
        runCurrent()
        val onOff = checkNotNull(rig.vibrator.current)
        assertEquals(saved.toWaveform(strengthControl = false), onOff)
        assertEquals(setOf(0, 255), onOff.amplitudes.toSet())
        ringer.stop()
    }
}
