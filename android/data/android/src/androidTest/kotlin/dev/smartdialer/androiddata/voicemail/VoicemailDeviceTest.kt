package dev.smartdialer.androiddata.voicemail

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.androiddata.AndroidData
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.voicemail.VoicemailBlock
import dev.smartdialer.domain.voicemail.VoicemailChange
import dev.smartdialer.domain.voicemail.VoicemailState
import dev.smartdialer.domain.voicemail.voicemailId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT = 10_000L

/**
 * What Android answers a test app that is not the default phone app. Nothing is added, changed or
 * deleted. Real voicemail can only be checked by hand, on a phone (docs/voicemail.md).
 */
@RunWith(AndroidJUnit4::class)
class VoicemailDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dispatchers = AppDispatchers(Dispatchers.Main, Dispatchers.IO, Dispatchers.Default)
    private val data = AndroidData(context, dispatchers)
    private val voicemail = AndroidVoicemailRepository.create(context, data.contacts, dispatchers)

    @After
    fun close() {
        voicemail.close()
        data.close()
    }

    private fun <T> read(block: suspend () -> T): T = runBlocking { withTimeout(TIMEOUT) { block() } }

    @Test
    fun isBlockedWithoutTheRole() = read {
        val blocked = VoicemailBlock.NotDefaultPhoneApp
        assertEquals(VoicemailState.Blocked(blocked), voicemail.inbox(limit = 5).first().state)
        assertEquals(VoicemailChange.Unavailable(blocked), voicemail.tryDelete(voicemailId(1)))
    }

    @Test
    fun theProviderRefusesRatherThanCrashes() = read {
        val gateway = AndroidVoicemailGateway(context)
        assertEquals(null, gateway.observe {})
        // Whatever the phone says about its voicemail packages, asking does not throw.
        gateway.visualVoicemailPackages()
        Unit
    }
}
