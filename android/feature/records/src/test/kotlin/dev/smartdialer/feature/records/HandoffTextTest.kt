package dev.smartdialer.feature.records

import dev.smartdialer.feature.records.common.HANDOFF_TEXT_LIMIT
import dev.smartdialer.feature.records.common.handoffText
import org.junit.Assert.assertEquals
import org.junit.Test

class HandoffTextTest {
    @Test
    fun shortTextIsUnchanged() {
        assertEquals("some words", "some words".handoffText("Shortened"))
    }

    @Test
    fun textCutThroughAnEmojiDropsTheWholeCharacterAndKeepsTheNotice() {
        val notice = "\n\nShortened"
        val prefix = "a".repeat(HANDOFF_TEXT_LIMIT - notice.length - 1)
        val text = prefix + "🙂" + "z".repeat(HANDOFF_TEXT_LIMIT)

        assertEquals(prefix + notice, text.handoffText("Shortened"))
    }
}
