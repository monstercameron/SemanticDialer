package dev.smartdialer.platform.audio.service;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

/**
 * Everything the app may ask of the Shizuku user service. It is deliberately narrow: look, open and
 * close capture, open and close speech, and measure. There is no way to run a command, and the
 * service writes no call audio to storage.
 */
interface ICallAudioService {
    /** Shizuku's fixed code for ending a user service. */
    void destroy() = 16777114;

    /** What the shell process and the phone report about call audio. Needs no call. */
    Bundle check() = 1;

    /** Sends one side of the call as 16-bit mono PCM into sink until closed or the call mode ends. */
    Bundle openCapture(int side, int route, int sampleRate, in ParcelFileDescriptor sink, IBinder client) = 2;

    /** Plays the 16-bit PCM read from source into the call. */
    Bundle openSpeech(int route, int sampleRate, int channels, in ParcelFileDescriptor source, IBinder client) = 3;

    /**
     * Waits for a session to end and says how: empty for a good end, else the name of the failure.
     * For speech, expectedBytes is all that was sent.
     */
    String awaitEnd(int session, long expectedBytes) = 4;

    /** Stops a session at once. */
    void close(int session) = 5;

    /** Listens to one side for a while and returns only how loud it was. No sound leaves the service. */
    Bundle measure(int side, int route, int millis, IBinder client) = 6;
}
