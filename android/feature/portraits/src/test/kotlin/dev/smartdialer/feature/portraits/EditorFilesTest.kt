package dev.smartdialer.feature.portraits

import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Framing
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.TypeLayout
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

/** Importing, replacing and deleting the app's copies. */
class EditorFilesTest : EditorHarness() {
    @Test
    fun `an imported file becomes the portrait and is settled`() = test {
        val editor = editor()
        editor.importPicture("content://picked/1")

        assertEquals(PortraitType.Photo, saved().type)
        assertEquals(PortraitMedia(FileRef("portrait/1")), saved().media)
        assertEquals(listOf("import portrait/1", "save", "settle portrait/1"), files.log)
        assertTrue(files.pending.isEmpty())
        assertEquals(PictureStatus.Ready(photo), editor.state.value.picture)
        assertFalse(editor.state.value.importing)
    }

    @Test
    fun `a replaced file is deleted only after the new one is saved`() = test {
        withPicture()
        files.next = video
        editor().importPicture("content://picked/2")

        assertEquals(PortraitType.Video, saved().type)
        assertEquals(
            listOf("import portrait/1", "pending portrait/old", "save", "delete portrait/old", "settle portrait/1"),
            files.log,
        )
        assertFalse(old in files.kept)
    }

    @Test
    fun `a new file starts with the default framing and start moment`() = test {
        val before = withPicture(video)
        val framed = PortraitMedia(old, videoStart = Duration.ofSeconds(3)).framedForAll(Framing(2f))
        repositories.portraits.save(before.copy(media = framed))
        files.next = video
        editor().importPicture("content://picked/2")

        assertEquals(PortraitMedia(FileRef("portrait/1")), saved().media)
    }

    @Test
    fun `a refused file changes nothing and says why`() = test {
        val before = withPicture()
        files.refusal = ImportProblem.TooLarge
        val editor = editor()
        editor.importPicture("content://picked/big")

        assertEquals(before, saved())
        assertEquals(EditorProblem.TooLarge, editor.state.value.problem)
        assertFalse(editor.state.value.importing)
        assertTrue(old in files.kept)
    }

    @Test
    fun `a file that cannot be saved is deleted and the old one kept`() = test {
        val before = withPicture()
        portraits.failing = true
        val editor = editor()
        editor.importPicture("content://picked/2")

        assertEquals(before, saved())
        assertEquals(setOf(old), files.kept.keys)
        assertTrue(files.pending.isEmpty())
        assertEquals(EditorProblem.NotSaved, editor.state.value.problem)
    }

    @Test
    fun `a second file waits while one is being copied`() = test {
        files.gate = CompletableDeferred()
        val editor = editor()
        editor.importPicture("content://picked/1")
        assertTrue(editor.state.value.importing)

        editor.importPicture("content://picked/2")
        files.gate?.complete(Unit)

        assertEquals(1, files.imports)
        assertFalse(editor.state.value.importing)
    }

    @Test
    fun `without a media store nothing is imported and a saved file counts as unavailable`() = test {
        val before = withPicture()
        val editor = editor(store = null)
        editor.importPicture("content://picked/1")

        assertEquals(before, saved())
        assertEquals(0, files.imports)
        assertEquals(PictureStatus.Unavailable, editor.state.value.picture)
    }

    @Test
    fun `a file that is gone is reported missing`() = test {
        withPicture()
        files.kept.clear()

        assertEquals(PictureStatus.Missing, editor().state.value.picture)
    }

    @Test
    fun `typography keeps the file so that it can be used again`() = test {
        withPicture()
        val editor = editor()
        editor.useTypography(TypeLayout.Stack, 1)

        assertEquals(old, saved().media?.file)
        assertTrue(old in files.kept)

        editor.usePicture()

        assertEquals(PortraitType.Photo, saved().type)
    }

    @Test
    fun `removing the file deletes the copy and goes back to typography`() = test {
        withPicture()
        editor().removePicture()

        assertEquals(PortraitType.Typography, saved().type)
        assertNull(saved().media)
        assertEquals(listOf("pending portrait/old", "save", "delete portrait/old"), files.log)
    }

    @Test
    fun `reset deletes the copy and returns the default`() = test {
        withPicture()
        val editor = editor()
        editor.reset()

        assertEquals(defaultPortrait(ada.id), saved())
        assertFalse(editor.state.value.custom)
        assertTrue(files.kept.isEmpty())
    }

    @Test
    fun `a reset that fails keeps the file`() = test {
        val before = withPicture()
        portraits.failing = true
        editor().reset()

        assertEquals(before, saved())
        assertTrue(old in files.kept)
        assertTrue(files.pending.isEmpty())
    }
}
