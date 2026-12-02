package dev.smartdialer.platform.telecom.screening

import android.Manifest
import android.content.ComponentName
import android.content.ContentProviderOperation
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.telecom.Call
import android.telecom.CallScreeningService.CallResponse
import android.telecom.Connection
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.platform.telecom.CallModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

// Numbers from the range kept for fiction. Nothing is dialed.
private const val PATTERNED = "+12025550143"
private const val SPAM = "+12025550144"
private const val REGISTERED = "+12025550145"
private const val SPAM_AND_REGISTERED = "+12025550146"

private const val WAIT_SECONDS = 10L

/** An app that was refused some permissions. Revoking one for real would end the test process. */
private class Refused(base: Context, private val refused: Set<String>) : ContextWrapper(base) {
    override fun getApplicationContext(): Context = this

    override fun checkSelfPermission(permission: String): Int = if (permission in refused) {
        PackageManager.PERMISSION_DENIED
    } else {
        super.checkSelfPermission(permission)
    }
}

/**
 * The decisions of the installed screening path on a phone: the module as the app makes it, with
 * Android's own contacts, call history and emergency check, from Android's description of a call to
 * the answer Android is given. Android's own call object cannot be made by an app, so each call
 * enters just after it is read; [TelecomScreeningDeviceTest] covers that step.
 *
 * One temporary contact is added and removed again. Nothing is dialed and no emergency number is
 * used.
 */
@RunWith(AndroidJUnit4::class)
class ScreeningPathDeviceTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
    )

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val data = TestCallData()
    private val added = mutableListOf<Uri>()
    private var calls = 0L

    @Before
    @After
    fun forgetEarlierCalls() {
        context.getSharedPreferences("platform_telecom", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun removeContacts() {
        added.forEach { uri ->
            val forGood = uri.buildUpon()
                .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
                .build()
            context.contentResolver.delete(forGood, null, null)
        }
    }

    @Before
    fun saveChoices() {
        val pattern = RuleMatch.Pattern("+1 202 555 014[36]")
        data.config = BlockingConfig(
            rules = listOf(CallRule(RuleId("pattern"), pattern, RuleAction.Block)),
            blockHidden = true,
        )
        data.import(NumberListKind.Spam, "spam.csv", "$SPAM\n$SPAM_AND_REGISTERED\n")
        data.import(NumberListKind.DoNotCall, "registry.csv", "$REGISTERED\n$SPAM_AND_REGISTERED\n")
    }

    private fun module(refused: Set<String> = emptySet()) =
        CallModule(if (refused.isEmpty()) context else Refused(context, refused), data) { true }

    /** A call as Android describes one, read by the service's own reader. */
    private fun call(
        number: String?,
        presentation: Int = TelecomManager.PRESENTATION_ALLOWED,
        verification: Int = Connection.VERIFICATION_STATUS_NOT_VERIFIED,
        emergencyCallback: Boolean = false,
    ): ScreenedCall {
        val now = Instant.now()
        return screenedCall(
            scheme = number?.let { PhoneAccount.SCHEME_TEL },
            address = number,
            presentation = presentation,
            direction = Call.Details.DIRECTION_INCOMING,
            verification = verification,
            // Each call has a time of its own, which is how its record is found.
            createdAt = now.toEpochMilli() + calls++,
            emergency = emergencyCallback,
            lastEmergencyCallbackAt = null,
            now = now,
        )
    }

    @Test
    fun aLaterTelecomAccountClearsOnlyTheCompatibleSim() = runBlocking {
        val component = ComponentName(context.packageName, "TestPhoneAccount")
        val compatible = PhoneAccountHandle(component, "compatible")
        val incompatible = PhoneAccountHandle(component, "incompatible")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val time = SystemTimeSource(SystemClock::elapsedRealtimeNanos)
        val guard = EmergencyGuard(PreferencesStore(context, "platform_telecom"), { false }, time)
        val decisions = EmergencyDecisions(guard, { emptyList() }, time, scope, { it == compatible })
        val first = call(PATTERNED)
        val second = call(SPAM)
        try {
            val pending = decisions.of(first)
            assertEquals(EmergencyFinding.AccountUnknown, pending.finding())
            assertSame(pending, decisions.of(first.copy(account = compatible)))
            assertEquals(EmergencyFinding.RuledOut, pending.finding())
            assertEquals(EmergencyFinding.Unknown, decisions.of(second.copy(account = incompatible)).finding())
        } finally {
            scope.cancel()
        }
    }

    /** What the screening service answers Android about [call]. */
    private fun answer(call: ScreenedCall, module: CallModule = module()): CallResponse {
        val answers = LinkedBlockingQueue<CallResponse>()
        answerScreening(module = { module }, read = { call }, respond = { answers.add(it) })
        return checkNotNull(answers.poll(WAIT_SECONDS, TimeUnit.SECONDS)) { "No answer was given." }
    }

    /** The decision made while a call rings, as for hidden callers, which Android never screens. */
    private fun ringing(call: ScreenedCall, module: CallModule = module()): ScreeningVerdict {
        val verdicts = LinkedBlockingQueue<ScreeningVerdict>()
        module.screening.start(call, ScreeningSource.InCall) { verdicts.add(it) }
        return checkNotNull(verdicts.poll(WAIT_SECONDS, TimeUnit.SECONDS)) { "No decision was made." }
    }

    private fun record(): ScreeningRecord =
        checkNotNull(data.kept.poll(WAIT_SECONDS, TimeUnit.SECONDS)) { "The app was not told." }

    private fun assertBlocked(response: CallResponse) {
        assertTrue(response.disallowCall)
        assertTrue(response.rejectCall)
        assertTrue(response.skipNotification)
    }

    private fun assertRings(response: CallResponse) {
        assertFalse(response.disallowCall)
        assertFalse(response.rejectCall)
        assertFalse(response.silenceCall)
        assertFalse(response.skipNotification)
    }

    @Test
    fun aShownNumberThatFitsAPatternRuleIsRejected() {
        assertBlocked(answer(call(PATTERNED)))

        val record = record()
        assertEquals(CallTreatment.Block, record.treatment)
        assertEquals(RuleReason.Rule(RuleId("pattern")), record.reason)
        assertEquals(ScreeningOutcome.Decided, record.outcome)
    }

    @Test
    fun aNumberOnTheImportedSpamListIsRejected() {
        assertBlocked(answer(call(SPAM)))

        assertEquals(RuleReason.LikelySpam, record().reason)
    }

    @Test
    fun aNumberOnlyOnTheRegistryRingsAndSaysWhereItIsListed() {
        assertRings(answer(call(REGISTERED)))
        assertFalse(record().likelySpam)

        val verdict = ringing(call(REGISTERED))
        assertEquals(CallTreatment.Ring, verdict.treatment)
        assertEquals("registry.csv", verdict.signals.doNotCall?.sourceName)
        assertNull(verdict.signals.spamSource)
    }

    @Test
    fun aWithheldNumberFollowsTheHiddenCallerChoiceOnly() {
        val withheld = listOf(
            TelecomManager.PRESENTATION_RESTRICTED,
            TelecomManager.PRESENTATION_UNKNOWN,
            TelecomManager.PRESENTATION_PAYPHONE,
        )
        withheld.forEach { presentation ->
            // Even when Android passes a number along, a withheld one is not looked at.
            val verdict = ringing(call(SPAM, presentation))
            assertEquals(CallTreatment.Block, verdict.treatment)
            assertEquals(RuleReason.HiddenNumber, verdict.reason)
        }

        data.config = data.config.copy(blockHidden = false)
        val allowed = ringing(call(null, TelecomManager.PRESENTATION_RESTRICTED))
        assertEquals(CallTreatment.Ring, allowed.treatment)
        assertNull(allowed.signals.doNotCall)
        assertRings(answer(call(null, TelecomManager.PRESENTATION_RESTRICTED)))
    }

    @Test
    fun aContactRingsWhateverTheRulesAndListsSay() {
        assertBlocked(answer(call(SPAM_AND_REGISTERED)))
        record()

        addContact(SPAM_AND_REGISTERED)
        assertRings(answer(call(SPAM_AND_REGISTERED)))
        assertEquals(RuleReason.Contact, record().reason)

        val verdict = ringing(call(SPAM_AND_REGISTERED))
        assertFalse(verdict.signals.likelySpam)
        assertNull(verdict.signals.doNotCall)
    }

    @Test
    fun withoutTheContactsPermissionAShownNumberRings() {
        val module = module(setOf(Manifest.permission.READ_CONTACTS))

        assertRings(answer(call(PATTERNED), module))
        assertEquals(RuleReason.ContactsUnavailable, record().reason)
        assertRings(answer(call(SPAM), module))
        assertEquals(RuleReason.ContactsUnavailable, record().reason)
        // A withheld number cannot be a contact, so the user's choice still applies.
        val hidden = ringing(call(null, TelecomManager.PRESENTATION_RESTRICTED), module)
        assertEquals(CallTreatment.Block, hidden.treatment)
    }

    @Test
    fun withoutTheCallHistoryPermissionEveryCallRings() {
        // A call back after an emergency call could not be told apart.
        val module = module(setOf(Manifest.permission.READ_CALL_LOG))

        assertRings(answer(call(PATTERNED), module))
        assertEquals(ScreeningOutcome.Failed, record().outcome)
        val hidden = ringing(call(null, TelecomManager.PRESENTATION_RESTRICTED), module)
        assertEquals(CallTreatment.Ring, hidden.treatment)
        assertEquals(ScreeningOutcome.Failed, hidden.outcome)
    }

    @Test
    fun anEmergencyCallbackRingsAndSoDoesTheNextCall() {
        val module = module()

        assertRings(answer(call(PATTERNED, emergencyCallback = true), module))
        assertEquals(RuleReason.EmergencyCallback, record().reason)
        assertRings(answer(call(SPAM), module))
        assertEquals(RuleReason.EmergencyCallback, record().reason)
    }

    @Test
    fun theCarriersVerificationIsShownAndKeptWithoutChangingTheDecision() {
        val statuses = mapOf(
            Connection.VERIFICATION_STATUS_PASSED to CallerVerification.Passed,
            Connection.VERIFICATION_STATUS_FAILED to CallerVerification.Failed,
            Connection.VERIFICATION_STATUS_NOT_VERIFIED to CallerVerification.NotChecked,
        )
        statuses.forEach { (status, shown) ->
            assertRings(answer(call(REGISTERED, verification = status)))
            assertEquals(shown, record().verification)
            assertEquals(shown, ringing(call(REGISTERED, verification = status)).signals.verification)
            record()
            assertBlocked(answer(call(PATTERNED, verification = status)))
            assertEquals(shown, record().verification)
        }
    }

    private fun addContact(number: String) {
        val raw = ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
            .withValue(RawContacts.ACCOUNT_TYPE, null)
            .withValue(RawContacts.ACCOUNT_NAME, null)
            .build()
        val phone = ContentProviderOperation.newInsert(Data.CONTENT_URI)
            .withValueBackReference(Data.RAW_CONTACT_ID, 0)
            .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
            .withValue(Phone.NUMBER, number)
            .build()
        val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, arrayListOf(raw, phone))
        val uri = results.first().uri
        assertNotNull(uri)
        added.add(checkNotNull(uri))
        // The phone's contact index may take a moment.
        val check = AndroidContactCheck(context, Dispatchers.IO)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (runBlocking { check.check(PhoneNumber(number)) } != ContactStatus.Contact) {
            check(System.nanoTime() < deadline) { "The temporary contact was not found." }
            Thread.onSpinWait()
        }
    }
}
