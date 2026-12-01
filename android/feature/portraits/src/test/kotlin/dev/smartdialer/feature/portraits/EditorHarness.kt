@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.portraits

import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule

/** An editor for Ada over fake data and files. */
abstract class EditorHarness {
    @get:Rule
    val main = MainDispatcherRule()

    internal val repositories = fakeRepositories()
    internal val files = FakePortraitFiles()
    internal val portraits = LoggingPortraits(repositories.portraits, files.log)
    internal val old = FileRef("portrait/old")

    internal fun test(block: suspend TestScope.() -> Unit) = runTest(main.dispatcher) { block() }

    internal fun TestScope.editor(person: PersonId = ada.id, store: PortraitFiles? = files): PortraitEditorViewModel {
        val viewModel = PortraitEditorViewModel(person, repositories.contacts, portraits, store)
        viewModel.state.launchIn(backgroundScope)
        return viewModel
    }

    internal suspend fun saved() = repositories.portraits.portrait(ada.id).first()

    /** Gives Ada a saved picture. */
    internal suspend fun withPicture(details: PictureDetails = photo): Portrait {
        files.kept[old] = details
        val portrait = defaultPortrait(ada.id).copy(type = details.type, media = PortraitMedia(old))
        repositories.portraits.save(portrait)
        return portrait
    }
}
