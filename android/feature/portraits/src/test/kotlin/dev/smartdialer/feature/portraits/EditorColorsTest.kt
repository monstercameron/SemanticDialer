@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.portraits

import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.time.Duration

private const val PICTURED = 0xFF336699
private const val LATER = 0xFF993366

/** The call color taken from a file, and the file's name and framing choice. */
class EditorColorsTest : EditorHarness() {
    private val asked = mutableListOf<Pair<FileRef, Duration>>()
    private var color: Long? = PICTURED

    private fun TestScope.colored(): PortraitEditorViewModel {
        val viewModel = PortraitEditorViewModel(
            ada.id,
            repositories.contacts,
            portraits,
            files,
            callColor = { file, at ->
                asked += file to at
                color
            },
        )
        viewModel.state.launchIn(backgroundScope)
        return viewModel
    }

    @Test
    fun `an imported file lends the portrait its color`() = test {
        val editor = colored()
        editor.importPicture("content://picked/1")

        assertEquals(PICTURED, saved().seedColor)
        assertEquals(listOf(FileRef("portrait/1") to Duration.ZERO), asked)
        assertNull(editor.state.value.problem)
    }

    @Test
    fun `a file whose colors cannot be read is saved with the old color, and that is said`() = test {
        val before = withPicture()
        color = null
        val editor = colored()
        editor.importPicture("content://picked/1")

        assertEquals(FileRef("portrait/1"), saved().media?.file)
        assertEquals(before.seedColor, saved().seedColor)
        assertEquals(EditorProblem.NoColors, editor.state.value.problem)
    }

    @Test
    fun `a failure while reading colors does not lose the file`() = test {
        val editor = PortraitEditorViewModel(
            ada.id,
            repositories.contacts,
            portraits,
            files,
            callColor = { _, _ -> throw IOException("damaged") },
        )
        editor.state.launchIn(backgroundScope)
        editor.importPicture("content://picked/1")

        assertEquals(FileRef("portrait/1"), saved().media?.file)
        assertEquals(EditorProblem.NoColors, editor.state.value.problem)
    }

    @Test
    fun `going back to the kept picture takes its color again`() = test {
        withPicture()
        val editor = colored()
        editor.usePreset(PresetArt.Plum)
        assertEquals(PresetArt.Plum.callColor, saved().seedColor)

        editor.usePicture()

        assertEquals(PortraitType.Photo, saved().type)
        assertEquals(PICTURED, saved().seedColor)
    }

    @Test
    fun `another start moment of a video takes the color there`() = test {
        withPicture(video)
        val editor = colored()
        color = LATER
        editor.previewVideoStart(Duration.ofSeconds(4))
        editor.commitPicture()

        assertEquals(LATER, saved().seedColor)
        assertEquals(listOf(old to Duration.ofSeconds(4)), asked)
    }

    @Test
    fun `removing the shown picture takes its color along`() = test {
        withPicture()
        val editor = colored()
        editor.usePicture()
        editor.removePicture()

        assertEquals(defaultPortrait(ada.id).seedColor, saved().seedColor)
    }

    @Test
    fun `the picked file's name is kept, and showing all of it is a saved choice`() = test {
        files.nextName = "beach.jpg"
        val editor = colored()
        editor.importPicture("content://picked/1")
        assertEquals("beach.jpg", saved().media?.fileName)
        assertEquals(false, saved().media?.showAll)

        editor.change { it.copy(media = it.media?.copy(showAll = true)) }

        assertEquals(true, saved().media?.showAll)
        assertEquals("beach.jpg", saved().media?.fileName)
    }
}
