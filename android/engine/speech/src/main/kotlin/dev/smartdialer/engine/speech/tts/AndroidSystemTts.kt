package dev.smartdialer.engine.speech.tts

import android.content.Context
import android.media.AudioFormat
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

private val STARTING = 10.seconds

/**
 * Android's text-to-speech. The app's manifest has to say that it looks for the service
 * `android.intent.action.TTS_SERVICE`, or Android hides every engine from it.
 */
internal class AndroidSystemTts(private val context: Context) : SystemTts {
    override suspend fun connect(): SystemTtsSession? {
        val started = CompletableDeferred<Int>()
        val tts = TextToSpeech(context.applicationContext) { started.complete(it) }
        var connected = false
        try {
            if (withTimeoutOrNull(STARTING) { started.await() } != TextToSpeech.SUCCESS) return null
            connected = true
            return Session(tts, context.cacheDir)
        } finally {
            if (!connected) tts.shutdown()
        }
    }

    private class Session(private val tts: TextToSpeech, private val cache: File) : SystemTtsSession {
        private var sound: File? = null
        private var descriptor: ParcelFileDescriptor? = null

        override val voices: List<SystemVoiceTraits>
            get() = tts.voices.orEmpty().filterNotNull().map(::traits)

        override val usualVoice: String? get() = tts.defaultVoice?.name

        override val longestInput: Int get() = TextToSpeech.getMaxSpeechInputLength()

        override fun use(voice: String): Boolean {
            val found = tts.voices.orEmpty().firstOrNull { it?.name == voice } ?: return false
            return !found.isNetworkConnectionRequired && tts.setVoice(found) == TextToSpeech.SUCCESS
        }

        /**
         * Android hands out the sound as it is made only while writing it to a file. The file is in
         * the cache and is removed with the next piece or on closing.
         */
        override fun synthesize(text: String, listener: (SystemTtsEvent) -> Unit): Boolean {
            removeFile()
            val id = UUID.randomUUID().toString()
            if (tts.setOnUtteranceProgressListener(Progress(id, listener)) != TextToSpeech.SUCCESS) return false
            val file = File.createTempFile("speech-", ".wav", cache).also { sound = it }
            val open = ParcelFileDescriptor.open(
                file,
                ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE,
            )
            descriptor = open
            return tts.synthesizeToFile(text, Bundle(), open, id) == TextToSpeech.SUCCESS
        }

        override fun close() {
            try {
                tts.stop()
                tts.shutdown()
            } finally {
                removeFile()
            }
        }

        private fun removeFile() {
            runCatching { descriptor?.close() }
            descriptor = null
            sound?.delete()
            sound = null
        }

        private fun traits(voice: Voice) = SystemVoiceTraits(
            name = voice.name,
            language = voice.locale.language,
            country = voice.locale.country,
            needsNetwork = voice.isNetworkConnectionRequired,
            installed = TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty(),
            quality = voice.quality,
        )
    }

    private class Progress(private val id: String, private val listener: (SystemTtsEvent) -> Unit) :
        UtteranceProgressListener() {
        private fun report(utterance: String?, event: SystemTtsEvent) {
            if (utterance == id) listener(event)
        }

        override fun onStart(utteranceId: String?) = Unit

        override fun onBeginSynthesis(utteranceId: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
            val encoding = when (audioFormat) {
                AudioFormat.ENCODING_PCM_8BIT -> PcmEncoding.Pcm8
                AudioFormat.ENCODING_PCM_16BIT -> PcmEncoding.Pcm16
                AudioFormat.ENCODING_PCM_FLOAT -> PcmEncoding.Float32
                else -> null
            }
            report(utteranceId, SystemTtsEvent.Begin(sampleRateInHz, encoding, channelCount))
        }

        override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) {
            if (audio != null) report(utteranceId, SystemTtsEvent.Audio(audio.copyOf()))
        }

        override fun onDone(utteranceId: String?) = report(utteranceId, SystemTtsEvent.Done)

        @Deprecated("Android still requires it.")
        override fun onError(utteranceId: String?) = report(utteranceId, SystemTtsEvent.Error())

        override fun onError(utteranceId: String?, errorCode: Int) = report(
            utteranceId,
            SystemTtsEvent.Error(noVoiceData = errorCode == TextToSpeech.ERROR_NOT_INSTALLED_YET),
        )

        override fun onStop(utteranceId: String?, interrupted: Boolean) = report(utteranceId, SystemTtsEvent.Error())
    }
}
