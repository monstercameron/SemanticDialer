package dev.smartdialer.ui

import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/** The value [read] gives for an Android setting, read again whenever [setting] changes. */
@Composable
internal fun <T> rememberSystemSetting(setting: Uri, read: () -> T): T {
    val resolver = LocalContext.current.contentResolver
    val latest by rememberUpdatedState(read)
    var value by remember(resolver, setting) { mutableStateOf(read()) }
    DisposableEffect(resolver, setting) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                value = latest()
            }
        }
        resolver.registerContentObserver(setting, false, observer)
        // It may have changed between the first reading and now.
        value = latest()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return value
}
