package dev.smartdialer.feature.portraits

import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.Framing
import dev.smartdialer.model.LetterStyle
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.ScreenShape
import dev.smartdialer.model.TypeLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/** Looks, framing and movement. */
class EditorViewModelTest : EditorHarness() {
    @Test
    fun `shows the person and the default portrait`() = test {
        val state = editor().state.value

        assertFalse(state.loading)
        assertEquals(ada, state.person)
        assertEquals(defaultPortrait(ada.id), state.portrait)
        assertEquals(PictureStatus.None, state.picture)
        assertFalse(state.custom)
    }

    @Test
    fun `an unknown person is not loading and not found`() = test {
        val state = editor(PersonId("nobody")).state.value

        assertFalse(state.loading)
        assertNull(state.person)
    }

    @Test
    fun `choosing a layout saves it at once`() = test {
        val editor = editor()
        editor.useTypography(TypeLayout.Poster, 7)

        assertEquals(TypeLayout.Poster, saved().layout)
        assertEquals(7L, saved().seedColor)
        assertTrue(editor.state.value.custom)
    }

    @Test
    fun `a background lends its color`() = test {
        editor().usePreset(PresetArt.Plum)

        assertEquals(PortraitType.Preset, saved().type)
        assertEquals(PresetArt.Plum.callColor, saved().seedColor)
    }

    @Test
    fun `changes do not overwrite each other`() = test {
        val editor = editor()
        editor.change { it.copy(letterStyle = LetterStyle.Bold) }
        editor.change { it.copy(nameAtBottom = true) }

        assertEquals(LetterStyle.Bold, saved().letterStyle)
        assertTrue(saved().nameAtBottom)
    }

    @Test
    fun `framing shows at once and is saved for every screen when committed`() = test {
        val before = withPicture()
        val editor = editor()
        val framing = Framing(2f, -0.5f, 0.25f)
        editor.previewFraming(framing)

        assertEquals(framing, editor.state.value.portrait?.media?.framingFor(ScreenShape.FoldOpen))
        assertEquals(before, saved())

        editor.commitPicture()

        ScreenShape.entries.forEach { assertEquals(framing, saved().media?.framingFor(it)) }
    }

    @Test
    fun `a framing that cannot be saved is taken back`() = test {
        val before = withPicture()
        portraits.failing = true
        val editor = editor()
        editor.previewFraming(Framing(3f))
        editor.commitPicture()

        assertEquals(before, editor.state.value.portrait)
        assertEquals(EditorProblem.NotSaved, editor.state.value.problem)
    }

    @Test
    fun `the video start is kept within the video`() = test {
        withPicture(video)
        val editor = editor()
        editor.previewVideoStart(Duration.ofMinutes(1))
        editor.commitPicture()

        assertEquals(Duration.ofMillis(9_500), saved().media?.videoStart)
    }

    @Test
    fun `framing and start moment previewed together are both saved`() = test {
        withPicture(video)
        val editor = editor()
        editor.previewFraming(Framing(2f))
        editor.previewVideoStart(Duration.ofSeconds(2))
        editor.commitPicture()

        assertEquals(Duration.ofSeconds(2), saved().media?.videoStart)
        assertEquals(Framing(2f), saved().media?.framingFor(ScreenShape.Phone))
    }

    @Test
    fun `the next change clears the last problem`() = test {
        portraits.failing = true
        val editor = editor()
        editor.usePreset(PresetArt.Slate)
        assertEquals(EditorProblem.NotSaved, editor.state.value.problem)

        portraits.failing = false
        editor.usePreset(PresetArt.Slate)

        assertNull(editor.state.value.problem)
    }

    @Test
    fun `movement can be paused`() = test {
        val editor = editor()
        editor.togglePause()
        assertTrue(editor.state.value.paused)

        editor.togglePause()
        assertFalse(editor.state.value.paused)
    }

    @Test
    fun `moving artwork is recognised`() {
        val plain = defaultPortrait(ada.id).copy(layout = TypeLayout.Initials)
        val media = PortraitMedia(old)

        assertFalse(plain.moves(fileShown = false))
        assertTrue(plain.copy(layout = TypeLayout.Flow).moves(fileShown = false))
        assertTrue(plain.copy(type = PortraitType.Preset, preset = PresetArt.Aurora).moves(fileShown = false))
        assertTrue(plain.copy(type = PortraitType.Video, media = media).moves(fileShown = true))
        assertFalse(plain.copy(type = PortraitType.Photo, media = media).moves(fileShown = true))
        assertFalse(plain.copy(type = PortraitType.Gif, media = media).moves(fileShown = false))
    }
}
