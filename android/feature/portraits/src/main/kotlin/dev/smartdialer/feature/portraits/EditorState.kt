package dev.smartdialer.feature.portraits

import androidx.compose.runtime.Immutable
import dev.smartdialer.model.Framing
import dev.smartdialer.model.Person
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.TypeLayout
import java.time.Duration

/** The kept picture file of a portrait, whether or not the portrait shows it now. */
internal sealed interface PictureStatus {
    /** There is none. */
    data object None : PictureStatus

    data object Loading : PictureStatus

    data class Ready(val details: PictureDetails) : PictureStatus

    /** The portrait names a file that is gone or unreadable. */
    data object Missing : PictureStatus

    /** The portrait names a file, and this app cannot handle files yet. */
    data object Unavailable : PictureStatus
}

/** Why the last change did not happen. */
internal enum class EditorProblem {
    Unsupported,
    TooLarge,
    TooLong,
    NoSpace,
    Unreadable,
    NotSaved,

    /** The picture was saved, but no call color could be taken from it. */
    NoColors,
    ;

    companion object {
        fun of(problem: ImportProblem) = when (problem) {
            ImportProblem.Unsupported -> Unsupported
            ImportProblem.TooLarge -> TooLarge
            ImportProblem.TooLong -> TooLong
            ImportProblem.NoSpace -> NoSpace
            ImportProblem.Unreadable -> Unreadable
        }
    }
}

/** Why the contact's picture was not changed. */
internal enum class ContactPictureProblem {
    /** Contacts may not be changed until the user allows it. */
    NoPermission,

    /** The contact is not there any more. */
    NotFound,

    /** The contact belongs to an app or account that allows no changes. */
    ReadOnly,

    /** No still picture could be made of the portrait. */
    NoPicture,
    Failed,
}

/** How far the last request to use the portrait as the contact's picture has got. */
internal sealed interface ContactPictureStatus {
    /** Nothing was asked since the portrait last changed. */
    data object Idle : ContactPictureStatus

    data object Saving : ContactPictureStatus

    data class Saved(val enabled: Boolean) : ContactPictureStatus

    data class Failed(val problem: ContactPictureProblem) : ContactPictureStatus
}

@Immutable
internal data class EditorState(
    val loading: Boolean = true,
    /** Null once loading is over when nobody has this id. */
    val person: Person? = null,
    /** The saved portrait, with any framing still being dragged. */
    val portrait: Portrait? = null,
    /** The user chose this portrait; otherwise it is the default. */
    val custom: Boolean = false,
    val picture: PictureStatus = PictureStatus.None,
    val importing: Boolean = false,
    val problem: EditorProblem? = null,
    /** The user stopped the movement. */
    val paused: Boolean = false,
    /** This portrait can be made the contact's picture. */
    val offersContactPicture: Boolean = false,
    val contactPicture: ContactPictureStatus = ContactPictureStatus.Idle,
)

/** What can be done on the editor. Every change is saved at once, except while dragging. */
internal interface EditorActions {
    fun useTypography(layout: TypeLayout, seed: Long)

    fun usePreset(preset: PresetArt)

    /** Shows the kept photo, GIF or video again. */
    fun usePicture()

    /** Saves another detail, such as the letter style or a switch. */
    fun change(change: (Portrait) -> Portrait)

    /** Shows a framing without saving it yet. */
    fun previewFraming(framing: Framing)

    /** Shows a video start moment without saving it yet. */
    fun previewVideoStart(start: Duration)

    /** Saves what was previewed. */
    fun commitPicture()

    /** Copies the file the picker returned and makes it the portrait. */
    fun importPicture(source: String)

    /** Deletes the app's copy of the picture and goes back to typography. */
    fun removePicture()

    /** Goes back to the default portrait. */
    fun reset()

    fun togglePause()

    /**
     * Saves the choice and updates the phone's contact. Enable only after confirmation, and
     * request permission to change contacts before calling either way.
     */
    fun setContactPicture(enabled: Boolean)

    /** The user did not allow contacts to be changed. */
    fun contactAccessRefused()
}
