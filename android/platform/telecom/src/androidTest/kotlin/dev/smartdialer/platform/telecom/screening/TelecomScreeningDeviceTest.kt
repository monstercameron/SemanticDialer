package dev.smartdialer.platform.telecom.screening

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserManager
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import dev.smartdialer.domain.rules.RuleReason
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

private const val ARGUMENT = "telecomPath"
private const val ROLE = "android.app.role.CALL_SCREENING"
private const val ACCOUNT = "screening-test"
private const val EXTRA_NUMBER = "test.number"
private const val EXTRA_VERIFICATION = "test.verification"
private const val WAIT_SECONDS = 10L

/** One invented incoming call. [ended] opens when Android turns it down. */
internal class TestConnection : Connection() {
    val ended = CountDownLatch(1)

    override fun onReject() = end(DisconnectCause.REJECTED)

    override fun onReject(replyMessage: String?) = end(DisconnectCause.REJECTED)

    override fun onReject(rejectReason: Int) = end(DisconnectCause.REJECTED)

    override fun onDisconnect() = end(DisconnectCause.LOCAL)

    override fun onAbort() = end(DisconnectCause.CANCELED)

    fun end(cause: Int) {
        if (ended.count == 0L) return
        setDisconnected(DisconnectCause(cause))
        destroy()
        ended.countDown()
    }
}

/** Stands in for the phone network. Only Android can bind it. */
class TestConnectionService : ConnectionService() {
    override fun onCreateIncomingConnection(account: PhoneAccountHandle?, request: ConnectionRequest): Connection {
        val connection = TestConnection()
        // Some Android versions hand over the incoming call's extras still nested in their own bundle.
        val details = request.extras.getBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS) ?: request.extras
        val number = details.getString(EXTRA_NUMBER)
        connection.setAddress(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null), TelecomManager.PRESENTATION_ALLOWED)
        connection.setCallerNumberVerificationStatus(details.getInt(EXTRA_VERIFICATION))
        connection.setRinging()
        made.add(connection)
        return connection
    }

    internal companion object {
        val made = LinkedBlockingQueue<TestConnection>()
    }
}

/**
 * The whole path through Android: an incoming call reaches Telecom, Telecom asks the real screening
 * service, and the call is turned down or left ringing.
 *
 * It changes the phone while it runs: the test APK takes the call screening role and adds a calling
 * account, and a made-up call may ring. All is put back afterwards. So it runs only when asked:
 * `-e telecomPath true`, on an emulator or a spare phone. No network call is made.
 */
@RunWith(AndroidJUnit4::class)
class TelecomScreeningDeviceTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
    )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val data get() = (context.applicationContext as TestCallApplication).data
    private val telecom get() = checkNotNull(context.getSystemService(TelecomManager::class.java))
    private val component get() = ComponentName(context, TestConnectionService::class.java)
    private val account get() = PhoneAccountHandle(component, ACCOUNT)

    private var previousHolders = emptyList<String>()
    private var changed = false

    @Before
    fun becomeTheScreeningApp() {
        val asked = InstrumentationRegistry.getArguments().getString(ARGUMENT) == "true"
        assumeTrue("Run with -e $ARGUMENT true to change the phone's roles for this test.", asked)
        assumeTrue(context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELECOM))
        context.getSharedPreferences("platform_telecom", Context.MODE_PRIVATE).edit().clear().commit()
        data.reset()
        TestConnectionService.made.clear()
        previousHolders = shell("cmd role get-role-holders $ROLE").split(';', '\n', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        changed = true
        shell("cmd role add-role-holder $ROLE ${context.packageName}")
        telecom.registerPhoneAccount(
            PhoneAccount.builder(account, "Screening test")
                .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
                .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_TEL))
                .build(),
        )
        val users = checkNotNull(context.getSystemService(UserManager::class.java))
        val user = users.getSerialNumberForUser(Process.myUserHandle())
        shell("telecom set-phone-account-enabled ${component.flattenToString()} $ACCOUNT $user")
    }

    @After
    fun putThePhoneBack() {
        if (!changed) return
        generateSequence { TestConnectionService.made.poll() }.forEach { it.end(DisconnectCause.LOCAL) }
        telecom.unregisterPhoneAccount(account)
        shell("cmd role remove-role-holder $ROLE ${context.packageName}")
        previousHolders.filter { it != context.packageName }
            .forEach { shell("cmd role add-role-holder $ROLE $it") }
    }

    private fun shell(command: String): String {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
    }

    private fun ring(number: String, verification: Int): TestConnection {
        val details = Bundle().apply {
            putString(EXTRA_NUMBER, number)
            putInt(EXTRA_VERIFICATION, verification)
        }
        val extras = Bundle().apply {
            putParcelable(
                TelecomManager.EXTRA_INCOMING_CALL_ADDRESS,
                Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null),
            )
            putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, details)
        }
        telecom.addNewIncomingCall(account, extras)
        return checkNotNull(TestConnectionService.made.poll(WAIT_SECONDS, TimeUnit.SECONDS)) {
            "Android did not make the call."
        }
    }

    private fun record() = checkNotNull(data.kept.poll(WAIT_SECONDS, TimeUnit.SECONDS)) {
        "The screening service did not decide."
    }

    @Test
    fun androidTurnsDownACallThatASavedRuleBlocks() {
        val rule = CallRule(RuleId("pattern"), RuleMatch.Pattern("+1 202 555 01??"), RuleAction.Block)
        data.config = BlockingConfig(rules = listOf(rule))

        val call = ring("+12025550151", Connection.VERIFICATION_STATUS_FAILED)

        val record = record()
        assertEquals(ScreeningSource.Screening, record.source)
        assertEquals(RuleReason.Rule(rule.id), record.reason)
        assertEquals(CallerVerification.Failed, record.verification)
        assertTrue(call.ended.await(WAIT_SECONDS, TimeUnit.SECONDS))
    }

    @Test
    fun androidTurnsDownACallFromTheImportedSpamList() {
        data.import(NumberListKind.Spam, "spam.csv", "+12025550152\n")

        val call = ring("+12025550152", Connection.VERIFICATION_STATUS_NOT_VERIFIED)

        assertEquals(RuleReason.LikelySpam, record().reason)
        assertTrue(call.ended.await(WAIT_SECONDS, TimeUnit.SECONDS))
    }

    @Test
    fun aRegisteredNumberKeepsRinging() {
        data.import(NumberListKind.DoNotCall, "registry.csv", "+12025550153\n")

        val call = ring("+12025550153", Connection.VERIFICATION_STATUS_PASSED)

        val record = record()
        assertEquals(CallTreatment.Ring, record.treatment)
        assertEquals(CallerVerification.Passed, record.verification)
        assertFalse(call.ended.await(3, TimeUnit.SECONDS))
    }
}
