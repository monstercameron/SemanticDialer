@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.portraits

import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class GalleryViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val repositories = fakeRepositories()
    private val files = FakePortraitFiles()

    private fun TestScope.gallery(store: PortraitFiles? = files): PortraitGalleryViewModel {
        val viewModel = PortraitGalleryViewModel(
            repositories.contacts,
            repositories.portraits,
            store,
            compute = main.dispatcher,
        )
        viewModel.state.launchIn(backgroundScope)
        return viewModel
    }

    private val pictured = defaultPortrait(ben.id).copy(
        type = PortraitType.Photo,
        media = PortraitMedia(FileRef("portrait/ben")),
    )

    @Test
    fun `lists contacts by name with their saved or default portrait`() = runTest(main.dispatcher) {
        repositories.portraits.save(pictured)
        val state = gallery().state.value

        assertFalse(state.loading)
        assertEquals(listOf("Ada Okafor", "Ben Alvarez"), state.entries.map { it.name })
        assertEquals(listOf(defaultPortrait(ada.id), pictured), state.entries.map { it.portrait })
        assertEquals(1, state.pictured)
    }

    @Test
    fun `follows changes`() = runTest(main.dispatcher) {
        val gallery = gallery()
        assertEquals(0, gallery.state.value.pictured)

        repositories.portraits.save(pictured)

        assertEquals(1, gallery.state.value.pictured)
    }

    @Test
    fun `tidies up knowing which files are in use`() = runTest(main.dispatcher) {
        repositories.portraits.save(pictured)
        gallery()

        assertEquals(setOf(FileRef("portrait/ben")), files.sweptWith)
    }

    @Test
    fun `a failed tidy up does not matter`() = runTest(main.dispatcher) {
        files.failSweep = true

        assertEquals(2, gallery().state.value.entries.size)
        assertNull(files.sweptWith)
    }

    @Test
    fun `works without a media store`() = runTest(main.dispatcher) {
        assertEquals(2, gallery(store = null).state.value.entries.size)
    }
}
