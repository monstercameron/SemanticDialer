package dev.smartdialer.engine.summary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnswerParserTest {
    @Test
    fun readsTheShapeAskedFor() {
        val draft = parseAnswer(
            """{"points": ["The sofa is late."], "next_steps": [{"step": "Call the shop.", "when": "Friday"}]}""",
        )

        assertEquals(Draft(listOf("The sofa is late."), listOf(DraftStep("Call the shop.", "Friday"))), draft)
    }

    @Test
    fun findsTheJsonInsideOtherTextAndForgivesSmallMistakes() {
        val answer = "Sure!\n```json\n{\"points\": [\"One\" \"Two\",], \"next_steps\": [\"Pay\",],}\n```\nDone."

        assertEquals(Draft(listOf("One", "Two"), listOf(DraftStep("Pay"))), parseAnswer(answer))
    }

    @Test
    fun keepsWhatWasCompleteWhenTheAnswerIsCutOff() {
        assertEquals(
            Draft(listOf("One"), listOf(DraftStep("Call"))),
            parseAnswer("""{"points": ["One"], "next_steps": [{"step": "Call", "when": "Frid"""),
        )
        assertEquals(Draft(listOf("One")), parseAnswer("""{"points": ["One", "Tw"""))
    }

    @Test
    fun acceptsNearNamesObjectsAndEscapes() {
        val draft = parseAnswer(
            """{"Summary": [{"text": "He said \"yes\"\nthen!"}, 4, null, ""], "actions": [{"action": "**Go**",
                "date": "none"}, {"nothing": true}]}""",
        )

        assertEquals(Draft(listOf("He said \"yes\" then!"), listOf(DraftStep("Go"))), draft)
    }

    @Test
    fun anExampleRepeatedBeforeTheAnswerLoses() {
        val answer = """Shape: {"points": ["..."], "next_steps": []} Answer: {"points": ["Real"]}"""

        assertEquals(Draft(listOf("Real")), parseAnswer(answer))
    }

    @Test
    fun emptyListsAreAnAnswer() {
        assertEquals(Draft(emptyList()), parseAnswer("""{"points": [], "next_steps": []}"""))
    }

    @Test
    fun readsAPlainListWhenThereIsNoJson() {
        val answer = "Summary:\n- The sofa is late.\n2. They will refund it.\n\n**Next steps:**\n* Call the shop."

        assertEquals(
            Draft(listOf("The sofa is late.", "They will refund it."), listOf(DraftStep("Call the shop."))),
            parseAnswer(answer),
        )
    }

    @Test
    fun anythingElseIsNoAnswer() {
        listOf(
            "",
            "I cannot help with that.",
            "{",
            "{ not json }",
            """{"other": ["x"]}""",
            """["points"]""",
            "{".repeat(30_000),
            "{\"points\": " + "[".repeat(10_000),
        ).forEach {
            val draft = parseAnswer(it)
            if (draft != null) assertEquals(it.take(20), Draft(emptyList()), draft) else assertNull(draft)
        }
    }
}
