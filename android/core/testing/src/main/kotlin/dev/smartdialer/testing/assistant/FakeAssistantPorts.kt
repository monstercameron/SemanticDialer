// Fakes for what the assistant asks of the app.

package dev.smartdialer.testing.assistant

import dev.smartdialer.domain.assistant.AssistantAbilities
import dev.smartdialer.domain.assistant.AssistantArchive
import dev.smartdialer.domain.assistant.AssistantHistory
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.AssistantReport
import dev.smartdialer.domain.assistant.CallOwnership
import dev.smartdialer.domain.assistant.GreetingRecordings
import dev.smartdialer.domain.assistant.HeardContents
import dev.smartdialer.domain.assistant.HeardEntry
import dev.smartdialer.domain.assistant.HeardHeader
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.assistant.SpamReports
import dev.smartdialer.domain.assistant.TypingAbility
import dev.smartdialer.domain.assistant.UserAlert
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Party
import dev.smartdialer.testing.recording.silence
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import java.time.Duration

/** Keeps at once that a call is the assistant's, unless told otherwise. */
class FakeCallOwnership : CallOwnership {
    /** What keeping a call does. */
    var keeping: suspend (CallId) -> Boolean = { true }

    /** Every call asked for, oldest first. */
    val asked = mutableListOf<CallId>()

    override suspend fun keep(call: CallId): Boolean {
        asked += call
        return keeping(call)
    }
}

/** Remembers whether the user is being rung. */
class FakeUserAlert : UserAlert {
    /** The reason for ringing now, or null. */
    var ringing: RingReason? = null
        private set

    /** Every reason rung for, oldest first. */
    val reasons = mutableListOf<RingReason>()
    var stops = 0
        private set

    var throws = false

    /** Runs after each time it starts ringing. */
    var onUse: () -> Unit = {}

    override fun ring(call: CallId, reason: RingReason) {
        if (throws) error("Ringing failed.")
        ringing = reason
        reasons += reason
        onUse()
    }

    override fun stop(call: CallId) {
        ringing = null
        stops++
    }
}

/** Saved messages kept in memory. */
class FakeAssistantArchive : AssistantArchive {
    class Entry(val header: HeardHeader, val consent: ConsentRecord) : HeardEntry {
        /** The sound saved so far. */
        var audio: Duration = Duration.ZERO
        var keeping = false
        var audioDone = false
        var contents: HeardContents? = null
        var discarded = false
        var settled = 0

        internal var failsAudio = false

        val kept: Boolean get() = contents != null

        override suspend fun keepAudio(audio: Flow<CallAudioChunk>) {
            check(!keeping) { "Audio is kept once." }
            keeping = true
            audio.collect {
                if (failsAudio) error("The disk is full.")
                this.audio = this.audio.plus(it.duration)
            }
            audioDone = true
        }

        override suspend fun finish(contents: HeardContents) {
            this.contents = contents
            settled++
        }

        override suspend fun discard() {
            discarded = true
            settled++
        }
    }

    val entries = mutableListOf<Entry>()

    /** The entries that were kept as messages. */
    val kept: List<Entry> get() = entries.filter { it.kept }

    var failsOpen = false
    var hangsOpen = false
    var failsAudio = false

    /** Runs as each entry is made. */
    var onUse: () -> Unit = {}

    override suspend fun open(grant: RecordingGrant, header: HeardHeader): HeardEntry {
        if (!grant.isActive || grant.call != header.call) throw NoConsentException("No permission.")
        if (hangsOpen) awaitCancellation()
        if (failsOpen) error("The database is gone.")
        return Entry(header, grant.consent).also {
            it.failsAudio = failsAudio
            entries += it
            onUse()
        }
    }
}

class FakeAssistantHistory : AssistantHistory {
    val reports = mutableListOf<AssistantReport>()

    override suspend fun record(report: AssistantReport) {
        reports += report
    }
}

class FakeSpamReports : SpamReports {
    val reported = mutableListOf<Pair<CallId, Party>>()

    override suspend fun report(call: CallId, party: Party) {
        reported += call to party
    }
}

/** Says everything works unless [blocker] is set. */
class FakeAssistantAbilities :
    AssistantAbilities,
    TypingAbility {
    var blocker: PauseReason? = null
    var throws = false

    override fun blocker(call: CallId, mode: AssistantMode): PauseReason? = blocker(call)

    override fun blocker(call: CallId): PauseReason? {
        if (throws) error("Cannot tell.")
        return blocker
    }
}

/** Recorded greetings: each file in [lengths] plays that long. Others cannot be read. */
class FakeGreetingRecordings : GreetingRecordings {
    val lengths = mutableMapOf<FileRef, Duration>()

    /** Every file asked for. */
    val read = mutableListOf<FileRef>()

    /** Files that fail after their sound. */
    val breaking = mutableSetOf<FileRef>()

    override fun read(file: FileRef): Flow<CallAudioChunk> = flow {
        read += file
        val length = lengths[file] ?: error("No such recording.")
        var left = length
        val second = Duration.ofSeconds(1)
        while (left > Duration.ZERO) {
            val next = minOf(left, second)
            emit(silence(next))
            left = left.minus(next)
        }
        if (file in breaking) error("The file is damaged.")
    }
}
