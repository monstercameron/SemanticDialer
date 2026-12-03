package dev.smartdialer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.core.view.WindowCompat
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.designsystem.isDark
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.fold.SmallestPart
import dev.smartdialer.ui.fold.offHinge
import dev.smartdialer.ui.fold.rememberFoldArea
import dev.smartdialer.ui.nav.LocalPaneInfo
import dev.smartdialer.ui.nav.LocalTabReselect
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.nav.PaneInfo
import dev.smartdialer.ui.nav.PaneRole
import dev.smartdialer.ui.nav.Route
import kotlinx.coroutines.flow.MutableSharedFlow

/** The space between a list pane and its detail pane. */
private val PaneGap = 24.dp
private val CompactPaneGap = 16.dp

/**
 * Everything around the pages: navigation bar or rail, one or two panes, system bar insets,
 * system back, the mark of a sample preview and, in debug builds, the page picker. Pages draw none
 * of these. [onPreview] opens a page as a sample preview. All of it, and every page, is kept off a
 * hinge that divides the window (LocalHinge).
 */
@Composable
internal fun AppShell(navigator: Navigator, graph: AppGraph, theme: ThemeSettings, onPreview: (Page) -> Unit) {
    val pageStates = rememberSaveableStateHolder()
    val tabReselect = remember { MutableSharedFlow<Page>(extraBufferCapacity = 1) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }

    fun selectTab(tab: Tab) {
        if (navigator.current == tab.page && navigator.route.origin == navigator.homeOrigin) {
            tabReselect.tryEmit(tab.page)
        } else {
            navigator.showTab(tab.page)
        }
    }
    // The portrait fills the whole window, behind the system bars, and is always dark.
    val fullBleed = navigator.current == Page.IncomingPortrait
    val darkTheme = theme.isDark()
    SystemBarIcons(dark = fullBleed || darkTheme)
    val preview = navigator.route.origin == DataOrigin.Sample
    val tools = ShellTools(
        onExitPreview = if (preview) ({ navigator.showTab(Page.Home) }) else null,
        onAllPages = if (BuildConfig.DEBUG) ({ pickerOpen = true }) else null,
    )

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainer) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val windowWidth = maxWidth
            val windowHeight = maxHeight
            // The sample state is asked for in a preview only: making it reads from disk.
            val hasNotes = preview && LocalAppState.current.endedCallId != null
            fun layoutOf(page: Page) = layoutFor(page, windowWidth.value, windowHeight.value, hasNotes)
            fun panesFor(page: Page) = layoutOf(page).panes

            val layout = layoutOf(navigator.current)

            // What a route looks like: its panes, and whose data they show.
            fun shownAs(route: Route) = panesFor(route.page) to route.origin

            // Back goes to the last page that looks different. With two panes, stepping from a
            // detail to its own list would change nothing, so such steps are taken together.
            // When nothing earlier looks different, the system handles back and leaves the app.
            BackHandler(enabled = navigator.routes.dropLast(1).any { shownAs(it) != shownAs(navigator.route) }) {
                val shown = shownAs(navigator.route)
                do {
                    navigator.back()
                } while (navigator.canGoBack && shownAs(navigator.route) == shown)
            }

            // Forget the saved state of pages that are neither shown nor in the back stack.
            val kept = navigator.routes.map { stateKey(it.page, it.origin) }.toSet() +
                layout.panes.map { stateKey(it, navigator.route.origin) }
            LaunchedEffect(kept) {
                allStateKeys.filterNot { it in kept }.forEach { pageStates.removeState(it) }
            }

            val density = LocalDensity.current
            val direction = LocalLayoutDirection.current
            val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            // Only whether it is up: reading the inset itself would redraw the page at each frame.
            val keyboard = WindowInsets.ime
            val keyboardOpen by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
            // Where the review tools go: in the rail, beside a short page (height is scarce
            // there), over the full-bleed page, or in a slim strip under any other page.
            val sideTools = tools.any && !layout.rail && layout.short && !fullBleed
            val strip = tools.any && !layout.rail && !layout.short && !fullBleed
            var barHeight by remember { mutableIntStateOf(0) }

            val startInset = with(density) {
                if (direction == LayoutDirection.Ltr) {
                    bars.getLeft(this, direction).toDp()
                } else {
                    bars.getRight(this, direction).toDp()
                }
            }
            val contentStart = startInset + if (layout.rail) RailWidth else 0.dp
            val paneGap = if (layout.short) CompactPaneGap else PaneGap
            // Keep the list pane slightly narrower than the detail pane in wide landscape so both breathe.
            val availableWidth = (windowWidth - contentStart).coerceAtLeast(0.dp)
            val listWidth = (availableWidth * 0.45f - paneGap / 2).coerceAtLeast(0.dp)

            Row(Modifier.fillMaxSize()) {
                if (layout.rail) {
                    SideRail(
                        selected = layout.tab,
                        insets = bars.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical),
                        onSelect = ::selectTab,
                    ) {
                        tools.onExitPreview?.let { PreviewMark(it, stacked = true) }
                        tools.onAllPages?.let {
                            AllPagesButton(it, Modifier.padding(top = 4.dp, bottom = 16.dp), showText = false)
                        }
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    // Insets already covered by the rail, the bar or the side tools must not be
                    // applied to the page a second time.
                    var covered = WindowInsets(0, 0, 0, 0)
                    if (layout.rail) covered = covered.union(bars.only(WindowInsetsSides.Start))
                    if (sideTools) covered = covered.union(bars.only(WindowInsetsSides.End))
                    val underBar = if (layout.bar) with(density) { barHeight.toDp() } else 0.dp

                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .consumeWindowInsets(PaddingValues(bottom = underBar))
                                .consumeWindowInsets(covered),
                        ) {
                            // This is the only place that applies system bar insets to pages.
                            val padded =
                                if (fullBleed) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                            Column(Modifier.fillMaxSize().then(padded)) {
                                CompositionLocalProvider(LocalTabReselect provides tabReselect) {
                                    AnimatedPanes(
                                        navigator = navigator,
                                        graph = graph,
                                        layout = layout,
                                        states = pageStates,
                                        listWidth = min(listWidth, windowWidth),
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                    )
                                }
                                // A preview stays marked while the keyboard is up.
                                if (strip && (preview || !keyboardOpen)) {
                                    ReviewStrip(tools, Modifier.fillMaxWidth().offHinge())
                                }
                            }
                            if (fullBleed && tools.any) {
                                FloatingReviewTools(
                                    tools,
                                    modifier = Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(8.dp),
                                )
                            }
                        }
                        if (sideTools) {
                            val sides = WindowInsetsSides.End + WindowInsetsSides.Top
                            SideReviewTools(
                                tools,
                                modifier = Modifier.fillMaxHeight().windowInsetsPadding(
                                    bars.only(if (layout.bar) sides else sides + WindowInsetsSides.Bottom),
                                ),
                            )
                        }
                    }
                    if (layout.bar) {
                        // The bar's color spans the window; its destinations stay off a hinge.
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .onSizeChanged { barHeight = it.height },
                        ) {
                            BottomBar(
                                selected = layout.tab,
                                wide = windowWidth >= 600.dp,
                                insets = bars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                                onSelect = ::selectTab,
                                // No minimum width: material's bar would pass it to each item.
                                modifier = Modifier.offHinge(),
                            )
                        }
                    }
                }
            }
        }
    }

    if (pickerOpen) {
        PagePicker(
            current = navigator.current,
            onPick = {
                pickerOpen = false
                onPreview(it)
            },
            onDismiss = { pickerOpen = false },
        )
    }
}

/** The pages that ask for the call screening role. */
private val screeningPages = setOf(Page.Blocking, Page.OfflineData)

/** Under which a page's saved state is kept. */
private fun stateKey(page: Page, origin: DataOrigin) = "$origin/${page.name}"

private val allStateKeys = DataOrigin.entries.flatMap { origin -> Page.entries.map { stateKey(it, origin) } }

private data class PaneTransitionState(
    val panes: List<Page>,
    val origin: DataOrigin,
    val tab: Tab?,
)

@Composable
private fun AnimatedPanes(
    navigator: Navigator,
    graph: AppGraph,
    layout: ShellLayout,
    states: SaveableStateHolder,
    listWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val target = PaneTransitionState(layout.panes, navigator.route.origin, layout.tab)
    AnimatedContent(
        targetState = target,
        modifier = modifier,
        transitionSpec = {
            val fromTab = initialState.tab
            val toTab = targetState.tab
            when {
                initialState.origin != targetState.origin ||
                    initialState.panes == targetState.panes -> {
                    EnterTransition.None togetherWith ExitTransition.None
                }
                fromTab != null && toTab != null && fromTab != toTab -> {
                    // Subtle spatial glide + gentle depth scale-in matching tab order.
                    val direction = if (toTab.ordinal > fromTab.ordinal) 1 else -1
                    (
                        fadeIn(tween(230, delayMillis = 35, easing = FastOutSlowInEasing)) +
                            slideInHorizontally(tween(270, easing = FastOutSlowInEasing)) { w -> direction * (w / 14) } +
                            scaleIn(initialScale = 0.965f, animationSpec = tween(270, easing = FastOutSlowInEasing))
                        ) togetherWith (
                        fadeOut(tween(140, easing = FastOutLinearInEasing)) +
                            slideOutHorizontally(tween(210, easing = FastOutSlowInEasing)) { w -> -direction * (w / 18) } +
                            scaleOut(targetScale = 0.985f, animationSpec = tween(210, easing = FastOutSlowInEasing))
                        )
                }
                else -> {
                    fadeIn(tween(160, easing = FastOutSlowInEasing)) togetherWith
                        fadeOut(tween(110, easing = FastOutLinearInEasing))
                }
            }
        },
        label = "tab-transition",
    ) { shown ->
        Panes(
            navigator = navigator,
            graph = graph,
            layout = layout.copy(panes = shown.panes, tab = shown.tab),
            states = states,
            listWidth = listWidth,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** One page, or a list and its detail side by side. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Panes(
    navigator: Navigator,
    graph: AppGraph,
    layout: ShellLayout,
    states: SaveableStateHolder,
    listWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val split = layout.panes.size > 1
    val paneGap = if (layout.short) CompactPaneGap else PaneGap
    val fold = rememberFoldArea()
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val panes: @Composable () -> Unit = {
        layout.panes.forEachIndexed { index, page ->
            val route = navigator.paneRoute(page, isList = split && index == 0)
            // Keyed by page and origin, so a page keeps its state when it moves between one and
            // two panes, and a sample preview never takes over the state of a real page.
            val state = stateKey(page, route.origin)
            key(state) {
                val role = when {
                    !split -> PaneRole.Single
                    index == 0 -> PaneRole.List
                    else -> PaneRole.Detail
                }
                val scheme = MaterialTheme.colorScheme
                val color = if (role == PaneRole.Detail) scheme.surfaceContainerLow else scheme.surfaceContainer
                // Top bars and other surfaces inside the pane take the pane's own color.
                // Kept, as a scheme that is merely a new copy would redraw everything under it.
                val paneScheme = remember(scheme, color) { scheme.copy(surface = color, background = color) }
                MaterialExpressiveTheme(
                    colorScheme = paneScheme,
                    motionScheme = MaterialTheme.motionScheme,
                    shapes = MaterialTheme.shapes,
                    typography = MaterialTheme.typography,
                ) {
                    Surface(
                        shape = if (role == PaneRole.Detail) RoundedCornerShape(topStart = 28.dp) else RectangleShape,
                        color = color,
                    ) {
                        val info = PaneInfo(role, hasRail = layout.rail)
                        CompositionLocalProvider(LocalPaneInfo provides info) {
                            states.SaveableStateProvider(state) {
                                PageEnvironment(graph, route) {
                                    Column(Modifier.fillMaxSize()) {
                                        if (route.origin == DataOrigin.Real && page in screeningPages) {
                                            val role = remember(graph) { graph.screeningRole() }
                                            role?.let { ScreeningRoleNotice(it) }
                                        }
                                        PageHost(page, navigator, Modifier.weight(1f).fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    // One layout for every posture, so that no page starts over when the phone is folded.
    Layout(panes, modifier.then(fold.tracking)) { measurables, constraints ->
        val bounds = paneBounds(
            width = constraints.maxWidth,
            height = constraints.maxHeight,
            panes = measurables.size,
            listWidth = listWidth.roundToPx(),
            gap = paneGap.roundToPx(),
            rightToLeft = rightToLeft,
            split = fold.split,
            smallest = SmallestPart.roundToPx(),
            ownsHinge = layout.panes.first().arrangesAroundHinge,
        )
        val placed = measurables.zip(bounds).map { (pane, place) ->
            pane.measure(Constraints.fixed(place.width, place.height)) to place
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placed.forEach { (pane, place) -> pane.place(place.left, place.top) }
        }
    }
}

/** Status and navigation bar icons: light on a dark theme, dark on a light one. */
@Composable
internal fun SystemBarIcons(dark: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
