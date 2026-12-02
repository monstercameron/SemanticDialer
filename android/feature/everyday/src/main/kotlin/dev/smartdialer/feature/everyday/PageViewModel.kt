package dev.smartdialer.feature.everyday

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.ui.nav.Destination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Something another app is asked to do for a page. */
internal sealed interface ExternalRequest {
    data class NewContact(val number: PhoneNumber? = null) : ExternalRequest

    data class EditContact(val person: PersonId) : ExternalRequest

    /** [number] added to a contact the user picks, or to a new one. */
    data class AddToContact(val number: PhoneNumber) : ExternalRequest

    /** A text to [number], written and sent in the messaging app. */
    data class SendText(val number: PhoneNumber) : ExternalRequest

    /** An email to compose in the user's mail app. */
    data class SendEmail(val address: String) : ExternalRequest

    /** The vCard file the user picked, for the contacts app to import. */
    data class ImportContacts(val document: String) : ExternalRequest
}

/** Something that happens once and that the screen carries out. It holds no resolved text. */
internal sealed interface PageEvent {
    /** A short message; [detail] fills its `%1$s`. */
    data class Say(@param:StringRes val message: Int, val detail: String? = null) : PageEvent

    /** Shows the call screen of a sample preview. */
    data class ShowCall(val person: PersonId, val call: CallId?) : PageEvent

    data class Open(val destination: Destination) : PageEvent

    /** Changes what the page in front is about, as after its contact was given a new id. */
    data class Replace(val destination: Destination) : PageEvent

    data class External(val request: ExternalRequest) : PageEvent
}

/** What the ViewModels of these pages share: one-time events and writes that can fail. */
internal abstract class PageViewModel : ViewModel() {
    private val channel = Channel<PageEvent>(Channel.BUFFERED)

    val events: Flow<PageEvent> = channel.receiveAsFlow()

    protected fun emit(event: PageEvent) {
        channel.trySend(event)
    }

    /** The state of a page, read only while the page is watched. */
    protected fun <T> Flow<T>.asState(initial: T): StateFlow<T> =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(KEPT_MILLIS), initial)

    /**
     * Runs a change to saved data. Data the app cannot keep yet is "Not enabled yet"; any other
     * failure says [failure].
     */
    protected fun save(@StringRes failure: Int = R.string.everyday_save_failed, change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                change()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missing: UnsupportedOperationException) {
                emit(PageEvent.Say(R.string.everyday_not_enabled))
            } catch (failed: Exception) {
                emit(PageEvent.Say(failure))
            }
        }
    }

    private companion object {
        /** Long enough to survive turning or folding the phone without reading again. */
        const val KEPT_MILLIS = 5_000L
    }
}
