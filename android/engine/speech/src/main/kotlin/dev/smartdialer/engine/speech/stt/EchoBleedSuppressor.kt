/*
 * Suppresses speakerphone acoustic bleed from the caller channel (channel 0) out of the user's
 * microphone channel (channel 1), both at the PCM frame level (lag-aligned linear echo subtraction
 * + bleed gating) and at the transcript level (overlapping duplicate-phrase filtering).
 */
package dev.smartdialer.engine.speech.stt

import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import java.time.Duration
import kotlin.math.abs
import kotlin.math.sqrt

/** Minimum RMS on the caller channel to consider the caller actively speaking. */
private const val CALLER_ACTIVE_RMS = 0.004f

/** Minimum normalized cross-correlation to subtract echo from the user's mic frame. */
private const val CORRELATION_SUBTRACT = 0.25f

/** Strong correlation threshold where residual speakerphone reverb should be gated out. */
private const val CORRELATION_STRONG = 0.50f

/** Moderate correlation threshold when mic energy is lower than caller energy. */
private const val CORRELATION_MODERATE = 0.32f

/** Time window around a `Speaker.Them` line within which a matching `Speaker.Me` line is treated as bleed. */
private val BLEED_TIME_MARGIN: Duration = Duration.ofMillis(1_500)

/** Minimum word-overlap fraction with an overlapping `Speaker.Them` line to drop a `Speaker.Me` line. */
private const val BLEED_WORD_OVERLAP = 0.45f

private val WORD_SPLIT = Regex("[^\\p{L}\\p{N}]+")

/**
 * Wraps the user's microphone [own] channel and suppresses acoustic bleed from the [caller]
 * downlink channel across typical speakerphone delays (-10 ms to +80 ms).
 *
 * When [caller] is silent, [own] is returned completely untouched. When [caller] is active and
 * correlated with [own], the lag-aligned projection of [caller] is subtracted; pure bleed frames
 * are gated to silence while double-talk preserves the user's voice.
 *
 * Does not close [caller] on [close] (the caller owns both underlying streams).
 */
internal class EchoSuppressedRecordingAudio(
    private val own: RecordingAudio,
    private val caller: RecordingAudio,
) : RecordingAudio {
    override val sampleRate: Int = own.sampleRate
    override val frameCount: Long = own.frameCount

    private val frameSize: Int = (sampleRate / 50).coerceAtLeast(160) // 20 ms
    private val minLag: Int = -(sampleRate / 100) // -10 ms
    private val maxLag: Int = (sampleRate * 8) / 100 // +80 ms
    private val coarseStep: Int = (sampleRate / 500).coerceAtLeast(16) // 2 ms
    private val fineStep: Int = 2

    override fun read(firstFrame: Long, into: FloatArray, count: Int) {
        own.read(firstFrame, into, count)
        if (count == 0 || caller.sampleRate != sampleRate || caller.frameCount <= 0L) return

        // Read caller audio spanning [firstFrame - maxLag, firstFrame + count - minLag)
        val callerStart = (firstFrame - maxLag).coerceAtLeast(0L)
        val callerEnd = (firstFrame + count - minLag).coerceAtMost(caller.frameCount)
        if (callerEnd <= callerStart) return

        val callerLen = (callerEnd - callerStart).toInt()
        val ref = FloatArray(callerLen)
        caller.read(callerStart, ref, callerLen)

        var pos = 0
        while (pos < count) {
            val len = minOf(frameSize, count - pos)
            val ownPos = firstFrame + pos
            suppressFrame(into, pos, len, ref, callerStart, ownPos)
            pos += len
        }
    }

    private fun suppressFrame(
        ownBuf: FloatArray,
        offset: Int,
        len: Int,
        ref: FloatArray,
        refStart: Long,
        ownFramePos: Long,
    ) {
        var ownEnergy = 0.0
        for (i in 0 until len) {
            val s = ownBuf[offset + i].toDouble()
            ownEnergy += s * s
        }
        if (ownEnergy < 1e-8) return

        // Quick check: is caller active anywhere near this frame?
        val zeroIdx = (ownFramePos - refStart).toInt()
        val searchLo = (zeroIdx - maxLag).coerceAtLeast(0)
        val searchHi = (zeroIdx - minLag + len).coerceAtMost(ref.size)
        if (searchHi - searchLo < len) return

        var maxRefSq = 0.0
        for (i in searchLo until searchHi) {
            val c = ref[i].toDouble()
            val sq = c * c
            if (sq > maxRefSq) maxRefSq = sq
        }
        if (maxRefSq < CALLER_ACTIVE_RMS * CALLER_ACTIVE_RMS) return

        // Coarse lag search (lag > 0 means caller arrived earlier and bled into mic later: ref[zeroIdx - lag])
        var bestLag = 0
        var bestAbsCorr = 0.0
        var bestDot = 0.0
        var bestRefEnergy = 0.0

        fun evaluateLag(lag: Int) {
            val rStart = zeroIdx - lag
            if (rStart < 0 || rStart + len > ref.size) return
            var dot = 0.0
            var refEnergy = 0.0
            for (i in 0 until len) {
                val c = ref[rStart + i].toDouble()
                dot += ownBuf[offset + i].toDouble() * c
                refEnergy += c * c
            }
            if (refEnergy < CALLER_ACTIVE_RMS * CALLER_ACTIVE_RMS * len) return
            val corr = abs(dot) / sqrt(ownEnergy * refEnergy)
            if (corr > bestAbsCorr) {
                bestAbsCorr = corr
                bestLag = lag
                bestDot = dot
                bestRefEnergy = refEnergy
            }
        }

        var lag = minLag
        while (lag <= maxLag) {
            evaluateLag(lag)
            lag += coarseStep
        }
        // Fine refinement around bestLag
        val refineFrom = (bestLag - coarseStep).coerceAtLeast(minLag)
        val refineTo = (bestLag + coarseStep).coerceAtMost(maxLag)
        lag = refineFrom
        while (lag <= refineTo) {
            evaluateLag(lag)
            lag += fineStep
        }

        if (bestAbsCorr < CORRELATION_SUBTRACT || bestRefEnergy <= 0.0) return

        val alpha = (bestDot / bestRefEnergy).coerceIn(-2.5, 2.5)
        val rStart = zeroIdx - bestLag
        var residualEnergy = 0.0
        for (i in 0 until len) {
            val cleaned = (ownBuf[offset + i] - alpha * ref[rStart + i]).toFloat().coerceIn(-1f, 1f)
            ownBuf[offset + i] = cleaned
            residualEnergy += cleaned.toDouble() * cleaned
        }

        val residualRatio = residualEnergy / ownEnergy
        val isPureBleed = (bestAbsCorr >= CORRELATION_STRONG && residualRatio < 0.45) ||
            (bestAbsCorr >= CORRELATION_MODERATE && ownEnergy < 0.7 * bestRefEnergy && residualRatio < 0.65)
        if (isPureBleed) {
            ownBuf.fill(0f, offset, offset + len)
        }
    }

    override fun close() = own.close()
}

/**
 * Drops `Speaker.Me` lines that are acoustic-bleed duplicates of overlapping `Speaker.Them` lines.
 * Preserves all `Speaker.Them` lines and any genuine `Speaker.Me` lines.
 */
internal fun filterBleedDuplicates(
    lines: List<TranscriptLine>,
    recentThem: List<TranscriptLine> = emptyList(),
): List<TranscriptLine> {
    val themLines = recentThem + lines.filter { it.speaker == Speaker.Them }
    if (themLines.isEmpty()) return lines
    return lines.filterNot { line ->
        line.speaker == Speaker.Me && isBleedOf(line, themLines)
    }
}

private fun isBleedOf(me: TranscriptLine, themLines: List<TranscriptLine>): Boolean {
    val meWords = normalizedWords(me.text)
    if (meWords.isEmpty()) return false
    val meStart = me.at - BLEED_TIME_MARGIN
    val meEnd = me.at + (me.length ?: Duration.ofSeconds(3)) + BLEED_TIME_MARGIN

    val overlappingThemWords = HashSet<String>()
    var overlappingThemJoined = StringBuilder()
    for (them in themLines) {
        val themStart = them.at
        val themEnd = them.at + (them.length ?: Duration.ofSeconds(3))
        if (themEnd >= meStart && themStart <= meEnd) {
            val words = normalizedWords(them.text)
            overlappingThemWords.addAll(words)
            if (overlappingThemJoined.isNotEmpty()) overlappingThemJoined.append(' ')
            overlappingThemJoined.append(words.joinToString(" "))
        }
    }
    if (overlappingThemWords.isEmpty()) return false

    val matched = meWords.count { it in overlappingThemWords }
    val overlap = matched.toFloat() / meWords.size
    if (overlap >= BLEED_WORD_OVERLAP) return true

    val meJoined = meWords.joinToString(" ")
    return meJoined.length >= 4 && overlappingThemJoined.contains(meJoined)
}

private fun normalizedWords(text: String): List<String> =
    text.lowercase().split(WORD_SPLIT).filter { it.isNotEmpty() }
