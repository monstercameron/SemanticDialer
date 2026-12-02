package dev.smartdialer.data

import dev.smartdialer.domain.data.CallLogRepository
import dev.smartdialer.domain.data.ContactPictureJournal
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.export.DataTransfer
import dev.smartdialer.domain.voicemail.VoicemailTextStore
import dev.smartdialer.storage.db.CallPlaceStore
import dev.smartdialer.storage.db.ConsentReadings
import dev.smartdialer.storage.db.MessageWriter
import dev.smartdialer.storage.db.RecordingWriter
import dev.smartdialer.storage.db.UnavailableConsentReadings
import dev.smartdialer.storage.db.UnavailableReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What opening the user's saved data gave. */
internal class RealBundle(
    /** The real repositories. Where saved data cannot be used, they are plainly empty. */
    val repositories: Repositories,
    /** The saved facts behind the recording and blocking rules. */
    val consent: ConsentReadings,
    /** Why saved data cannot be used, or null when it can. */
    val unavailable: UnavailableReason? = null,
    /** Export and import, or null while there is nothing that could be exported. */
    val transfer: DataTransfer? = null,
    /** Saves recordings, or null while the saved data cannot be used. */
    val writer: RecordingWriter? = null,
    /** Saves voice messages, or null while the saved data cannot be used. */
    val messageWriter: MessageWriter? = null,
    /** The place tags of the call history, or null while the saved data cannot be used. */
    val callPlaces: CallPlaceStore? = null,
    /** The words written down for voicemail, or null while the saved data cannot be used. */
    val voicemailTexts: VoicemailTextStore? = null,
    /** Looks up or saves the private tag for a photo this install writes in Contacts. */
    val contactPictureOwner: (suspend (Long, Boolean) -> String?)? = null,
    val contactPictureJournal: ContactPictureJournal? = null,
)

/** The bundle for saved data that cannot be used: contacts and call history still work. */
internal fun unavailableBundle(
    reason: UnavailableReason,
    contacts: ContactRepository,
    callLog: CallLogRepository,
): RealBundle = RealBundle(realRepositories(contacts, callLog), UnavailableConsentReadings, reason)

/**
 * The user's real data, opened once in the process, off the main thread, when first needed.
 *
 * [repositories] exists at once, so that a page or a ringing call can be given it without waiting:
 * its reads and writes wait for the database, and its settings show the cautious values of
 * [unavailableSettings] until the saved ones are in.
 */
internal class RealData(
    private val scope: CoroutineScope,
    private val contacts: ContactRepository,
    private val callLog: CallLogRepository,
    /** Opens the database. Called at most once, in [scope]. */
    private val open: suspend () -> RealBundle,
) {
    private val opened = MutableStateFlow<RealBundle?>(null)
    private val opening = scope.async(start = CoroutineStart.LAZY) { openSafely() }
    private val deferred = DeferredRepositories(contacts, callLog, scope) { await().repositories }

    /** Null until the database has been opened, or has refused to. Collecting does not open it. */
    val state: StateFlow<RealBundle?> = opened.asStateFlow()

    /** The one real bundle for pages and services. */
    val repositories: Repositories get() = deferred.repositories

    /** Starts opening, without waiting for it. */
    fun start() {
        opening.start()
    }

    /** What opening gave. It never fails. */
    suspend fun await(): RealBundle = opening.await()

    // Whatever goes wrong, the phone's own contacts, call history and calls keep working.
    private suspend fun openSafely(): RealBundle {
        val bundle = try {
            open()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            unavailableBundle(UnavailableReason.DatabaseUnreadable, contacts, callLog)
        }
        // Before anyone is told, so that whoever waited reads the saved settings at once.
        deferred.attach(bundle.repositories.settings)
        opened.value = bundle
        return bundle
    }
}
