package dev.smartdialer.domain.platform

import kotlinx.coroutines.CoroutineDispatcher

/** The threads work runs on, passed in so that tests can run everything in virtual time. */
data class AppDispatchers(
    /** The UI thread. */
    val main: CoroutineDispatcher,
    /** Blocking reads and writes: files, the database, Android providers. */
    val io: CoroutineDispatcher,
    /** Work that keeps the processor busy. */
    val compute: CoroutineDispatcher,
)
