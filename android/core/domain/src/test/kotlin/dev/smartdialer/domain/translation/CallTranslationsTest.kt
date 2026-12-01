package dev.smartdialer.domain.translation

import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.model.CallId
import dev.smartdialer.model.GAP_LINE_PREFIX
import dev.smartdialer.model.LineId
import dev.smartdialer.model.ModelKind
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class CallTranslationsTest {
    /** Answers when told to, and notes what it was asked. */
    private class FakeTranslator : Translator {
        override val languages = setOf(Language.Spanish, Language.English)
        val asked = mutableListOf<Triple<String, Language, Language>>()
        private val answers = ArrayDeque<CompletableDeferred<String>>()
        var cannotLoad: EngineProblem? = null
        var loads = 0
        var loaded = 0

        override suspend fun translating(work: suspend (TranslationSession) -> Unit) {
            cannotLoad?.let { throw EngineException(it) }
            loads++
            loaded++
            try {
                work(
                    TranslationSession { text, from, to ->
                        asked += Triple(text, from, to)
                        val answer = CompletableDeferred<String>()
                        answers.addLast(answer)
                        answer.await()
                    },
                )
            } finally {
                loaded--
            }
        }

        fun answer(text: String) {
            answers.removeLast().complete(text)
            answers.clear()
        }

        fun fail() {
            answers.removeLast().completeExceptionally(EngineException(EngineProblem.Failed))
            answers.clear()
        }
    }

    private val engine = FakeTranslator()
    private val call = CallId("a")
    private val toSpanish = LanguagePair(theirs = Language.English, mine = Language.Spanish)
    private val toEnglish = LanguagePair(theirs = Language.Spanish, mine = Language.English)
    private val lines = mutableListOf<TranscriptLine>()

    private fun TestScope.translations(limits: TranslationLimits = TranslationLimits()) =
        CallTranslations(engine, backgroundScope, StandardTestDispatcher(testScheduler), limits)

    private fun line(id: String, text: String = id, speaker: Speaker = Speaker.Them) =
        TranscriptLine(LineId(id), Duration.ofSeconds(lines.size.toLong()), speaker, text).also { lines += it }

    private fun CallTranslations.hear(gate: CaptionGate = CaptionGate.Hearing) = update(call, gate, lines.toList())

    private fun CallTranslations.view() = translations.value[call]

    private fun CallTranslations.of(id: String) = view()?.lines?.get(LineId(id))

    /** Captions on, translation chosen, the model loaded. */
    private fun TestScope.on(
        pair: LanguagePair = toSpanish,
        limits: TranslationLimits = TranslationLimits(),
    ): CallTranslations {
        val calls = translations(limits)
        calls.hear()
        calls.choose(call, pair)
        runCurrent()
        return calls
    }

    @Test
    fun everyLanguageCanBeTheirsAndTheOtherMine() = runTest {
        assertEquals(listOf(toSpanish, toEnglish), translations().choices)
    }

    @Test
    fun nothingIsLoadedOrChosenWithoutCaptions() = runTest {
        val calls = translations()
        calls.choose(call, toSpanish)
        line("1")
        calls.hear()
        runCurrent()
        assertNull(calls.view())
        assertEquals(0, engine.loads)
        assertFalse(calls.reply(call, "Hola"))
    }

    @Test
    fun nothingIsLoadedUntilCaptionsHearTheCall() = runTest {
        val calls = translations()
        calls.hear(CaptionGate.NotHearing)
        calls.choose(call, toSpanish)
        runCurrent()
        assertEquals(TranslationStatus.Waiting, calls.view()?.status)
        assertEquals(0, engine.loads)
        assertFalse(calls.reply(call, "Hola"))
        calls.hear()
        runCurrent()
        assertEquals(TranslationStatus.Ready, calls.view()?.status)
        assertEquals(1, engine.loads)
    }

    @Test
    fun theOriginalWaitsAsPendingAndThenIsTranslated() = runTest {
        val calls = on()
        line("1", "Good morning")
        calls.hear()
        assertEquals(Translation.Pending, calls.of("1"))
        runCurrent()
        assertEquals(listOf(Triple("Good morning", Language.English, Language.Spanish)), engine.asked)
        engine.answer(" Buenos\ndías ")
        runCurrent()
        assertEquals(Translation.Done("Buenos días"), calls.of("1"))
    }

    @Test
    fun onlyTheOtherPersonsFinishedWordsAreTranslated() = runTest {
        val calls = on()
        line("mine", speaker = Speaker.Me)
        line("${GAP_LINE_PREFIX}1", "[missed]")
        val growing = line("growing")
        line("blank", " ")
        calls.update(call, CaptionGate.Hearing, lines, unfinished = setOf(growing.id))
        runCurrent()
        assertEquals(emptyList<Any>(), engine.asked)
        assertEquals(emptyMap<LineId, Translation>(), calls.view()?.lines)
    }

    @Test
    fun ofWhatWasSaidBeforeOnlyTheLatestIsTranslated() = runTest {
        val calls = translations()
        line("1")
        line("2")
        line("3")
        calls.hear()
        calls.choose(call, toSpanish)
        runCurrent()
        assertEquals(listOf("3"), engine.asked.map { it.first })
        assertEquals(setOf(LineId("3")), calls.view()?.lines?.keys)
    }

    @Test
    fun fallingBehindSkipsTheOldestWaitingLineAndSaysSo() = runTest {
        val calls = on(limits = TranslationLimits(waitingLines = 2))
        line("1")
        calls.hear()
        runCurrent()
        listOf("2", "3", "4").forEach {
            line(it)
            calls.hear()
        }
        runCurrent()
        assertEquals(Translation.Pending, calls.of("1"))
        assertEquals(Translation.Skipped, calls.of("2"))
        assertEquals(Translation.Pending, calls.of("3"))
        for (id in listOf("1", "3", "4")) {
            engine.answer("t$id")
            runCurrent()
        }
        assertEquals(listOf("1", "3", "4"), engine.asked.map { it.first })
        assertEquals(Translation.Skipped, calls.of("2"))
        assertEquals(Translation.Done("t4"), calls.of("4"))
    }

    @Test
    fun aTypedReplyGoesFirstAndIntoTheirLanguage() = runTest {
        val calls = on()
        line("1")
        calls.hear()
        runCurrent()
        line("2")
        calls.hear()
        assertTrue(calls.reply(call, " Un momento "))
        assertEquals(ReplyTranslation("Un momento", Translation.Pending), calls.view()?.reply)
        engine.answer("one")
        runCurrent()
        assertEquals(Triple("Un momento", Language.Spanish, Language.English), engine.asked.last())
        engine.answer("One moment")
        runCurrent()
        assertEquals(ReplyTranslation("Un momento", Translation.Done("One moment")), calls.view()?.reply)
        assertEquals("2", engine.asked.last().first)
    }

    @Test
    fun aNewerReplyTakesThePlaceOfTheOneBeingTranslated() = runTest {
        val calls = on()
        calls.reply(call, "uno")
        runCurrent()
        calls.reply(call, "dos")
        engine.answer("one")
        runCurrent()
        assertEquals(ReplyTranslation("dos", Translation.Pending), calls.view()?.reply)
        engine.answer("two")
        runCurrent()
        assertEquals(ReplyTranslation("dos", Translation.Done("two")), calls.view()?.reply)
    }

    @Test
    fun blankAndOverlongRepliesAreRefused() = runTest {
        val calls = on()
        assertFalse(calls.reply(call, "  "))
        assertFalse(calls.reply(call, "a".repeat(501)))
        assertNull(calls.view()?.reply)
    }

    @Test
    fun speechThatCaptionsCannotWriteDownIsNotTranslatedButRepliesAre() = runTest {
        val calls = on(toEnglish)
        assertFalse(calls.view()!!.translatesHeard)
        line("1")
        calls.hear()
        runCurrent()
        assertEquals(emptyList<Any>(), engine.asked)
        assertNull(calls.of("1"))
        calls.reply(call, "Hello")
        runCurrent()
        assertEquals(Triple("Hello", Language.English, Language.Spanish), engine.asked.single())
    }

    private fun TestScope.translationsWith(captioned: () -> Set<Language>) =
        CallTranslations(engine, backgroundScope, StandardTestDispatcher(testScheduler), captioned = captioned)

    @Test
    fun whatCaptionsCanWriteDownFollowsTheModelsThatAreImported() {
        assertEquals(setOf(Language.English), captionedLanguages(emptySet()))
        assertEquals(setOf(Language.English), captionedLanguages(setOf(ModelKind.Summary, ModelKind.Voice)))
        assertEquals(Language.entries.toSet(), captionedLanguages(setOf(ModelKind.Transcription)))
        // English needs its own model to be heard, which captions check themselves.
        assertEquals(ModelKind.LiveTranscription, Language.English.captionModel)
    }

    @Test
    fun speechWrittenInTheirLanguageIsTranslatedAndWhatWasWrittenInAnotherIsNot() = runTest {
        val calls = translationsWith { setOf(Language.English, Language.Spanish) }
        val before = line("before")
        calls.update(call, CaptionGate.Hearing, lines.toList())
        calls.choose(call, toEnglish)
        runCurrent()
        assertTrue(calls.view()!!.translatesHeard)
        // The latest earlier line was written down by the English model: it is not Spanish.
        assertEquals(emptyList<Any>(), engine.asked)

        val spanish = line("hola", "Buenos días")
        val written = mapOf(spanish.id to Language.Spanish)
        calls.update(call, CaptionGate.Hearing, lines.toList(), languages = written)
        runCurrent()
        assertEquals(listOf(Triple("Buenos días", Language.Spanish, Language.English)), engine.asked)
        engine.answer("Good morning")
        runCurrent()
        assertEquals(Translation.Done("Good morning"), calls.of("hola"))
        assertNull(calls.of(before.id.value))

        // A line the English model finishes after the switch is not run through the Spanish.
        line("late", "Hello")
        calls.update(call, CaptionGate.Hearing, lines.toList(), languages = written)
        runCurrent()
        assertNull(calls.of("late"))
        assertEquals(1, engine.asked.size)
    }

    @Test
    fun spanishLinesAreNotTranslatedFromEnglishAndTheLatestOfThemIsWhenChosenAgain() = runTest {
        val calls = translationsWith { setOf(Language.English, Language.Spanish) }
        line("one", "hola")
        line("two", "adiós")
        val written = mapOf(LineId("one") to Language.Spanish, LineId("two") to Language.Spanish)
        calls.update(call, CaptionGate.Hearing, lines.toList(), languages = written)
        calls.choose(call, toSpanish)
        runCurrent()
        assertEquals(emptyList<Any>(), engine.asked)
        assertEquals(emptyMap<LineId, Translation>(), calls.view()?.lines)

        calls.choose(call, null)
        calls.choose(call, toEnglish)
        runCurrent()
        assertEquals(listOf("adiós"), engine.asked.map { it.first })
    }

    @Test
    fun choosingTheSameLanguageAgainTakesUpAModelThatCameMeanwhile() = runTest {
        var languages = setOf(Language.English)
        val calls = translationsWith { languages }
        calls.hear()
        calls.choose(call, toEnglish)
        runCurrent()
        assertFalse(calls.view()!!.translatesHeard)
        assertEquals(TranslationStatus.Ready, calls.view()?.status)

        // Nothing changes while nothing has.
        calls.choose(call, toEnglish)
        assertFalse(calls.view()!!.translatesHeard)

        languages = setOf(Language.English, Language.Spanish)
        calls.choose(call, toEnglish)
        runCurrent()
        assertTrue(calls.view()!!.translatesHeard)
        assertEquals(TranslationStatus.Ready, calls.view()?.status)
        // One model at a time: the first session let go before the second took its place.
        assertEquals(1, engine.loaded)
    }

    @Test
    fun anAnswerThatCannotBeATranslationIsAFailure() = runTest {
        val calls = on()
        listOf("1" to "", "2" to "x".repeat(200)).forEach { (id, answer) ->
            line(id, "Hi")
            calls.hear()
            runCurrent()
            engine.answer(answer)
            runCurrent()
            assertEquals(Translation.Failed, calls.of(id))
        }
        assertEquals(TranslationStatus.Ready, calls.view()?.status)
    }

    @Test
    fun anOverlongLineIsNeverSent() = runTest {
        val calls = on(limits = TranslationLimits(sourceChars = 5))
        line("1", "far too long")
        calls.hear()
        runCurrent()
        assertEquals(Translation.Failed, calls.of("1"))
        assertEquals(emptyList<Any>(), engine.asked)
    }

    @Test
    fun aTextThatTakesTooLongIsGivenUpAndTheNextIsTried() = runTest {
        val calls = on(limits = TranslationLimits(perText = Duration.ofSeconds(10)))
        line("1")
        line("2")
        calls.hear()
        runCurrent()
        advanceTimeBy(10_001)
        runCurrent()
        assertEquals(Translation.Failed, calls.of("1"))
        assertEquals("2", engine.asked.last().first)
    }

    @Test
    fun repeatedFailuresStopItAndChoosingAgainRetries() = runTest {
        val calls = on(limits = TranslationLimits(failuresInARow = 2))
        listOf("1", "2", "3", "4").forEach { line(it) }
        calls.hear()
        runCurrent()
        engine.fail()
        runCurrent()
        engine.fail()
        runCurrent()
        assertEquals(TranslationStatus.Stopped, calls.view()?.status)
        // The oldest was skipped; what was still waiting has failed.
        assertEquals(Translation.Failed, calls.of("4"))
        assertEquals(0, engine.loaded)
        assertFalse(calls.reply(call, "Hola"))
        line("5")
        calls.hear()
        runCurrent()
        assertNull(calls.of("5"))
        calls.choose(call, toSpanish)
        runCurrent()
        assertEquals(TranslationStatus.Ready, calls.view()?.status)
        assertEquals("5", engine.asked.last().first)
    }

    @Test
    fun aMissingModelIsSaidAndCanBeTriedAgain() = runTest {
        engine.cannotLoad = EngineProblem.ModelMissing(ModelKind.Summary)
        val calls = on()
        assertEquals(TranslationStatus.NoModel, calls.view()?.status)
        engine.cannotLoad = null
        calls.hear()
        runCurrent()
        assertEquals(TranslationStatus.NoModel, calls.view()?.status)
        calls.choose(call, toSpanish)
        runCurrent()
        assertEquals(TranslationStatus.Ready, calls.view()?.status)
    }

    @Test
    fun aModelThatCannotBeLoadedFailsWhatWaited() = runTest {
        engine.cannotLoad = EngineProblem.LoadFailed(ModelKind.Summary)
        line("1")
        val calls = on()
        assertEquals(TranslationStatus.LoadFailed, calls.view()?.status)
        assertEquals(Translation.Failed, calls.of("1"))
    }

    @Test
    fun theModelRestsWhileNothingMayBeHeardAndTakesUpWhereItWas() = runTest {
        val calls = on()
        line("1")
        calls.hear()
        runCurrent()
        calls.hear(CaptionGate.NotHearing)
        runCurrent()
        assertEquals(0, engine.loaded)
        assertEquals(TranslationStatus.Waiting, calls.view()?.status)
        assertEquals(Translation.Pending, calls.of("1"))
        calls.hear()
        runCurrent()
        assertEquals(listOf("1", "1"), engine.asked.map { it.first })
        engine.answer("uno")
        runCurrent()
        assertEquals(Translation.Done("uno"), calls.of("1"))
    }

    @Test
    fun theEndOfTheCallCancelsAndKeepsNothing() = runTest {
        val calls = on()
        line("1")
        calls.hear()
        runCurrent()
        calls.update(call, CaptionGate.Off)
        runCurrent()
        assertEquals(0, engine.loaded)
        assertEquals(emptyMap<CallId, CallTranslation>(), calls.translations.value)
        // Captions turned on again do not bring translation back by themselves.
        calls.hear()
        runCurrent()
        assertNull(calls.view())
    }

    @Test
    fun turningItOffReleasesTheModel() = runTest {
        val calls = on()
        calls.choose(call, null)
        runCurrent()
        assertEquals(0, engine.loaded)
        assertNull(calls.view())
    }

    @Test
    fun anotherLanguageStartsAfresh() = runTest {
        val calls = on()
        line("1")
        calls.hear()
        runCurrent()
        calls.choose(call, toEnglish)
        runCurrent()
        assertEquals(toEnglish, calls.view()?.pair)
        assertEquals(emptyMap<LineId, Translation>(), calls.view()?.lines)
        assertEquals(1, engine.loaded)
    }

    @Test
    fun linesTakenFromTheCaptionsTakeTheirTranslationsAlong() = runTest {
        val calls = on()
        line("1")
        calls.hear()
        runCurrent()
        engine.answer("uno")
        runCurrent()
        lines.clear()
        calls.hear()
        assertEquals(emptyMap<LineId, Translation>(), calls.view()?.lines)
    }

    @Test
    fun theLengthOfATranslationIsChecked() {
        assertEquals("Hola", checkedTranslation("Hi", "Hola"))
        assertNull(checkedTranslation("Hi", "a".repeat(67)))
        assertNull(checkedTranslation("a".repeat(800), "b".repeat(1_501)))
        assertNull(checkedTranslation("Hi", "<<<TEXT>>> Hola"))
        assertNull(checkedTranslation("Hi", " \n "))
    }
}
