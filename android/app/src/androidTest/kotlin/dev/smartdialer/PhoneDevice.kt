// What the installed journey tests share: the phone, the app's own objects, and an invented network.

package dev.smartdialer

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.UserManager
import android.provider.CallLog.Calls
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.testing.EXTRA_TEST_NUMBER
import dev.smartdialer.testing.EXTRA_TEST_RTT
import dev.smartdialer.testing.TestCall
import dev.smartdialer.testing.TestCallService
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import java.util.UUID
import java.util.concurrent.TimeUnit

/** The numbers of these tests come from the range kept for fiction (555-0100 to 555-0199). */
internal object PhoneDevice {
    val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    /** The app under test. */
    val context: Context get() = instrumentation.targetContext

    val graph get() = context.appGraph

    /** Whether the test run was asked for [name] (`-e name true`), as the tests that change the phone are. */
    fun asked(name: String): Boolean = InstrumentationRegistry.getArguments().getString(name) == "true"

    fun shell(command: String): String {
        val output = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes().decodeToString() }
    }

    fun isDefaultDialer(): Boolean =
        context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == context.packageName

    fun roleHeld(): Boolean =
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true

    fun requireDialer(vararg permissions: String) {
        assumeTrue("Smart Dialer must hold the default phone role.", isDefaultDialer())
        permissions.forEach { permission ->
            val granted = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            assumeTrue("$permission is required.", granted)
        }
    }

    fun requireTestCalls(vararg permissions: String) {
        requireDialer(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG, *permissions)
        val telecom = checkNotNull(context.getSystemService(TelecomManager::class.java))
        assumeTrue("The phone is already in a call.", !telecom.isInCall && calls().isEmpty())
    }

    /** A string of the app's own resources, by name, whichever library it comes from. */
    fun string(name: String): String {
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        check(id != 0) { "The app has no string called $name." }
        return context.getString(id)
    }

    /** Runs [block] on the main thread and returns what it gave. */
    fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }

    /** Waits, looking every tenth of a second, until [check] is true. */
    fun waitUntil(what: String, seconds: Long = 15, check: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (System.nanoTime() < end) {
            if (runCatching(check).getOrDefault(false)) return
            Thread.sleep(POLL_MILLIS)
        }
        throw AssertionError("Gave up after $seconds seconds waiting for $what.")
    }

    /** Every call the app holds now, as its call screens see them. */
    fun calls(): List<PhoneCall> = LiveCalls.board.calls.value

    fun digits(text: String?): String = text.orEmpty().filter(Char::isDigit)

    /** The call the app holds for [number], once it holds one. */
    fun callOf(number: String): PhoneCall {
        waitUntil("the app to hold a call with $number") { calls().any { it.hasNumber(number) } }
        return calls().first { it.hasNumber(number) }
    }

    fun stateOf(number: String): CallState? = calls().firstOrNull { it.hasNumber(number) }?.state

    fun waitForState(number: String, state: CallState) =
        waitUntil("the call with $number to be $state, as the app sees it") { stateOf(number) == state }

    /** Asks the call screens' own controller for [action], as a button on the call screen does. */
    fun send(id: CallId, action: CallAction) {
        val result = onMain { LiveCalls.board.send(id, action) }
        assertEquals("The app refused $action: $result", ActionResult.Requested, result)
    }

    private const val POLL_MILLIS = 100L
}

private fun PhoneCall.hasNumber(number: String): Boolean =
    PhoneDevice.digits((party as? Party.Known)?.number?.raw) == PhoneDevice.digits(number)

/**
 * An invented phone network behind a calling account that only this test uses. Calls made or
 * received through it reach the app's real in-call service, as a carrier's would. It needs the app to
 * be the default phone app, and removes everything when closed.
 */
internal class TestNetwork(video: Boolean = false, private val rtt: Boolean = false, isolated: Boolean = false) :
    AutoCloseable {
    private val context = PhoneDevice.context
    private val telecom = checkNotNull(context.getSystemService(TelecomManager::class.java))
    private val component = ComponentName(context, TestCallService::class.java)
    private val owned = mutableListOf<PhoneAccountHandle>()
    private val cleanHistory = isolated
    val account: PhoneAccountHandle

    init {
        TestCallService.reset()
        account = register(if (isolated) "test-${UUID.randomUUID()}" else ACCOUNT, video)
    }

    fun anotherAccount(): PhoneAccountHandle = register("test-${UUID.randomUUID()}", video = false)

    private fun register(id: String, video: Boolean): PhoneAccountHandle {
        val handle = PhoneAccountHandle(component, id)
        val capabilities = PhoneAccount.CAPABILITY_CALL_PROVIDER or
            (if (video) PhoneAccount.CAPABILITY_VIDEO_CALLING else 0) or
            (if (rtt) PhoneAccount.CAPABILITY_RTT else 0)
        telecom.registerPhoneAccount(
            PhoneAccount.builder(handle, "Installed test calls")
                .setCapabilities(capabilities)
                .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_TEL))
                .build(),
        )
        owned += handle
        val users = checkNotNull(context.getSystemService(UserManager::class.java))
        val user = users.getSerialNumberForUser(Process.myUserHandle())
        PhoneDevice.shell("telecom set-phone-account-enabled ${component.flattenToString()} $id $user")
        return handle
    }

    /** [number] calls the phone, and rings. */
    fun ring(number: String): TestCall {
        if (cleanHistory) {
            assumeTrue("Telecom did not enable the fixture account.", account in telecom.callCapablePhoneAccounts)
        }
        val extras = Bundle().apply {
            putParcelable(
                TelecomManager.EXTRA_INCOMING_CALL_ADDRESS,
                Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null),
            )
            val details = Bundle().apply {
                putString(EXTRA_TEST_NUMBER, number)
                putBoolean(EXTRA_TEST_RTT, rtt)
            }
            putBundle(TelecomManager.EXTRA_INCOMING_CALL_EXTRAS, details)
        }
        telecom.addNewIncomingCall(account, extras)
        return connection(number)
    }

    /** The phone calls [number], with video if asked. The other person answers a moment later. */
    fun place(number: String, video: Boolean = false): TestCall {
        val extras = Bundle().apply {
            putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, account)
            if (video) putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL)
        }
        telecom.placeCall(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null), extras)
        return connection(number)
    }

    fun connection(number: String): TestCall {
        PhoneDevice.waitUntil("Android to make the call with $number") {
            TestCallService.made.any { PhoneDevice.digits(it.number) == PhoneDevice.digits(number) }
        }
        return TestCallService.made.first { PhoneDevice.digits(it.number) == PhoneDevice.digits(number) }
    }

    override fun close() {
        val expectedRows = if (cleanHistory) TestCallService.made.groupingBy { it.account }.eachCount() else emptyMap()
        PhoneDevice.onMain { TestCallService.reset() }
        // The app lets go of its calls and its in-call service a moment after Android ends them.
        runCatching {
            PhoneDevice.waitUntil("the app to hold no call", seconds = 10) { PhoneDevice.calls().isEmpty() }
        }
        try {
            if (cleanHistory) {
                // Telecom writes the log asynchronously when a connection ends.
                if (expectedRows.isNotEmpty()) {
                    runCatching {
                        PhoneDevice.waitUntil("Telecom to write the fixture call log", seconds = 3) {
                            owned.all { historyIds(it).size >= expectedRows.getOrDefault(it, 0) }
                        }
                    }
                }
                val resolver = context.contentResolver
                owned.flatMap(::historyIds).forEach {
                    resolver.delete(Calls.CONTENT_URI, "${Calls._ID} = ?", arrayOf(it.toString()))
                }
            }
        } finally {
            owned.forEach(telecom::unregisterPhoneAccount)
        }
    }

    private fun historyIds(handle: PhoneAccountHandle): List<Long> = context.contentResolver.query(
        Calls.CONTENT_URI,
        arrayOf(Calls._ID),
        "${Calls.PHONE_ACCOUNT_ID} = ? AND ${Calls.PHONE_ACCOUNT_COMPONENT_NAME} = ?",
        arrayOf(handle.id, component.flattenToString()),
        null,
    )?.use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }.orEmpty()

    private companion object {
        const val ACCOUNT = "installed-test"
    }
}
