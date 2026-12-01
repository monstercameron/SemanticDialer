package dev.smartdialer.feature.everyday

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Carries out what a page's ViewModel asks for, and tells it when the page is shown again. */
@Composable
internal fun PageEffects(model: PageViewModel, navigator: Navigator, onResume: () -> Unit = {}) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val replaced = LocalExternalApps.current
    val apps = remember(context, replaced) { replaced ?: AndroidExternalApps(context) }
    LifecycleResumeEffect(model) {
        onResume()
        onPauseOrDispose { }
    }
    LaunchedEffect(model, navigator, resources, apps) {
        fun say(text: String) = Toast.makeText(context, text.trim(), Toast.LENGTH_LONG).show()
        model.events.collect { event ->
            when (event) {
                // A message without a placeholder ignores the empty detail.
                is PageEvent.Say -> say(resources.getString(event.message, event.detail.orEmpty()))

                is PageEvent.ShowCall ->
                    navigator.open(Destination.DuringCall(Page.InCall, event.person, event.call))

                is PageEvent.Open -> navigator.open(event.destination)

                is PageEvent.Replace -> navigator.replace(event.destination)

                is PageEvent.External ->
                    if (!apps.open(event.request)) say(resources.getString(R.string.everyday_no_app))
            }
        }
    }
}
