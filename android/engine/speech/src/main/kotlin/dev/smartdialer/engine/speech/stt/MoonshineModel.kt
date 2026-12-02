/*
 * Live recognition with Moonshine Voice. Only its Transcriber is used, on files already imported:
 * its model downloader, microphone helper and speech synthesis must never be called
 * (docs/planning/inference.md section 4).
 */
package dev.smartdialer.engine.speech.stt

import ai.moonshine.voice.JNI
import ai.moonshine.voice.Transcriber
import ai.moonshine.voice.TranscriberOption
import ai.moonshine.voice.TranscriptEvent
import ai.moonshine.voice.TranscriptLine
import dev.smartdialer.model.ModelKind
import java.io.File
import java.util.function.Consumer

internal class MoonshineModel private constructor(private val native: OnOwnThread<Transcriber>) : LiveModel {
    override suspend fun open(): LiveSession = native.runToEnd { Session(it) }

    override suspend fun close() = native.close()

    /** One stream. Moonshine reports its lines on the thread that gives it sound: the model's. */
    private inner class Session(transcriber: Transcriber) : LiveSession {
        private val stream = transcriber.createStream()
        private val heard = mutableListOf<Heard>()
        private var failure: Throwable? = null
        private val listener = Consumer<TranscriptEvent> { event ->
            when (event) {
                is TranscriptEvent.LineStarted -> if (event.streamHandle == stream) add(event.line)
                is TranscriptEvent.LineTextChanged -> if (event.streamHandle == stream) add(event.line)
                is TranscriptEvent.LineCompleted -> if (event.streamHandle == stream) add(event.line)
                is TranscriptEvent.Error -> if (event.streamHandle == stream) failure = event.cause
                else -> Unit
            }
        }

        init {
            check(stream >= 0) { "Moonshine could not open a stream." }
            transcriber.addListener(listener)
            transcriber.startStream(stream)
        }

        private fun add(line: TranscriptLine) {
            heard += Heard(line.id, line.startTime, line.text.orEmpty(), line.isComplete, line.duration)
        }

        private fun taken(): List<Heard> {
            failure?.let { throw IllegalStateException("Moonshine failed.", it) }
            return heard.toList().also { heard.clear() }
        }

        override suspend fun accept(samples: FloatArray): List<Heard> = native.run {
            it.addAudioToStream(stream, samples, SPEECH_RATE)
            taken()
        }

        override suspend fun finish(): List<Heard> = native.run {
            it.stopStream(stream)
            taken()
        }

        override suspend fun close() = native.runToEnd {
            it.removeListener(listener)
            it.freeStream(stream)
        }
    }

    companion object {
        /** Loads the Small Streaming model whose imported files are in [folder]. */
        suspend fun load(folder: File): MoonshineModel = MoonshineModel(
            OnOwnThread.load(
                ModelKind.LiveTranscription,
                modelThread("stt-live"),
                create = {
                    // Who speaks is known from the side of the call, and no sound needs keeping.
                    val options = listOf(
                        TranscriberOption("identify_speakers", "false"),
                        TranscriberOption("return_audio_data", "false"),
                    )
                    Transcriber(options).apply {
                        loadFromFiles(folder.absolutePath, JNI.MOONSHINE_MODEL_ARCH_SMALL_STREAMING)
                    }
                },
                release = {
                    it.removeAllListeners()
                    it.close()
                },
            ),
        )
    }
}
