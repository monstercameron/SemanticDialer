package dev.smartdialer

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.listText
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

/** The list helper uses Android's own list formats, so it is checked on the phone, not on the computer. */
@RunWith(AndroidJUnit4::class)
class ListTextDeviceTest {
    @Test
    fun isolatedNamesKeepTheirDirectionAndTheSpanishConjunction() {
        val spanish = Locale.forLanguageTag("es")
        assertEquals(
            "${isolate("ليلى")}, ${isolate("Ada")} e ${isolate("Irene")}",
            listText(listOf("ليلى", "Ada", "Irene"), spanish, isolateItems = true),
        )
    }

    @Test
    fun aListIsWrittenTheWayTheLanguageWritesIt() {
        val three = listOf("uno", "dos", "tres")
        assertEquals("uno, dos y tres", listText(three, Locale.forLanguageTag("es")))
        assertEquals("uno, dos, and tres", listText(three, Locale.US))
        assertEquals("uno", listText(listOf("uno"), Locale.US))
        assertEquals("", listText(emptyList(), Locale.US))
    }
}
