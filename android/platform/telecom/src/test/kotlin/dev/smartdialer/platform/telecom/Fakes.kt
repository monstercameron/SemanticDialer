package dev.smartdialer.platform.telecom

import dev.smartdialer.domain.lists.CallerLists
import dev.smartdialer.domain.lists.ImportedListId
import dev.smartdialer.domain.lists.ListMatch
import dev.smartdialer.domain.lists.ListedCaller
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.platform.telecom.screening.CallScreener
import dev.smartdialer.platform.telecom.screening.DeadlineScreening
import dev.smartdialer.platform.telecom.screening.EmergencyDecisions
import dev.smartdialer.platform.telecom.screening.EmergencyGuard
import dev.smartdialer.platform.telecom.screening.ScreenedCall
import dev.smartdialer.platform.telecom.screening.ScreenedDirection
import dev.smartdialer.platform.telecom.screening.ScreeningJournal
import dev.smartdialer.platform.telecom.screening.ScreeningRecord
import dev.smartdialer.testing.platform.TestTimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import java.time.Duration
import java.time.Instant

internal val CALLER = PhoneNumber("+14155550112")

/** Not a real emergency number: the fake phone says it is one. */
internal val EMERGENCY = PhoneNumber("5550199")

internal class FakeStore : KeyValueStore {
    val values = mutableMapOf<String, String>()
    var broken = false

    override fun read(key: String): String? {
        check(!broken) { "broken store" }
        return values[key]
    }

    override fun write(key: String, value: String) {
        check(!broken) { "broken store" }
        values[key] = value
    }
}

internal class FakeData : CallData {
    var config: suspend () -> BlockingConfig = { BlockingConfig() }
    var screening: suspend () -> ScreeningSettings = { ScreeningSettings() }
    var gestures: suspend () -> GestureSettings = { GestureSettings() }
    var lists: suspend (PhoneNumber) -> ListedCaller = { ListedCaller.Nothing }
    val kept = mutableListOf<Pair<ScreeningRecord, Party>>()

    override suspend fun blockingConfig() = config()

    override suspend fun screeningSettings() = screening()

    override val callerLists = object : CallerLists {
        override suspend fun identify(number: PhoneNumber, contact: ContactStatus, home: DiallingPlan?) = lists(number)
    }

    override fun homePlan() = DiallingPlan.NorthAmerica

    override suspend fun gestureSettings() = gestures()

    override suspend fun screened(record: ScreeningRecord, party: Party) {
        kept += record to party
    }
}

internal fun spam(name: String = "list.csv") = ListedCaller(
    spam = ListMatch(ImportedListId(1), name, Instant.EPOCH, label = null, byPrefix = false),
)

internal fun registered(name: String) = ListedCaller(
    doNotCall = ListMatch(ImportedListId(2), name, Instant.EPOCH, label = null, byPrefix = false),
)

/** Runs scheduled tasks on virtual time. */
internal class VirtualScheduler(private val scope: CoroutineScope) : Scheduler {
    var waiting = 0
        private set

    override fun schedule(delay: Duration, task: () -> Unit): Cancellable {
        waiting++
        var done = false

        fun finish() {
            if (done) return
            done = true
            waiting--
        }
        val job = scope.launch {
            delay(delay.toMillis())
            finish()
            task()
        }
        return Cancellable {
            finish()
            job.cancel()
        }
    }
}

/** A phone made of fakes, running on the test's virtual time. */
internal class Phone(test: TestScope) {
    val time = TestTimeSource(test.testScheduler)
    val store = FakeStore()
    val data = FakeData()
    var contacts = mutableSetOf<PhoneNumber>()
    var contactStatus: ((PhoneNumber) -> ContactStatus)? = null
    var emergencyNumbers: (PhoneNumber) -> Boolean = { it == EMERGENCY }
    var historyCoversEmergencyCalls = true
    var history: suspend (Instant) -> List<CallEntry> = { emptyList() }
    val asked = mutableListOf<Instant>()

    /** Like the module's scope, it ends with the test. */
    val background = CoroutineScope(test.backgroundScope.coroutineContext + SupervisorJob())

    val emergency = EmergencyGuard(store, { emergencyNumbers(it) }, time)
    val journal = ScreeningJournal(store, time)
    val decisions = EmergencyDecisions(emergency, { history(it) }, time, background, { historyCoversEmergencyCalls })
    val screener = CallScreener(
        data = data,
        contacts = { number ->
            contactStatus?.invoke(number)
                ?: if (number in contacts) ContactStatus.Contact else ContactStatus.NotContact
        },
        emergency = emergency,
        decisions = decisions,
        recentCalls = { since ->
            asked += since
            history(since)
        },
        time = time,
        scope = background,
    )

    fun deadline(scope: CoroutineScope = background) = DeadlineScreening(
        decide = screener::screen,
        journal = journal,
        time = time,
        scope = scope,
        timer = VirtualScheduler(background),
        decided = data::screened,
    )

    fun incoming(
        number: PhoneNumber? = CALLER,
        hidden: Boolean = false,
        verification: CallerVerification = CallerVerification.NotChecked,
        direction: ScreenedDirection = ScreenedDirection.Incoming,
        createdAt: Instant = time.now(),
    ) = ScreenedCall(number, hidden, direction, verification, createdAt)

    fun dialed(number: PhoneNumber, ago: Duration) = CallEntry(
        id = CallId("log:1"),
        party = Party.Known(number),
        kind = CallKind.Outgoing,
        startedAt = time.now() - ago,
    )
}
