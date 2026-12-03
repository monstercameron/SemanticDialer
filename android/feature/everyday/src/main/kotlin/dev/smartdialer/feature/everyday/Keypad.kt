package dev.smartdialer.feature.everyday

import android.content.Intent
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.Navigator

/** Pages this short (a phone on its side) use less chrome. */
private val shortHeight = 480.dp

/** Room kept for a match above the keys; with less, the page scrolls. */
private val matchRoom = 72.dp

/** Sizes of the dialing controls. They are minimums: large text makes the controls grow. */
internal data class DialSizes(val dialed: Dp, val key: Dp, val gap: Dp, val callGap: Dp, val call: ActionSize)

internal fun dialSizes(height: Dp, wide: Boolean): DialSizes = when {
    // A phone on its side: the smallest keys that can still be pressed comfortably.
    height < shortHeight -> DialSizes(40.dp, 48.dp, 6.dp, 6.dp, ActionSize.Medium)

    // Narrow and not very tall: keep room for at least one match above the keys.
    !wide && height < 640.dp -> DialSizes(56.dp, 52.dp, 6.dp, 8.dp, ActionSize.Medium)

    else -> DialSizes(64.dp, 64.dp, 8.dp, 12.dp, ActionSize.Large)
}

/** The entry of the keypad: it reads what the app hands to pages. */
@Composable
internal fun KeypadPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val data = LocalRepositories.current
    val telecom = LocalTelecom.current
    val features = LocalFeatures.current
    val route = LocalRoute.current
    val model = viewModel(key = "everyday:keypad:${data.origin}") {
        KeypadViewModel(data.origin, data.contacts, data.personPrefs, telecom, features, data.callLog)
    }
    // A number another app asked to dial is taken once. The activity's intent is a new object for
    // each request, which tells a repeated request from the old one seen again.
    val request = (route.destination as? Destination.Keypad)?.number
    val token = LocalActivity.current?.intent?.takeIf { it.data?.scheme == "tel" || it.action == Intent.ACTION_DIAL }
    LaunchedEffect(request, token) {
        if (request != null) {
            model.takeRequest(request, token)
            navigator.replace(Destination.Keypad())
        }
    }
    PageEffects(model, navigator)
    KeypadScreen(model, navigator, modifier)
}

@Composable
private fun KeypadScreen(model: KeypadViewModel, navigator: Navigator, modifier: Modifier = Modifier) {
    val state by model.state.collectAsStateWithLifecycle()
    val typed by model.typed.collectAsStateWithLifecycle()
    val picking by model.picking.collectAsStateWithLifecycle()
    val textCall by model.textCallFor.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.checkRtt() }
    var listing by rememberSaveable { mutableStateOf(false) }
    val numbers = rememberPhoneNumberFormat()
    val title = stringResource(R.string.everyday_keypad_title)
    val dialNames = state.speedDial.mapValues { (_, dial) -> dial.name ?: numbers.display(dial.number) }

    if (listing) {
        SpeedDialList(
            assigned = dialNames,
            onPick = { key ->
                listing = false
                model.pickSpeedDial(key)
            },
            onDismiss = { listing = false },
        )
    }
    picking?.let { key ->
        val choices by model.choices.collectAsStateWithLifecycle(emptyList())
        SpeedDialPicker(
            key = key,
            choices = choices,
            assigned = key in state.speedDial,
            onChoose = { person, number -> model.assignSpeedDial(key, person, number) },
            onClear = { model.clearSpeedDial(key) },
            onDismiss = model::stopPicking,
        )
    }

    BoxWithConstraints(modifier.fillMaxSize().semantics { paneTitle = title }) {
        val wide = maxWidth >= 600.dp
        val sizes = dialSizes(maxHeight, wide)
        val outer = 16.dp
        val viewport = maxHeight - outer

        val matches: @Composable (Alignment, Modifier) -> Unit = { alignment, place ->
            Matches(typed, state, model, navigator, alignment, place)
        }
        val dialing: @Composable () -> Unit = {
            Column {
                // Above the number, so that no key moves when it comes or goes.
                if (typed.isNotEmpty() && textCall == typed) TextCallButton(model::callWithText)
                Dialed(typed, sizes.dialed, onDelete = model::erase, onClear = model::clear)
                Keys(
                    sizes,
                    onType = model::type,
                    // Holding a key calls someone only before a number has been started.
                    shortcuts = if (typed.isEmpty()) {
                        DialShortcuts(model::voicemail, model::holdSpeedDial, dialNames)
                    } else {
                        null
                    },
                )
                CallButton(
                    sizes,
                    enabled = typed.isNotEmpty(),
                    onClick = model::call,
                    onSpeedDial = { listing = true },
                )
            }
        }
        val padding = Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 12.dp)

        if (wide) {
            Row(padding, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                matches(Alignment.Center, Modifier.weight(1f).fillMaxHeight())
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.widthIn(max = 380.dp)) { dialing() }
                }
            }
        } else {
            val notices = state.access.needsNotice || state.calls.needsNotice
            Stacked(
                viewport = viewport,
                minAbove = if (typed.isNotEmpty() || notices || state.quickHits.isNotEmpty()) matchRoom else 0.dp,
                above = { matches(Alignment.BottomCenter, Modifier.fillMaxSize()) },
                below = dialing,
                modifier = padding.verticalScroll(rememberScrollState()).fillMaxWidth(),
            )
        }
    }
}

/** Starts the call with text from the first moment. Shown only where the SIM offers it. */
@Composable
private fun TextCallButton(onClick: () -> Unit) {
    TextButton(onClick, Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.Keyboard, contentDescription = null, Modifier.padding(end = 8.dp))
        Text(stringResource(R.string.everyday_rtt_call), textAlign = TextAlign.Center)
    }
}

/**
 * [below] at its own height, with [above] filling what is left of the [viewport] but never less
 * than [minAbove]. When both do not fit, the whole is taller than the viewport and scrolls.
 */
@Composable
private fun Stacked(
    viewport: Dp,
    minAbove: Dp,
    above: @Composable () -> Unit,
    below: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(above, below), modifier = modifier) { (top, bottom), constraints ->
        val width = constraints.maxWidth
        val lower = bottom.map {
            it.measure(Constraints(minWidth = width, maxWidth = width))
        }
        val lowerHeight = lower.sumOf { it.height }
        val upperHeight = maxOf(minAbove.roundToPx(), viewport.roundToPx() - lowerHeight)
        val upper = top.map { it.measure(Constraints.fixed(width, upperHeight)) }
        layout(width, upperHeight + lowerHeight) {
            upper.forEach { it.placeRelative(0, 0) }
            var y = upperHeight
            lower.forEach {
                it.placeRelative(0, y)
                y += it.height
            }
        }
    }
}
