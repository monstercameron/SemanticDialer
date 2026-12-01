package dev.smartdialer.androiddata

import dev.smartdialer.androiddata.sims.PhoneAccountInfo
import dev.smartdialer.androiddata.sims.SimDirectory
import dev.smartdialer.androiddata.sims.simIdOf
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import dev.smartdialer.testing.platform.testAppDispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SimDirectoryTest {
    @Test
    fun listsSimsInSlotOrderThenOtherAccounts() = runTest {
        val accounts = listOf(
            PhoneAccountInfo("app/Sip", "net", " ", null),
            PhoneAccountInfo("phone/Service", "7", "Work", 1),
            PhoneAccountInfo("phone/Service", "3", "Personal", 0),
            PhoneAccountInfo("phone/Service", "3", "Again", 0),
            PhoneAccountInfo("phone/Service", "", "No id", 2),
        )
        val directory = SimDirectory({ DataResult.Ready(accounts) }, testAppDispatchers(testScheduler))
        assertEquals(
            DataResult.Ready(
                listOf(
                    Sim(SimId("phone/Service|3"), 0, "Personal"),
                    Sim(SimId("phone/Service|7"), 1, "Work"),
                    Sim(SimId("app/Sip|net")),
                ),
            ),
            directory.sims(),
        )
    }

    @Test
    fun passesOnWhyTheyCannotBeRead() = runTest {
        val missing = DataResult.Unavailable(
            UnavailableReason.PermissionMissing("android.permission.READ_PHONE_STATE"),
        )
        assertEquals(missing, SimDirectory({ missing }, testAppDispatchers(testScheduler)).sims())
    }

    @Test
    fun needsBothPartsOfAnId() {
        assertNull(simIdOf(null, "1"))
        assertNull(simIdOf("phone/Service", null))
        assertNull(simIdOf("", ""))
    }
}
