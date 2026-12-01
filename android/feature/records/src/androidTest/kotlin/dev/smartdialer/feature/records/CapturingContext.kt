package dev.smartdialer.feature.records

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent

/**
 * A context that opens nothing and remembers what it was asked to open. With [installed] false it
 * refuses as Android does when no app can take the request.
 */
internal class CapturingContext(real: Context, private val installed: Boolean = true) : ContextWrapper(real) {
    val started = mutableListOf<Intent>()

    override fun startActivity(intent: Intent) {
        if (!installed) throw ActivityNotFoundException("No app for " + intent.action)
        started += intent
    }
}
