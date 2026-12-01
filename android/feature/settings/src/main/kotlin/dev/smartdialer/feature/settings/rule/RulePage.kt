package dev.smartdialer.feature.settings.rule

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.model.RuleId
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Regions whose numbers are written the North American way, with or without a leading 1. */
private val northAmerica = setOf("US", "CA", "PR")

@Composable
internal fun RulePage(navigator: Navigator, modifier: Modifier) {
    val route = LocalRoute.current
    val id: RuleId? = (route.destination as? Destination.Rule)?.rule
    val repositories = LocalRepositories.current
    val features = LocalFeatures.current
    val ids = LocalIds.current
    val time = LocalTimeSource.current
    val locale = LocalConfiguration.current.locales[0]
    val countries = remember(locale) { Countries(locale) }
    val model = pageViewModel {
        val readable = if (route.origin == DataOrigin.Sample) {
            flowOf(true)
        } else {
            features.state(FeatureId.Recents).map { it == CapabilityState.Available }
        }
        RuleViewModel(
            ruleId = id,
            rules = repositories.rules,
            callLog = repositories.callLog,
            counter = MatchCounter(
                repositories.contacts,
                DiallingPlan.NorthAmerica.takeIf { locale.country in northAmerica },
            ),
            countries = countries,
            ids = ids,
            time = time,
            historyReadable = readable,
        )
    }
    val state by model.state.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()

    // Runs again after the editor was emptied, such as when it stays beside the list.
    LaunchedEffect(model, state.draft == null) { model.open() }
    // What was typed is kept while the page is in the back stack, and no longer.
    DisposableEffect(model) {
        onDispose { if (navigator.routes.none { it.key == route.key }) model.discard() }
    }
    LaunchedEffect(state.finished) {
        if (!state.finished) return@LaunchedEffect
        model.discard()
        if (navigator.current == Page.Rule) leaveEditor(navigator)
    }

    SettingsScaffold(
        stringResource(if (state.existing) R.string.settings_rule_edit_title else R.string.settings_rule_new_title),
        navigator,
        modifier,
        gate = rememberGate(FeatureId.Blocking),
        saveFailed = saveFailed,
    ) {
        val draft = state.draft
        if (draft != null) {
            key(state.generation) {
                RuleEditor(draft, state, countries, model::change, model::save, model::delete)
            }
        } else if (state.missing) {
            ListRow(stringResource(R.string.settings_rule_missing))
        }
    }
}

/** Back to the list of rules, opening it if the editor was reached another way. */
private fun leaveEditor(navigator: Navigator) {
    val previous = navigator.entries.getOrNull(navigator.entries.lastIndex - 1)
    if (previous != null) navigator.back()
    if (previous != Page.Blocking) navigator.open(Destination.Plain(Page.Blocking))
}
