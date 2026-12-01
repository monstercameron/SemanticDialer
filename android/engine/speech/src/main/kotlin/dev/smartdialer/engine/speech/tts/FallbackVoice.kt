package dev.smartdialer.engine.speech.tts

import dev.smartdialer.domain.speech.AudioChunk
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.speech.VoiceChoice
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach

/**
 * Speaks with a voice of [preferred] when one is asked for and available, and otherwise with the
 * [system] voice: for no voice, for a voice whose model is gone, and when the model cannot be loaded.
 *
 * Words the preferred voice cannot say do not switch voices: it fails with
 * [EngineProblem.UnsupportedWords] before any sound, and the caller chooses whether to ask again with
 * no voice, or to warn.
 */
internal class FallbackVoice(private val preferred: Voice, private val system: Voice) : Voice {
    override suspend fun voices(): List<VoiceChoice> = preferred.voices()

    override suspend fun unsupportedWords(text: String, voice: VoiceId?): List<String> {
        if (!offered(voice)) return system.unsupportedWords(text, null)
        return try {
            preferred.unsupportedWords(text, voice)
        } catch (failed: EngineException) {
            if (!unavailable(failed)) throw failed
            system.unsupportedWords(text, null)
        }
    }

    override fun speak(text: String, voice: VoiceId?): Flow<AudioChunk> = flow {
        if (!offered(voice)) {
            emitAll(system.speak(text, null))
            return@flow
        }
        var sounded = false
        emitAll(
            preferred.speak(text, voice)
                .onEach { sounded = true }
                .catch { failed ->
                    // Never change voices part of the way through.
                    if (sounded || !unavailable(failed)) throw failed
                    emitAll(system.speak(text, null))
                },
        )
    }

    private suspend fun offered(voice: VoiceId?): Boolean = voice != null && preferred.voices().any { it.id == voice }

    private fun unavailable(failed: Throwable): Boolean {
        val problem = (failed as? EngineException)?.problem
        return problem is EngineProblem.ModelMissing || problem is EngineProblem.LoadFailed
    }
}
