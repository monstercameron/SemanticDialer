@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.feature.portraits

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.ContactChangeResult
import dev.smartdialer.domain.data.ContactProblem
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.PortraitRepository
import dev.smartdialer.domain.data.defaultPortrait
import dev.smartdialer.model.Contact
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Framing
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.ScreenShape
import dev.smartdialer.model.TypeLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration

/**
 * One person's portrait. Changes are made one after another on the latest saved value, so none
 * overwrites another. A file is deleted only after the portrait that drops it has been saved, and
 * a new copy is deleted again when it cannot be saved.
 *
 * [contactStill] makes the image file for the contact's picture, drawing the name it is given, or
 * null when it cannot; it must be safe to call on the main thread (see [contactPictureFile]).
 *
 * [callColor] takes the color that call screens use from a copied file, a video's at the given
 * moment, or null when it cannot be read; it must be safe to call on the main thread (see
 * [pictureColor]). The color is saved with the portrait whenever a file, or the moment of a video,
 * is chosen. Without it the portrait keeps its color.
 */
internal class PortraitEditorViewModel(
    private val person: PersonId,
    private val contacts: ContactRepository,
    private val portraits: PortraitRepository,
    private val files: PortraitFiles?,
    private val sample: Boolean = false,
    private val callColor: (suspend (FileRef, Duration) -> Long?)? = null,
    private val contactStill: suspend (Portrait, String) -> ByteArray? = { _, _ -> null },
) : ViewModel(),
    EditorActions {
    /** A framing or start moment being dragged, for the picture in [file]. */
    private class Draft(val file: FileRef, val framing: Framing? = null, val videoStart: Duration? = null)

    private data class Local(
        val importing: Boolean = false,
        val problem: EditorProblem? = null,
        val paused: Boolean = false,
        val draft: Draft? = null,
        val contactPicture: ContactPictureStatus = ContactPictureStatus.Idle,
    )

    private val local = MutableStateFlow(Local())
    private val saving = Mutex()

    private val picture: Flow<PictureStatus> = portraits.portrait(person)
        .map { it.media?.file }
        .distinctUntilChanged()
        .transformLatest { file ->
            when {
                file == null -> emit(PictureStatus.None)

                files == null -> emit(PictureStatus.Unavailable)

                else -> {
                    emit(PictureStatus.Loading)
                    emit(files.details(file)?.let(PictureStatus::Ready) ?: PictureStatus.Missing)
                }
            }
        }

    val state: StateFlow<EditorState> = combine(
        contacts.person(person),
        portraits.portrait(person),
        portraits.saved().map { person in it },
        picture,
        local,
    ) { who, portrait, custom, status, now ->
        EditorState(
            loading = false,
            person = who,
            portrait = portrait.with(now.draft),
            custom = custom,
            picture = status,
            importing = now.importing,
            problem = now.problem,
            paused = now.paused,
            offersContactPicture = offersContactPicture(who, portrait, status),
            contactPicture = now.contactPicture,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEEP_READING_MILLIS), EditorState())

    // Keep the switch available to turn off even if its source file is gone.
    private fun offersContactPicture(who: Person?, portrait: Portrait, status: PictureStatus): Boolean =
        (sample || contacts.manager != null) && who is Contact &&
            (
                portrait.useAsContactPicture ||
                    (
                        portrait.type != PortraitType.Typography &&
                            (!portrait.type.usesFile || status is PictureStatus.Ready)
                        )
                )

    override fun setContactPicture(enabled: Boolean) {
        if (local.value.contactPicture == ContactPictureStatus.Saving) return
        local.update { it.copy(problem = null, contactPicture = ContactPictureStatus.Saving) }
        viewModelScope.launch {
            // Once asked, it is finished also when the page is closed.
            withContext(NonCancellable) {
                saving.withLock {
                    try {
                        saveContactPictureChoice(enabled)
                        contactResult(if (sample) ContactPictureStatus.Idle else ContactPictureStatus.Saved(enabled))
                    } catch (stopped: CancellationException) {
                        throw stopped
                    } catch (refused: PictureChangeRefused) {
                        contactResult(failed(refused.problem))
                    } catch (_: Exception) {
                        contactResult(failed(ContactPictureProblem.Failed))
                    }
                }
            }
        }
    }

    private suspend fun saveContactPictureChoice(enabled: Boolean) {
        val before = current()
        if (before.useAsContactPicture == enabled) return
        val after = before.copy(useAsContactPicture = enabled)
        if (enabled && before.type == PortraitType.Typography) {
            throw PictureChangeRefused(ContactPictureProblem.NoPicture)
        }
        if (sample) {
            portraits.save(after)
        } else if (enabled) {
            val picture = stillForContact(before)
            // Keep the choice durable before writing to the separate Contacts database.
            portraits.save(after)
            try {
                changeContactPicture(picture)
            } catch (failed: Exception) {
                portraits.save(before)
                throw failed
            }
        } else {
            changeContactPicture(null)
            portraits.save(after)
        }
    }

    private class PictureChangeRefused(val problem: ContactPictureProblem) : Exception()

    private suspend fun stillForContact(portrait: Portrait): ByteArray {
        val who = contacts.person(person).first() as? Contact
            ?: throw PictureChangeRefused(ContactPictureProblem.NotFound)
        return contactStill(portrait, who.name) ?: throw PictureChangeRefused(ContactPictureProblem.NoPicture)
    }

    private suspend fun changeContactPicture(picture: ByteArray?, onlyIfOwned: Boolean = false) {
        if (sample) return
        val manager = contacts.manager ?: throw PictureChangeRefused(ContactPictureProblem.Failed)
        val result = manager.setPicture(person, picture, onlyIfOwned)
        if (result is ContactChangeResult.Refused) throw PictureChangeRefused(contactPictureProblem(result.problem))
    }

    private fun failed(problem: ContactPictureProblem) = ContactPictureStatus.Failed(problem)

    private fun contactResult(result: ContactPictureStatus) = local.update { it.copy(contactPicture = result) }

    private fun contactPictureProblem(problem: ContactProblem) = when (problem) {
        ContactProblem.NoPermission -> ContactPictureProblem.NoPermission
        ContactProblem.NotFound -> ContactPictureProblem.NotFound
        ContactProblem.ReadOnly -> ContactPictureProblem.ReadOnly
        ContactProblem.Empty, ContactProblem.NotMerged, ContactProblem.Failed -> ContactPictureProblem.Failed
    }

    override fun contactAccessRefused() = contactResult(failed(ContactPictureProblem.NoPermission))

    private fun Portrait.with(draft: Draft?): Portrait {
        val kept = media
        if (draft == null || kept == null || kept.file != draft.file) return this
        val framed = draft.framing?.let(kept::framedForAll) ?: kept
        return copy(media = framed.copy(videoStart = draft.videoStart ?: framed.videoStart))
    }

    override fun useTypography(layout: TypeLayout, seed: Long) =
        change { it.copy(type = PortraitType.Typography, layout = layout, seedColor = seed) }

    override fun usePreset(preset: PresetArt) =
        change { it.copy(type = PortraitType.Preset, preset = preset, seedColor = preset.callColor) }

    override fun usePicture() {
        val ready = state.value.picture as? PictureStatus.Ready ?: return
        act {
            val before = current()
            val media = before.media ?: return@act
            // A background or typography replaced the picture's color, so it is taken again.
            saveColored(before, before.copy(type = ready.details.type), media)
        }
    }

    /** Saves [portrait], which shows [media], with the color taken from that file. */
    private suspend fun saveColored(before: Portrait, portrait: Portrait, media: PortraitMedia) {
        val color = colorOf(media)
        savePortrait(before, if (color == null) portrait else portrait.copy(seedColor = color))
        if (color == null && callColor != null) report(EditorProblem.NoColors)
    }

    // A file that cannot be read for its color is still a portrait.
    private suspend fun colorOf(media: PortraitMedia): Long? = try {
        callColor?.invoke(media.file, media.videoStart)
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (_: Exception) {
        null
    }

    override fun change(change: (Portrait) -> Portrait) = act {
        val before = current()
        savePortrait(before, change(before))
    }

    private suspend fun savePortrait(before: Portrait, after: Portrait) {
        if (!before.useAsContactPicture) {
            portraits.save(after)
        } else if (after.type == PortraitType.Typography) {
            changeContactPicture(null)
            portraits.save(after.copy(useAsContactPicture = false))
        } else {
            portraits.save(after)
            if (!sample && before.stillChanged(after)) refreshContactPicture(after)
        }
    }

    private fun Portrait.stillChanged(after: Portrait): Boolean {
        if (type != after.type) return true
        if (!type.usesFile) return preset != after.preset
        val old = requireNotNull(media)
        val new = requireNotNull(after.media)
        return old.file != new.file || old.showAll != new.showAll || old.videoStart != new.videoStart ||
            old.framingFor(ScreenShape.Phone) != new.framingFor(ScreenShape.Phone)
    }

    /** Keep the newly saved portrait and tell the user if Contacts could not be refreshed. */
    private suspend fun refreshContactPicture(portrait: Portrait) {
        try {
            changeContactPicture(stillForContact(portrait), onlyIfOwned = true)
            contactResult(ContactPictureStatus.Saved(enabled = true))
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (refused: PictureChangeRefused) {
            contactResult(failed(refused.problem))
        } catch (_: Exception) {
            contactResult(failed(ContactPictureProblem.Failed))
        }
    }

    override fun previewFraming(framing: Framing) = preview { Draft(it.file, framing, it.videoStart) }

    override fun previewVideoStart(start: Duration) {
        val length = (state.value.picture as? PictureStatus.Ready)?.details?.duration ?: return
        preview { Draft(it.file, it.framing, startWithin(start, length)) }
    }

    private fun preview(next: (Draft) -> Draft) {
        val file = state.value.portrait?.media?.file ?: return
        local.update { now ->
            now.copy(draft = next(now.draft?.takeIf { it.file == file } ?: Draft(file)))
        }
    }

    override fun commitPicture() {
        val draft = local.value.draft ?: return
        act {
            try {
                val before = current()
                val after = before.with(draft)
                if (after != before) {
                    // Another moment of a video can have other colors.
                    val media = after.media
                    if (media != null && after.type == PortraitType.Video &&
                        media.videoStart != before.media?.videoStart
                    ) {
                        saveColored(before, after, media)
                    } else {
                        savePortrait(before, after)
                    }
                }
            } finally {
                // A newer drag keeps its own draft.
                local.update { if (it.draft === draft) it.copy(draft = null) else it }
            }
        }
    }

    override fun importPicture(source: String) {
        val store = files ?: return
        if (local.value.importing) return
        local.update { it.copy(importing = true, problem = null, draft = null).withoutContactResult() }
        viewModelScope.launch {
            reporting {
                when (val outcome = store.import(source)) {
                    is ImportOutcome.Refused -> report(EditorProblem.of(outcome.problem))

                    // Once copied, the file is saved or deleted even if the page is closed.
                    is ImportOutcome.Imported -> withContext(NonCancellable) {
                        saving.withLock { attach(store, outcome) }
                    }
                }
            }
            local.update { it.copy(importing = false) }
        }
    }

    private suspend fun attach(store: PortraitFiles, copy: ImportOutcome.Imported) {
        val media = PortraitMedia(copy.file, fileName = copy.name)
        val color: Long?
        try {
            color = colorOf(media)
            val before = current()
            val after = before.copy(
                type = copy.details.type,
                media = media,
                seedColor = color ?: before.seedColor,
            )
            dropping(before.media?.file) { savePortrait(before, after) }
        } catch (failed: Exception) {
            store.delete(copy.file)
            throw failed
        }
        store.settle(copy.file)
        if (color == null && callColor != null) report(EditorProblem.NoColors)
    }

    override fun removePicture() = act {
        val before = current()
        val file = before.media?.file ?: return@act
        val shown = before.type.usesFile
        val type = if (shown) PortraitType.Typography else before.type
        // The picture's color goes with it.
        val color = if (shown) defaultPortrait(person).seedColor else before.seedColor
        dropping(file) { savePortrait(before, before.copy(type = type, media = null, seedColor = color)) }
    }

    override fun reset() = act {
        val before = current()
        dropping(before.media?.file) {
            if (before.useAsContactPicture) changeContactPicture(null)
            portraits.reset(person)
        }
    }

    override fun togglePause() = local.update { it.copy(paused = !it.paused) }

    /** Saves a change that lets go of the file [old], and deletes it afterwards. */
    private suspend fun dropping(old: FileRef?, save: suspend () -> Unit) {
        val store = files
        if (old == null || store == null) {
            save()
            return
        }
        store.markPending(old)
        try {
            save()
        } catch (failed: Exception) {
            store.settle(old)
            throw failed
        }
        store.delete(old)
    }

    private suspend fun current(): Portrait = portraits.portrait(person).first()

    /** Runs one change after the others, to its end, and reports when it fails. */
    private fun act(change: suspend () -> Unit) {
        local.update { it.copy(problem = null).withoutContactResult() }
        viewModelScope.launch {
            withContext(NonCancellable) {
                saving.withLock { reporting(change) }
            }
        }
    }

    private suspend fun reporting(work: suspend () -> Unit) {
        try {
            work()
        } catch (stopped: CancellationException) {
            throw stopped
        } catch (refused: PictureChangeRefused) {
            contactResult(failed(refused.problem))
        } catch (_: Exception) {
            // Whatever went wrong in saving, the user is told that nothing changed.
            report(EditorProblem.NotSaved)
        }
    }

    private fun report(problem: EditorProblem) = local.update { it.copy(problem = problem) }

    // What was said about the contact picture was said of the portrait as it was.
    private fun Local.withoutContactResult(): Local = if (contactPicture == ContactPictureStatus.Saving) {
        this
    } else {
        copy(contactPicture = ContactPictureStatus.Idle)
    }
}
