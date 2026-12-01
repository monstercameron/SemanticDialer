package dev.smartdialer.platform.audio.service

import android.os.Bundle
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.privileged.ServiceCheck

/** How answers cross the binder. Both ends are this module, built together. */
internal object Wire {
    private const val FAILURE = "failure"
    private const val SESSION = "session"
    private const val LOUD = "loud"
    private const val SHELL = "shell"
    private const val PERMISSIONS = "permissions"
    private const val INTERCEPTABLE = "interceptable"
    private const val INPUT = "telephonyInput"
    private const val OUTPUT = "telephonyOutput"

    /** Empty or missing means no failure; a name not known here is still a failure. */
    fun failure(name: String?): AudioFailure? = if (name.isNullOrEmpty()) {
        null
    } else {
        AudioFailure.entries.firstOrNull { it.name == name } ?: AudioFailure.Failed
    }

    fun opened(opened: Opened) = Bundle().apply {
        putInt(SESSION, opened.session)
        putString(FAILURE, opened.failure?.name.orEmpty())
    }

    fun readOpened(bundle: Bundle) = Opened(bundle.getInt(SESSION), failure(bundle.getString(FAILURE)))

    fun measurement(failure: AudioFailure) = measurement(Measurement(failure))

    fun measurement(measured: Measurement) = Bundle().apply {
        putString(FAILURE, measured.failure?.name.orEmpty())
        putDouble(LOUD, measured.loudDb)
    }

    fun readMeasurement(bundle: Bundle) = Measurement(
        failure(bundle.getString(FAILURE)),
        bundle.getDouble(LOUD, Measurement.SILENT_DB),
    )

    fun check(check: ServiceCheck) = Bundle().apply {
        putBoolean(SHELL, check.shell)
        putBundle(PERMISSIONS, Bundle().apply { check.permissions.forEach { (name, held) -> putBoolean(name, held) } })
        check.interceptable?.let { putBoolean(INTERCEPTABLE, it) }
        putBoolean(INPUT, check.telephonyInput)
        putBoolean(OUTPUT, check.telephonyOutput)
    }

    fun readCheck(bundle: Bundle): ServiceCheck {
        val permissions = bundle.getBundle(PERMISSIONS) ?: Bundle()
        return ServiceCheck(
            shell = bundle.getBoolean(SHELL),
            permissions = permissions.keySet().associateWith { permissions.getBoolean(it) },
            interceptable = if (bundle.containsKey(INTERCEPTABLE)) bundle.getBoolean(INTERCEPTABLE) else null,
            telephonyInput = bundle.getBoolean(INPUT),
            telephonyOutput = bundle.getBoolean(OUTPUT),
        )
    }
}
