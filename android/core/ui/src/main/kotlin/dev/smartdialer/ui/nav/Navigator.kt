package dev.smartdialer.ui.nav

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import dev.smartdialer.domain.data.DataOrigin

/**
 * Connects routes with screens that have not moved to them yet, which are told what to show
 * through shared state. The app provides it; it goes away with that state.
 */
interface RouteBridge {
    /**
     * What an `open(page)` call means: [page] with the arguments the shared state holds for data
     * of this [origin]. Reading it in a composition follows changes of that state.
     */
    fun destination(page: Page, origin: DataOrigin): Destination

    /** Writes the arguments of [destination] to the shared state, for screens that read it. */
    fun apply(destination: Destination, origin: DataOrigin)

    /** No shared state: pages opened by name have no arguments. */
    object None : RouteBridge {
        override fun destination(page: Page, origin: DataOrigin) = Destination.of(page)

        override fun apply(destination: Destination, origin: DataOrigin) = Unit
    }
}

/**
 * A simple back stack of [routes][Route]. Pages ask it to open other pages; they never draw
 * navigation bars.
 *
 * A page opened from another shows the same [DataOrigin], so that nothing opened from a sample
 * page shows real data. Only [openSample] changes the origin on the way in, and only [showTab],
 * which the app's own navigation uses, goes back to [homeOrigin].
 *
 * Screens use the [Destination] forms. The forms taking a [Page] are for screens that have not
 * moved to routes yet; [bridge] finds their arguments.
 */
@Stable
class Navigator(
    start: List<Page> = listOf(Page.Home),
    /** Whose data the app starts on and its top-level tabs show. */
    val homeOrigin: DataOrigin = DataOrigin.Sample,
    private val bridge: RouteBridge = RouteBridge.None,
) {
    private val stack = mutableStateListOf<Route>().apply { addAll(start.map { byName(it, homeOrigin) }) }

    /** The route in front. */
    val route: Route get() = stack.last()

    /** The whole stack, oldest first. */
    val routes: List<Route> get() = stack.toList()

    /** The page in front. */
    val current: Page get() = route.page

    /** The pages of the stack, oldest first. */
    val entries: List<Page> get() = stack.map { it.page }

    /** Whether there is a page to go back to. */
    val canGoBack: Boolean get() = stack.size > 1

    /** Opens a page by name. Prefer the form that takes a [Destination]. */
    fun open(page: Page) = push(byName(page, route.origin))

    /**
     * Opens [destination], with the data of the page in front. Opening the page already in front
     * only changes what it is about.
     */
    fun open(destination: Destination) = push(withArguments(destination, route.origin))

    /** Opens a preview made of sample data, which the screen must label as one. */
    fun openSample(destination: Destination) = push(withArguments(destination, DataOrigin.Sample))

    /** Switches to a top-level tab, dropping what was above it and keeping the origin. */
    fun switchTab(page: Page) = reset(byName(page, route.origin))

    /** [switchTab] with arguments. */
    fun switchTab(destination: Destination) = reset(withArguments(destination, route.origin))

    /**
     * Goes to a top-level tab of the app itself, leaving any sample preview. For the navigation
     * bar, the rail and requests from outside the app, not for pages.
     */
    fun showTab(page: Page) = reset(byName(page, homeOrigin))

    /** [showTab] with arguments. */
    fun showTab(destination: Destination) = reset(withArguments(destination, homeOrigin))

    /**
     * Changes what the nearest entry for the destination's page is about, without opening
     * anything: for a page that has saved something new, or taken a one-time argument. Does
     * nothing when that page is not in the stack.
     */
    fun replace(destination: Destination) {
        val index = stack.indexOfLast { it.page == destination.page }
        if (index >= 0) stack[index] = withArguments(destination, stack[index].origin)
    }

    /** Closes the page in front. Does nothing on the last page. */
    fun back() {
        if (canGoBack) stack.removeAt(stack.lastIndex)
    }

    /**
     * The route of a pane showing [page] beside or as the page in front, always with the front
     * page's origin. A list pane keeps the arguments it was opened with; a detail pane that is not
     * in front shows what the shared state points at.
     */
    fun paneRoute(page: Page, isList: Boolean): Route {
        val front = route
        if (page == front.page) return front
        val opened = if (isList) stack.lastOrNull { it.page == page && it.origin == front.origin } else null
        return opened ?: byName(page, front.origin)
    }

    private fun byName(page: Page, origin: DataOrigin) = Route(bridge.destination(page, origin), origin)

    private fun withArguments(destination: Destination, origin: DataOrigin): Route {
        bridge.apply(destination, origin)
        return Route(destination, origin)
    }

    private fun push(next: Route) {
        if (next.page == route.page && next.origin == route.origin) {
            if (next != route) stack[stack.lastIndex] = next
        } else {
            stack.add(next)
        }
    }

    private fun reset(top: Route) {
        stack.clear()
        if (top.page != Page.Home) stack.add(byName(Page.Home, top.origin))
        stack.add(top)
    }
}
