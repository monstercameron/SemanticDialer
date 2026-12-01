package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.fold.offHinge
import dev.smartdialer.ui.format.isolate

/** Asks which SIM a waiting call should use. The call stays waiting until one is chosen. */
@Composable
internal fun SimChoiceScreen(view: CallsView, call: CallerView, actions: CallActions, modifier: Modifier = Modifier) {
    CallSurface(modifier) {
        Column(
            Modifier
                .fillMaxSize()
                .offHinge()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 480.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Text(
                stringResource(R.string.calls_sim_title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Text(titleText(call.title), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            view.sims.forEachIndexed { index, sim ->
                val name = sim.name
                ActionButton(
                    if (name == null) stringResource(R.string.calls_sim_unnamed, index + 1) else isolate(name),
                    onClick = { actions.chooseSim(call.id, sim.id) },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.SimCard,
                    size = ActionSize.Medium,
                )
            }
            if (view.sims.isEmpty()) {
                Text(stringResource(R.string.calls_sim_none), textAlign = TextAlign.Center)
            }
            ActionButton(
                stringResource(R.string.calls_sim_cancel),
                onClick = { actions.end(call.id) },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.CallEnd,
                style = ActionStyle.End,
                size = ActionSize.Medium,
            )
        }
    }
}
