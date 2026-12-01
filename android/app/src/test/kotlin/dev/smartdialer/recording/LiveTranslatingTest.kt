package dev.smartdialer.recording

import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.translation.CallTranslations
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.domain.translation.LanguagePair
import dev.smartdialer.domain.translation.Translation
import dev.smartdialer.domain.translation.TranslationSession
import dev.smartdialer.domain.translation.TranslationStatus
import dev.smartdialer.domain.translation.Translator
import dev.smartdialer.feature.calls.LiveCallWords
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTranslatingTest {
    private var loaded = 0

    private val translator = object : Translator {
        override val languages = Language.entries.toSet()

        override suspend fun translating(work: suspend (TranslationSession) -> Unit) {
            loaded++
            try {
                work(TranslationSession { text, _, _ -> "es: $text" })
            } finally {
                loaded--
            }
        }
    }

    private val call = CallId("a")
    private val pair = LanguagePair(Language.English, Language.Spanish)
    private val captions = MutableStateFlow<Map<CallId, CaptionsUi>>(emptyMap())
    private val words = MutableStateFlow(
        mapOf(call to LiveCallWords(listOf(TranscriptLine(LineId("1"), Duration.ZERO, Speaker.Them, "Hello")))),
    )

    @Test
    fun translationFollowsTheCaptionsAndEndsWithTheCall() = runTest {
        val calls = CallTranslations(translator, backgroundScope, StandardTestDispatcher(testScheduler))
        val live = LiveTranslating(captions, words, calls, backgroundScope)

        fun status(ui: CaptionsUi) {
            captions.value = mapOf(call to ui)
            runCurrent()
        }

        // Captions that the rules block let nothing be translated.
        status(CaptionsUi.Blocked(ConsentReason.EmergencyCall))
        live.choose(call, pair)
        runCurrent()
        assertEquals(TranslationStatus.Waiting, live.translations.value[call]?.status)
        assertEquals(0, loaded)

        status(CaptionsUi.On(recording = false, noticeGiven = true))
        assertEquals(Translation.Done("es: Hello"), live.translations.value[call]?.lines?.get(LineId("1")))
        assertEquals(1, loaded)

        status(CaptionsUi.Telling)
        assertEquals(0, loaded)

        status(CaptionsUi.Off)
        assertNull(live.translations.value[call])

        // And the same when the call goes away while it is on.
        status(CaptionsUi.On(recording = false, noticeGiven = true))
        live.choose(call, pair)
        runCurrent()
        assertEquals(1, loaded)
        captions.value = emptyMap()
        runCurrent()
        assertNull(live.translations.value[call])
        assertEquals(0, loaded)
    }

    @Test
    fun captionsAreToldTheLanguageToWriteDownOnlyWhileItCanBeAndEnglishOtherwise() = runTest {
        val told = mutableListOf<Pair<CallId, Language>>()
        var captioned = setOf(Language.English)
        val calls = CallTranslations(
            translator,
            backgroundScope,
            StandardTestDispatcher(testScheduler),
            captioned = { captioned },
        )
        val live = LiveTranslating(captions, words, calls, backgroundScope) { call, language ->
            told += call to language
        }
        val spanish = LanguagePair(Language.Spanish, Language.English)
        captions.value = mapOf(call to CaptionsUi.On(recording = false, noticeGiven = true))
        runCurrent()

        // Without the model that writes Spanish, captions stay English, and the page says so.
        live.choose(call, spanish)
        runCurrent()
        assertEquals(emptyList<Pair<CallId, Language>>(), told)
        assertEquals(false, live.translations.value[call]?.translatesHeard)

        captioned = setOf(Language.English, Language.Spanish)
        live.choose(call, spanish)
        runCurrent()
        assertEquals(listOf(call to Language.Spanish), told)

        // Another choice of theirs, and then none, take captions back.
        live.choose(call, pair)
        runCurrent()
        assertEquals(call to Language.English, told.last())
        live.choose(call, spanish)
        runCurrent()
        assertEquals(call to Language.Spanish, told.last())
        captions.value = mapOf(call to CaptionsUi.Off)
        runCurrent()
        assertEquals(call to Language.English, told.last())
        assertEquals(4, told.size)
        assertEquals(0, loaded)
    }
}
