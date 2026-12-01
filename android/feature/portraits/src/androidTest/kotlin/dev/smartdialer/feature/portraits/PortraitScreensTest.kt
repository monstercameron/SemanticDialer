package dev.smartdialer.feature.portraits

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.annotation.StringRes
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Framing
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.TypeLayout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration

private val ada = Contact(PersonId("ada"), "Ada Okafor")
private val photo = PictureDetails(PortraitType.Photo, 400, 300)
private val video = PictureDetails(PortraitType.Video, 400, 300, Duration.ofSeconds(10))

private val still = defaultPortrait(ada.id).copy(layout = TypeLayout.Initials)

private fun pictured(details: PictureDetails) =
    still.copy(type = details.type, media = PortraitMedia(FileRef("portrait/ada")))

private fun editorOf(portrait: Portrait, picture: PictureStatus = PictureStatus.None) =
    EditorState(loading = false, person = ada, portrait = portrait, picture = picture)

/** Writes down what the screen asked for. */
private class RecordingActions : EditorActions {
    val calls = mutableListOf<String>()
    var framing: Framing? = null
    var start: Duration? = null

    override fun useTypography(layout: TypeLayout, seed: Long) {
        calls += "typography $layout"
    }

    override fun usePreset(preset: PresetArt) {
        calls += "preset $preset"
    }

    override fun usePicture() {
        calls += "picture"
    }

    override fun change(change: (Portrait) -> Portrait) {
        calls += "change"
    }

    override fun previewFraming(framing: Framing) {
        this.framing = framing
    }

    override fun previewVideoStart(start: Duration) {
        this.start = start
    }

    override fun commitPicture() {
        calls += "commit"
    }

    override fun importPicture(source: String) {
        calls += "import"
    }

    override fun removePicture() {
        calls += "remove"
    }

    override fun reset() {
        calls += "reset"
    }

    override fun togglePause() {
        calls += "pause"
    }

    override fun setContactPicture(enabled: Boolean) {
        calls += "contact picture $enabled"
    }

    override fun contactAccessRefused() {
        calls += "contact refused"
    }
}

/** A plain picture, or none at all when [missing]. */
private class StubPictures(private val missing: Boolean = false) : PortraitPictures {
    override suspend fun still(file: FileRef, widthPx: Int, heightPx: Int, at: Duration): Bitmap? =
        if (missing) null else Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)

    override suspend fun animation(file: FileRef, widthPx: Int, heightPx: Int): Drawable? = null

    override suspend fun videoFile(file: FileRef): File? = null
}

@RunWith(AndroidJUnit4::class)
class PortraitScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val actions = RecordingActions()

    private fun text(@StringRes id: Int): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { SmartDialerTheme { Surface { content() } } }
    }

    private fun showEditor(state: EditorState, pictures: PortraitPictures? = StubPictures(), choose: Boolean = true) {
        show {
            PortraitEditor(
                state = state,
                pictures = pictures,
                actions = actions,
                onChoose = if (choose) ({}) else null,
                onBack = {},
                onPreviewCall = {},
                onContact = {},
                modifier = Modifier,
                onContactPicture = actions::setContactPicture,
            )
        }
    }

    @Test
    fun theContactPictureChangesOnlyAfterAYes() {
        showEditor(editorOf(pictured(photo), PictureStatus.Ready(photo)).copy(offersContactPicture = true))

        compose.onNodeWithText(text(R.string.portraits_contact_use_action)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), actions.calls) }
        compose.onNodeWithText(text(R.string.portraits_contact_confirm)).performClick()

        compose.runOnIdle { assertEquals(listOf("contact picture true"), actions.calls) }
    }

    @Test
    fun theSavedContactPictureSwitchCanBeTurnedOff() {
        val portrait = pictured(photo).copy(useAsContactPicture = true)
        showEditor(editorOf(portrait, PictureStatus.Ready(photo)).copy(offersContactPicture = true))

        compose.onNodeWithText(text(R.string.portraits_contact_use_action)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("contact picture false"), actions.calls) }
    }

    @Test
    fun aContactPictureThatWasNotChangedSaysWhy() {
        val refused = ContactPictureStatus.Failed(ContactPictureProblem.NoPermission)
        showEditor(editorOf(still).copy(contactPicture = refused))

        compose.onNodeWithText(text(R.string.portraits_contact_no_permission)).performScrollTo()
        checkAccessibility()
    }

    @Test
    fun aVideoWithSoundCanBeHeardInPlaceOfTheRingtone() {
        val heard = video.copy(hasSound = true)
        showEditor(editorOf(pictured(heard), PictureStatus.Ready(heard)))

        compose.onNodeWithText(text(R.string.portraits_video_sound)).performScrollTo().performClick()

        compose.runOnIdle { assertEquals(listOf("change"), actions.calls) }
    }

    @Test
    fun aSilentVideoSaysThatTheRingtonePlays() {
        showEditor(editorOf(pictured(video), PictureStatus.Ready(video)))

        compose.onNodeWithText(text(R.string.portraits_video_silent)).performScrollTo()
    }

    private fun checkAccessibility() {
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun galleryOpensAPersonAndPassesAccessibilityChecks() {
        var opened: PersonId? = null
        show {
            PortraitGallery(
                GalleryState(loading = false, entries = listOf(GalleryEntry(ada.name, still))),
                pictures = null,
                onBack = {},
                onOpen = { opened = it },
            )
        }
        checkAccessibility()

        compose.onNodeWithText(ada.name).performClick()

        assertEquals(ada.id, opened)
    }

    @Test
    fun choosingIsOffWithoutAMediaStore() {
        showEditor(editorOf(still), pictures = null, choose = false)

        compose.onNodeWithText(text(R.string.portraits_choose_action)).performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText(text(R.string.portraits_choose_unavailable)).performScrollTo()
    }

    @Test
    fun editorPassesAccessibilityChecks() {
        showEditor(editorOf(pictured(photo), PictureStatus.Ready(photo)))

        compose.onNodeWithText(text(R.string.portraits_replace_action)).performScrollTo().assertIsEnabled()
        checkAccessibility()
    }

    @Test
    fun slidersFrameWithoutGestures() {
        showEditor(editorOf(pictured(photo), PictureStatus.Ready(photo)))

        compose.onNodeWithContentDescription(text(R.string.portraits_frame_zoom))
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(2f) }

        compose.runOnIdle {
            assertEquals(2f, actions.framing?.zoom)
            assertEquals("commit", actions.calls.last())
        }
    }

    @Test
    fun previewOffersFramingToScreenReaders() {
        showEditor(editorOf(pictured(photo), PictureStatus.Ready(photo)))
        val offersActions = SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions)
        // The actions appear once the picture is on screen.
        compose.waitUntil { compose.onAllNodes(offersActions).fetchSemanticsNodes().isNotEmpty() }
        val offered = compose.onNode(offersActions).fetchSemanticsNode().config[SemanticsActions.CustomActions]

        compose.runOnIdle {
            offered.first { it.label == text(R.string.portraits_frame_left_action) }.action()
        }

        compose.runOnIdle {
            assertEquals(-0.2f, actions.framing?.offsetX)
            assertEquals(listOf("commit"), actions.calls)
        }
    }

    @Test
    fun theWholePictureCanBeShownAndItsFileIsNamed() {
        val named = pictured(photo).let { it.copy(media = it.media?.copy(fileName = "beach.jpg")) }
        showEditor(editorOf(named, PictureStatus.Ready(photo)))

        compose.onNodeWithText("beach.jpg", substring = true).performScrollTo()
        compose.onNodeWithText(text(R.string.portraits_frame_show_all)).performScrollTo().performClick()

        compose.runOnIdle { assertEquals(listOf("change"), actions.calls) }
        checkAccessibility()
    }

    @Test
    fun videoStartsLaterByButton() {
        showEditor(editorOf(pictured(video), PictureStatus.Ready(video)))

        compose.onNodeWithText(text(R.string.portraits_video_later_action)).performScrollTo().performClick()

        compose.runOnIdle {
            assertEquals(Duration.ofSeconds(1), actions.start)
            assertEquals(listOf("commit"), actions.calls)
        }
    }

    @Test
    fun movingArtworkCanBePaused() {
        // Needs "remove animations" off; with it on there is no movement and no button.
        showEditor(editorOf(still.copy(layout = TypeLayout.Flow)))

        compose.onNodeWithText(text(R.string.portraits_pause_action)).performScrollTo().performClick()

        compose.runOnIdle { assertEquals(listOf("pause"), actions.calls) }
    }

    @Test
    fun removingAFileAsksFirst() {
        showEditor(editorOf(pictured(photo), PictureStatus.Ready(photo)))

        compose.onNodeWithText(text(R.string.portraits_remove_action)).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), actions.calls) }
        checkAccessibility()
        compose.onNodeWithText(text(R.string.portraits_remove_confirm)).performClick()

        compose.runOnIdle { assertEquals(listOf("remove"), actions.calls) }
    }

    @Test
    fun aMissingFileIsSaidAndTypographyShown() {
        val seen = mutableListOf<CallArtwork>()
        val renderer = callPortraitRenderer(StubPictures(missing = true))
        show { renderer.CallPortrait(pictured(photo), ada.name, false, Modifier) { seen += it } }

        compose.runOnIdle { assertEquals(listOf(CallArtwork.Name), seen) }
    }

    @Test
    fun theCallRendererReportsAPicture() {
        val seen = mutableListOf<CallArtwork>()
        val renderer = callPortraitRenderer(StubPictures())
        show { renderer.CallPortrait(pictured(photo), ada.name, false, Modifier) { seen += it } }

        compose.waitUntil { seen.lastOrNull() == CallArtwork.Picture }
    }

    @Test
    fun theUnknownPersonIsExplained() {
        showEditor(EditorState(loading = false))

        compose.onNodeWithText(text(R.string.portraits_editor_unknown)).assertExists()
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)).assertExists()
    }
}
