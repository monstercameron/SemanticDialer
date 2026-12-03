package dev.smartdialer.feature.records.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.domain.voicemail.VoicemailChange
import dev.smartdialer.domain.voicemail.VoicemailRepository
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.domain.voicemail.voicemailRow
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.Retry
import dev.smartdialer.feature.records.common.attempt
import dev.smartdialer.feature.records.common.named
import dev.smartdialer.feature.records.common.notice
import dev.smartdialer.model.MessageId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class MessagesState(
    val choice: MessageChoice = MessageChoice.All,
    val load: Load<List<MessageItem>> = Load.Loading,
    /** There may be more messages than are listed. */
    val hasMore: Boolean = false,
    /** Whether taking messages works. */
    val capability: CapabilityState = CapabilityState.Available,
)

/** How many messages are read at first, and how many more each time. */
internal const val MESSAGE_PAGE = 100

internal class MessagesViewModel(
    private val messages: MessageRepository,
    private val contacts: ContactRepository,
    private val telecom: TelecomGateway,
    private val deletions: MessageDeletions,
    capability: Flow<CapabilityState>,
    private val origin: DataOrigin,
    private val voicemail: VoicemailRepository? = null,
) : ViewModel() {
    private data class Asked(val choice: MessageChoice = MessageChoice.All, val limit: Int = MESSAGE_PAGE)

    private val asked = MutableStateFlow(Asked())
    private val retry = Retry()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val read = asked.flatMapLatest { wanted ->
        retry.load {
            messages.messages(MessageFilter(wanted.choice.origins), wanted.limit)
                .named(contacts, { it.party }, ::MessageItem)
        }.map { wanted to it }
    }

    val state: StateFlow<MessagesState> =
        combine(read, deletions.state, capability) { (wanted, load), gone, state ->
            val shown = when (load) {
                is Load.Ready -> Load.Ready(load.value.filterNot { it.message.id in gone.hidden })
                else -> load
            }
            val full = load is Load.Ready && load.value.size >= wanted.limit
            MessagesState(wanted.choice, shown, full, state)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), MessagesState())

    private val said = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = said.asStateFlow()

    private val deletingState = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = deletingState.asStateFlow()

    /** Deletes multiple selected messages/voicemails in one batch. */
    fun deleteSelected(ids: Set<MessageId>) {
        if (ids.isEmpty() || deletingState.value) return
        deletingState.value = true
        said.value = null
        viewModelScope.launch {
            var voicemailFailed = false
            var localFailed = false
            try {
                for (id in ids) {
                    val source = voicemail
                    if (source != null && id.voicemailRow != null) {
                        var change: VoicemailChange? = null
                        val ok = attempt { change = source.tryDelete(id) }
                        if (!ok || change is VoicemailChange.Unavailable || change == null) {
                            voicemailFailed = true
                        }
                    } else {
                        if (!attempt { messages.delete(id) }) {
                            localFailed = true
                        }
                    }
                }
                if (voicemailFailed) {
                    said.value = Notice.VoicemailNotDeleted
                } else if (localFailed) {
                    said.value = Notice.SaveFailed
                }
            } finally {
                deletingState.value = false
            }
        }
    }

    /** What can be said about the phone's voicemail, or null when nothing is known of it. */
    val voicemailState: StateFlow<VoicemailState?> = states()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_AFTER_MILLIS), null)

    private fun states(): Flow<VoicemailState?> {
        val source = voicemail ?: return flowOf(null)
        return source.inbox(limit = 0)
            .map<_, VoicemailState?> { it.state }
            .catch { emit(null) }
    }

    /** The page is in front again: what Android allows may have changed, and new voicemail may wait. */
    fun shown() {
        val source = voicemail ?: return
        viewModelScope.launch {
            attempt {
                source.refresh()
                source.requestSync()
            }
        }
    }

    fun choose(choice: MessageChoice) = asked.update { Asked(choice) }

    fun showMore() = asked.update { it.copy(limit = it.limit + MESSAGE_PAGE) }

    fun retry() = retry.again()

    fun callVoicemail() {
        if (origin == DataOrigin.Sample) {
            said.value = Notice.VoicemailPreview
            return
        }
        viewModelScope.launch { said.value = telecom.callVoicemail().notice() }
    }

    fun hidden() {
        said.value = null
    }
}

/** A page's data stays read this long after the page goes, so that a rotation reads nothing again. */
internal const val STOP_AFTER_MILLIS = 5_000L
