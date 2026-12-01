package dev.smartdialer.ringing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class OldRingChannelTest {
    @Test
    fun theBackupRingtonesChannelIsDeleted() {
        val deleted = mutableListOf<String>()

        deleteOldRingChannel { deleted += it }

        assertEquals(listOf("sound_backup_ringtone"), deleted)
    }

    @Test
    fun aRefusalNeverStopsACallFromRinging() {
        deleteOldRingChannel { throw SecurityException("in use") }
    }

    @Test
    fun theRingerNoLongerPostsToIt() {
        // Tests run in the module's folder. Were the ringer to use it again, deleting it would be wrong.
        val sound = File("../feature/sound/src/main/kotlin").walk().filter { it.isFile }
        assertFalse(sound.any { OLD_RING_CHANNEL in it.readText() })
    }
}
