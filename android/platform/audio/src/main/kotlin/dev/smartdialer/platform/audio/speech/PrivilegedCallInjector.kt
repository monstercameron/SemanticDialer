package dev.smartdialer.platform.audio.speech

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.LiveAudioCalls
import dev.smartdialer.platform.audio.audioBlocker
import dev.smartdialer.platform.audio.capability.ProvenRoutes
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.probe.AudioAbility
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Speaks into calls by the way a test proved in the call's configuration. Without such a test it says
 * [InjectResult.Unavailable] and touches nothing, unless [autoFallback] is enabled.
 */
internal class PrivilegedCallInjector(
    private val player: SpeechPlayer,
    private val calls: LiveAudioCalls,
    private val proven: ProvenRoutes,
    private val muteMicrophone: Boolean,
    private val failure: MutableStateFlow<AudioFailure?>,
    private val autoFallback: Boolean = false,
) : CallAudioInjector {
    override suspend fun play(call: CallId, audio: Flow<CallAudioChunk>): InjectResult {
        failure.value = null
        val why = attempt(call, audio)
        failure.value = why
        return why.toResult()
    }

    private suspend fun attempt(call: CallId, audio: Flow<CallAudioChunk>): AudioFailure? {
        val now = calls.calls.value
        now.audioBlocker(call)?.let { return it }
        val setup = proven.setup(now.first { it.id == call }) ?: return AudioFailure.NotProven
        val provenRoute = proven.speechRoute(setup)
        if (provenRoute != null) {
            val why = player.play(call, setup, provenRoute, audio, muteMicrophone)
            // It went somewhere else than into the call: the earlier test no longer holds.
            if (why == AudioFailure.RouteNotTelephony) proven.disprove(AudioAbility.SpeakToCaller, setup, why)
            return why
        }
        if (!autoFallback) return AudioFailure.NotProven
        var lastError: AudioFailure? = AudioFailure.NotProven
        for (route in listOf(SpeechRoute.Redirect, SpeechRoute.DirectTelephony)) {
            val why = player.play(call, setup, route, audio, muteMicrophone)
            if (why == null) return null
            lastError = why
        }
        return lastError
    }
}

internal fun AudioFailure?.toResult(): InjectResult = when (this) {
    null -> InjectResult.Played

    AudioFailure.CallEnded,
    AudioFailure.CallNotConnected,
    AudioFailure.SeveralCalls,
    AudioFailure.RouteChanged,
    AudioFailure.SetupChanged,
    AudioFailure.FocusLost,
    -> InjectResult.Interrupted

    AudioFailure.ShizukuUnavailable,
    AudioFailure.NotShell,
    AudioFailure.PermissionMissing,
    AudioFailure.EmergencyCall,
    AudioFailure.NotProven,
    AudioFailure.UnknownSetup,
    AudioFailure.WrongAudioMode,
    AudioFailure.NoTelephonyDevice,
    AudioFailure.Unsupported,
    AudioFailure.OpenFailed,
    AudioFailure.RouteNotTelephony,
    -> InjectResult.Unavailable

    else -> InjectResult.Failed
}
