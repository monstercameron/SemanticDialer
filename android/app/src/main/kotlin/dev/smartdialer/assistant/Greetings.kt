// The user's own greetings: recorded from the microphone into a WAV file of the app, played back on
// the settings page, and read into calls by the assistant.

package dev.smartdialer.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.util.Log
import dev.smartdialer.data.AppFiles
import dev.smartdialer.domain.assistant.GreetingRecordings
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.feature.settings.ports.GreetingStudio
import dev.smartdialer.feature.settings.ports.GreetingTake
import dev.smartdialer.feature.settings.ports.SavedGreeting
import dev.smartdialer.model.FileRef
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import kotlin.coroutines.resume

private const val TAG = "SmartDialerGreeting"

/** The rate greetings are recorded at: speech needs no more. */
internal const val GREETING_RATE = 16_000

private const val HEADER_BYTES = 44

/** A greeting is at most this long: a little over what is ever played. */
private const val MOST_BYTES = GREETING_RATE * 2 * 61

private const val PIECES_PER_SECOND = 10

/** Writes [pcm], 16-bit little-endian mono at [rate], as a WAV file. */
internal fun writeWav(out: OutputStream, pcm: ByteArray, rate: Int) {
    val header = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(HEADER_BYTES - 8 + pcm.size).put("WAVE".toByteArray())
        .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        .putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        .put("data".toByteArray()).putInt(pcm.size)
    out.write(header.array())
    out.write(pcm)
}

/** The rate of a WAV file as [writeWav] makes it, leaving [input] at its sound. */
internal fun readWavRate(input: InputStream): Int {
    val header = ByteArray(HEADER_BYTES)
    DataInputStream(input).readFully(header)
    val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    val rate = fields.getInt(24)
    val plain = String(header, 0, 4) == "RIFF" &&
        String(header, 8, 4) == "WAVE" &&
        String(header, 36, 4) == "data" &&
        fields.getShort(20).toInt() == 1 &&
        fields.getShort(22).toInt() == 1 &&
        fields.getShort(34).toInt() == 16
    if (!plain || rate <= 0) throw IOException("Not a greeting.")
    return rate
}

/** The sound of the greetings, for the assistant. A file that cannot be read fails the flow. */
internal class AppGreetingRecordings(private val files: AppFiles, private val io: CoroutineDispatcher) :
    GreetingRecordings {
    override fun read(file: FileRef): Flow<CallAudioChunk> = flow {
        val found = files.find(file) ?: throw IOException("The greeting is gone.")
        found.inputStream().buffered().use { input ->
            val rate = readWavRate(input)
            val piece = ByteArray(rate / PIECES_PER_SECOND * 2)
            while (true) {
                var filled = 0
                while (filled < piece.size) {
                    val read = input.read(piece, filled, piece.size - filled)
                    if (read < 0) break
                    filled += read
                }
                // Whole samples only.
                val whole = filled - filled % 2
                if (whole > 0) emit(CallAudioChunk(piece.copyOf(whole), rate))
                if (filled < piece.size) break
            }
        }
    }.flowOn(io)
}

/**
 * [GreetingStudio] with the phone's microphone and player. [busy] is true while there is a call,
 * when Android gives an app no microphone.
 */
internal class AndroidGreetingStudio(
    private val context: Context,
    private val files: AppFiles,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val busy: () -> Boolean,
) : GreetingStudio {
    override fun missingPermission(): String? = Manifest.permission.RECORD_AUDIO.takeIf {
        context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    override fun record(): GreetingTake? {
        if (missingPermission() != null || busy()) return null
        val recorder = try {
            val smallest = AudioRecord.getMinBufferSize(
                GREETING_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                GREETING_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(smallest, GREETING_RATE),
            )
        } catch (refused: RuntimeException) {
            Log.w(TAG, "The microphone could not be opened: ${refused.javaClass.simpleName}")
            return null
        }
        try {
            recorder.startRecording()
        } catch (refused: IllegalStateException) {
            Log.w(TAG, "The microphone could not be started: ${refused.javaClass.simpleName}")
        }
        if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            recorder.release()
            return null
        }
        return Take(recorder)
    }

    private inner class Take(private val recorder: AudioRecord) : GreetingTake {
        private val sound = ByteArrayOutputStream()

        @Volatile
        private var over = false

        private val reading: Job = scope.launch(io) {
            val piece = ByteArray(GREETING_RATE / PIECES_PER_SECOND * 2)
            try {
                while (!over && sound.size() < MOST_BYTES) {
                    val read = recorder.read(piece, 0, piece.size)
                    if (read < 0) break
                    sound.write(piece, 0, read)
                }
            } finally {
                // Released here, by the only reader, once it has stopped.
                recorder.release()
            }
        }

        private fun stop() {
            if (over) return
            over = true
            try {
                recorder.stop()
            } catch (_: IllegalStateException) {
                // Already stopped or released.
            }
        }

        override suspend fun keep(): SavedGreeting? {
            stop()
            reading.join()
            return withContext(io) {
                val pcm = sound.toByteArray()
                // A microphone that Android silenced gives only zeros, which is no greeting.
                if (pcm.size < 2 || pcm.all { it == 0.toByte() }) return@withContext null
                val file = files.newFile(MediaKind.Greeting)
                try {
                    files.write(file).use { writeWav(it, pcm, GREETING_RATE) }
                } catch (_: IOException) {
                    files.delete(file)
                    return@withContext null
                }
                SavedGreeting(file, Duration.ofMillis(pcm.size / 2 * 1_000L / GREETING_RATE))
            }
        }

        override fun discard() = stop()
    }

    override suspend fun play(file: FileRef): Boolean {
        val found = files.find(file) ?: return false
        val player = MediaPlayer()
        return try {
            suspendCancellableCoroutine { waiting ->
                player.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                player.setOnCompletionListener { if (waiting.isActive) waiting.resume(true) }
                player.setOnErrorListener { _, _, _ ->
                    if (waiting.isActive) waiting.resume(false)
                    true
                }
                player.setDataSource(found.path)
                player.prepare()
                player.start()
            }
        } catch (_: IOException) {
            false
        } catch (_: IllegalStateException) {
            false
        } finally {
            player.release()
        }
    }

    override suspend fun delete(file: FileRef) {
        withContext(io) { files.delete(file) }
    }
}
